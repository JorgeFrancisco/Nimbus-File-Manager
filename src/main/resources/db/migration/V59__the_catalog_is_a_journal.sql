-- The catalog becomes a journal with one way in. See docs/adr/0011.
--
-- catalog_file_event promised immutable facts and a single write door, and
-- delivered neither: the event type was free text, there was no fact for a
-- file entering the catalog, purging a file deleted its history, nothing
-- stopped an UPDATE of a fact, and several writers changed lifecycle and
-- content straight through the entity without saying so.
--
-- What replaces it:
--
--   catalog_event   append-only, one row per fact, numbered per file by seq,
--                   with no foreign key - the history outlives the file
--   one append      append_catalog_events is the only INSERT into the journal
--                   and the only place the vocabulary and its lifecycle
--                   transitions are written down
--   guards          catalog_file and catalog_file_location refuse a change of
--                   lifecycle, place or content, and the removal of a file,
--                   unless a door is the one making it; and a file that reaches
--                   commit without its CATALOGUED fact is refused
--
-- The verbs keep the names and shapes they had wherever their behaviour does
-- not change, and gain the ones that were missing: cataloguing, quarantining,
-- restoring and purging.
--
-- This migration deliberately carries no catalog data across, as V30 did not.
-- Every fact of the new journal starts with CATALOGUED, and a catalog written
-- under the old model has none to start from. It refuses to run over a
-- populated catalog rather than empty it: the database is recreated and the
-- library catalogued again.

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM catalog_file) THEN
        RAISE EXCEPTION 'This version keeps the catalog as a journal and cannot carry the existing catalog across. '
            'Recreate the database and catalogue the library again (docs/adr/0011).';
    END IF;
END;
$$;

-- ============================================================
-- The old doors and the old table
-- ============================================================

DROP FUNCTION rename_catalog_file(BIGINT, UUID, TEXT, TEXT, TEXT, catalog_fact_provenance);
DROP FUNCTION move_catalog_file(BIGINT, UUID, TEXT, TEXT, TEXT, catalog_fact_provenance);
DROP FUNCTION relocate_catalog_file(BIGINT, UUID, TEXT, TEXT, TEXT, catalog_fact_provenance);
DROP FUNCTION relocate_catalog_folder_contents(BIGINT[], UUID[], TEXT, TEXT, TEXT, catalog_fact_provenance);
DROP FUNCTION apply_location_change(BIGINT, UUID, TEXT, TEXT, TEXT, TEXT, catalog_fact_provenance);
DROP FUNCTION mark_catalog_files_missing(BIGINT[], UUID[], catalog_fact_provenance);
DROP FUNCTION mark_catalog_files_deleted(BIGINT[], UUID[], catalog_fact_provenance);
DROP FUNCTION record_catalog_files_present(BIGINT[], UUID[], catalog_fact_provenance);
DROP FUNCTION apply_content_change(BIGINT, BIGINT, TEXT, TEXT, BIGINT, TIMESTAMPTZ, UUID, catalog_fact_provenance);

DROP TABLE catalog_file_event;

-- The operation keeps pointing at the fact it reserved, under the new name.
ALTER TABLE movement RENAME COLUMN catalog_file_event_public_id TO catalog_event_public_id;
ALTER TABLE movement RENAME CONSTRAINT uk_movement_catalog_file_event_public_id TO uk_movement_catalog_event_public_id;

-- ============================================================
-- The journal
-- ============================================================

CREATE TABLE catalog_event (
    id BIGSERIAL PRIMARY KEY,

    -- Chosen by the caller before it acts, so a retry names the same fact.
    catalog_event_public_id UUID NOT NULL,

    -- No foreign key, on purpose: the fact is about a file that may since have
    -- been purged, and that is exactly when somebody asks where it went. Ids come
    -- from a sequence and are never handed out twice.
    catalog_file_id BIGINT NOT NULL,

    -- The position of the fact in the life of its file, without gaps.
    seq INTEGER NOT NULL,

    event_type VARCHAR(32) NOT NULL,

    -- Where the file was before the fact and where the catalog places it after,
    -- for every fact. A fact that does not move the file names the same place
    -- twice, which is what lets the location be read off the last fact alone.
    path_before TEXT,
    path_after TEXT,
    path_flavor VARCHAR(16),

    -- What the file held after the fact, for the facts that are about content:
    -- CATALOGUED is the first revision and every CONTENT_CHANGED the next one.
    content_revision BIGINT,
    sha256 VARCHAR(64),
    size_bytes BIGINT,
    modified_at TIMESTAMPTZ,

    occurred_at TIMESTAMPTZ NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    source VARCHAR(64) NOT NULL,
    evidence_kind VARCHAR(64) NOT NULL,

    filesystem_identity_kind VARCHAR(64),
    filesystem_identity_scope VARCHAR(255),
    filesystem_identity_value VARCHAR(255),

    CONSTRAINT uk_catalog_event_public_id UNIQUE (catalog_event_public_id),
    CONSTRAINT uk_catalog_event_file_seq UNIQUE (catalog_file_id, seq),

    CONSTRAINT ck_catalog_event_type CHECK (event_type IN ('CATALOGUED', 'RENAMED', 'MOVED', 'CONTENT_CHANGED',
        'MISSING', 'REAPPEARED', 'QUARANTINED', 'RESTORED', 'DELETED', 'PURGED')),

    -- A file's history begins when it is catalogued, and only then.
    CONSTRAINT ck_catalog_event_catalogued_first CHECK ((seq = 1) = (event_type = 'CATALOGUED')),

    CONSTRAINT ck_catalog_event_place CHECK (
        (path_before IS NULL) = (event_type = 'CATALOGUED')
        AND (path_after IS NULL) = (event_type = 'PURGED')
        AND path_flavor IS NOT NULL),

    CONSTRAINT ck_catalog_event_content CHECK (
        (content_revision IS NOT NULL) = (event_type IN ('CATALOGUED', 'CONTENT_CHANGED'))
        AND (event_type <> 'CONTENT_CHANGED' OR sha256 IS NOT NULL)),

    CONSTRAINT ck_catalog_event_identity_pairing CHECK (
        num_nonnulls(filesystem_identity_kind, filesystem_identity_scope, filesystem_identity_value) IN (0, 3)),
    CONSTRAINT ck_catalog_event_identity_evidence CHECK (
        evidence_kind <> 'FILESYSTEM_IDENTITY_MATCH' OR filesystem_identity_value IS NOT NULL)
);

CREATE INDEX ix_catalog_event_occurred_at ON catalog_event (occurred_at);

COMMENT ON TABLE catalog_event IS 'The journal of the catalog: every change of place, lifecycle or content of a file, from the moment it was catalogued to the moment it was purged, one immutable row per fact. Written only through append_catalog_events; the projection in catalog_file and catalog_file_location is what the screens read, and the two tell the same story.';

-- Immutability is the schema's, not a discipline. A fact that turns out wrong
-- is answered by a later fact, never by editing the earlier one.
CREATE FUNCTION refuse_catalog_event_change()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'The catalog journal is append-only: % is refused', TG_OP USING ERRCODE = 'NB011';
END;
$$;

CREATE TRIGGER tg_catalog_event_immutable
    BEFORE UPDATE OR DELETE ON catalog_event
    FOR EACH ROW EXECUTE FUNCTION refuse_catalog_event_change();

CREATE TRIGGER tg_catalog_event_not_truncated
    BEFORE TRUNCATE ON catalog_event
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_catalog_event_change();

-- ============================================================
-- The vocabulary and its transitions, in one place
-- ============================================================

-- Place and lifecycle are separate dimensions: a lost file can be repointed
-- before it is met again, and what a file holds can be learned whatever the
-- catalog counts it as. Only the facts about lifecycle are tied to one.
CREATE FUNCTION catalog_event_follows(p_event_type TEXT, p_lifecycle TEXT)
RETURNS BOOLEAN
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT CASE p_event_type
        WHEN 'CATALOGUED' THEN p_lifecycle = 'ACTIVE'
        WHEN 'RENAMED' THEN p_lifecycle IN ('ACTIVE', 'MISSING')
        WHEN 'MOVED' THEN p_lifecycle IN ('ACTIVE', 'MISSING')
        WHEN 'CONTENT_CHANGED' THEN p_lifecycle IN ('ACTIVE', 'MISSING', 'DELETED')
        WHEN 'MISSING' THEN p_lifecycle = 'ACTIVE'
        WHEN 'REAPPEARED' THEN p_lifecycle IN ('MISSING', 'DELETED')
        WHEN 'QUARANTINED' THEN p_lifecycle IN ('ACTIVE', 'MISSING')
        WHEN 'RESTORED' THEN p_lifecycle IN ('DELETED', 'MISSING')
        WHEN 'DELETED' THEN p_lifecycle IN ('ACTIVE', 'MISSING')
        WHEN 'PURGED' THEN p_lifecycle IS NOT NULL
        ELSE FALSE
    END;
$$;

COMMENT ON FUNCTION catalog_event_follows(TEXT, TEXT) IS 'Whether a fact of this type can happen to a file the catalog currently counts as this lifecycle. The one statement of the transitions; the replay test reads the same table from the other side.';

-- What the catalog counts the file as after the fact. NULL for a fact that
-- leaves the lifecycle alone.
CREATE FUNCTION catalog_event_lifecycle(p_event_type TEXT)
RETURNS TEXT
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT CASE p_event_type
        WHEN 'CATALOGUED' THEN 'ACTIVE'
        WHEN 'MISSING' THEN 'MISSING'
        WHEN 'REAPPEARED' THEN 'ACTIVE'
        WHEN 'QUARANTINED' THEN 'DELETED'
        WHEN 'RESTORED' THEN 'ACTIVE'
        WHEN 'DELETED' THEN 'DELETED'
        ELSE NULL
    END;
$$;

-- ============================================================
-- The only INSERT into the journal
-- ============================================================

CREATE TYPE catalog_event_draft AS (
    catalog_event_public_id UUID,
    catalog_file_id BIGINT,
    event_type TEXT,
    path_before TEXT,
    path_after TEXT,
    path_flavor TEXT,
    content_revision BIGINT,
    sha256 TEXT,
    size_bytes BIGINT,
    modified_at TIMESTAMPTZ,
    provenance catalog_fact_provenance
);

COMMENT ON TYPE catalog_event_draft IS 'A fact a door is about to record, before the journal numbers it.';

-- Called by the doors before they touch the projection, so the transition is
-- judged against the lifecycle the fact starts from. The files are locked here
-- as well as by the door, in ascending order: the numbering below reads the last
-- fact of each file and would race without it.
CREATE FUNCTION append_catalog_events(p_drafts catalog_event_draft[])
RETURNS INTEGER
LANGUAGE plpgsql
AS $$
DECLARE
    v_refused RECORD;
    v_appended INT;
BEGIN
    IF p_drafts IS NULL OR cardinality(p_drafts) = 0 THEN
        RETURN 0;
    END IF;

    -- One fact per file per call keeps the numbering below a single lookup, and
    -- no door needs more: a door that had two things to say about one file would
    -- be two doors.
    IF EXISTS (SELECT 1 FROM unnest(p_drafts) d GROUP BY d.catalog_file_id HAVING count(*) > 1) THEN
        RAISE EXCEPTION 'A file appears twice among the facts of one call' USING ERRCODE = 'NB006';
    END IF;

    PERFORM 1 FROM catalog_file
        WHERE id IN (SELECT d.catalog_file_id FROM unnest(p_drafts) d)
        ORDER BY id
        FOR UPDATE;

    SELECT d.catalog_file_id, d.event_type, f.lifecycle_status, f.id IS NULL AS unknown,
           EXISTS (SELECT 1 FROM catalog_event e WHERE e.catalog_file_id = d.catalog_file_id) AS has_history
        INTO v_refused
        FROM unnest(p_drafts) d
        LEFT JOIN catalog_file f ON f.id = d.catalog_file_id
        WHERE f.id IS NULL
           OR NOT catalog_event_follows(d.event_type, f.lifecycle_status)
           OR (d.event_type = 'CATALOGUED')
              = EXISTS (SELECT 1 FROM catalog_event e WHERE e.catalog_file_id = d.catalog_file_id)
        LIMIT 1;

    IF FOUND THEN
        IF v_refused.unknown THEN
            RAISE EXCEPTION 'No catalog file %', v_refused.catalog_file_id USING ERRCODE = 'NB001';
        END IF;

        IF v_refused.event_type = 'CATALOGUED' AND v_refused.has_history THEN
            RAISE EXCEPTION 'Catalog file % was catalogued already', v_refused.catalog_file_id
                USING ERRCODE = 'NB009';
        END IF;

        IF v_refused.event_type <> 'CATALOGUED' AND NOT v_refused.has_history THEN
            RAISE EXCEPTION 'Catalog file % has no history: it was never catalogued, so it cannot be %',
                v_refused.catalog_file_id, v_refused.event_type USING ERRCODE = 'NB009';
        END IF;

        RAISE EXCEPTION 'Catalog file % cannot be % from %', v_refused.catalog_file_id, v_refused.event_type,
            v_refused.lifecycle_status USING ERRCODE = 'NB009';
    END IF;

    INSERT INTO catalog_event (catalog_event_public_id, catalog_file_id, seq, event_type, path_before, path_after,
            path_flavor, content_revision, sha256, size_bytes, modified_at, occurred_at, source, evidence_kind,
            filesystem_identity_kind, filesystem_identity_scope, filesystem_identity_value)
        SELECT d.catalog_event_public_id, d.catalog_file_id,
               COALESCE((SELECT max(e.seq) FROM catalog_event e WHERE e.catalog_file_id = d.catalog_file_id), 0)
                   + 1,
               d.event_type, d.path_before, d.path_after, d.path_flavor, d.content_revision, d.sha256,
               d.size_bytes, d.modified_at, (d.provenance).occurred_at, (d.provenance).source,
               (d.provenance).evidence_kind, (d.provenance).filesystem_identity_kind,
               (d.provenance).filesystem_identity_scope, (d.provenance).filesystem_identity_value
        FROM unnest(p_drafts) d;

    GET DIAGNOSTICS v_appended = ROW_COUNT;

    RETURN v_appended;
END;
$$;

COMMENT ON FUNCTION append_catalog_events(catalog_event_draft[]) IS 'Internal. The only INSERT into catalog_event: refuses a fact the file''s current lifecycle cannot take, a second CATALOGUED or a first fact that is not one, and numbers each fact after the last of its file. Called by the doors, never by the application.';

-- ============================================================
-- Guards: the projection changes only through a door
-- ============================================================

-- A door says it is the one writing by marking the transaction, and unmarks it
-- before it returns, so whatever the caller writes next through the entity is
-- judged as the caller's own write.
CREATE FUNCTION catalog_door_open()
RETURNS VOID
LANGUAGE sql
AS $$
    SELECT set_config('nimbus.catalog_door', 'open', true);
$$;

CREATE FUNCTION catalog_door_close()
RETURNS VOID
LANGUAGE sql
AS $$
    SELECT set_config('nimbus.catalog_door', '', true);
$$;

CREATE FUNCTION catalog_door_is_open()
RETURNS BOOLEAN
LANGUAGE sql
STABLE
AS $$
    SELECT current_setting('nimbus.catalog_door', true) IS NOT DISTINCT FROM 'open';
$$;

-- What the entity may still write on its own is everything that is not a fact:
-- names, types, timestamps the walk observed, the digest of a file that had
-- none. What it may not is the lifecycle, the revision, or a digest replacing
-- another - those have a door and a fact each.
CREATE FUNCTION guard_catalog_file()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF catalog_door_is_open() THEN
        RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
    END IF;

    IF TG_OP = 'INSERT' THEN
        IF NEW.lifecycle_status <> 'ACTIVE' OR NEW.content_revision <> 1 THEN
            RAISE EXCEPTION 'A file enters the catalog as ACTIVE at its first revision' USING ERRCODE = 'NB010';
        END IF;

        RETURN NEW;
    END IF;

    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Catalog file % leaves the catalog only by being purged', OLD.id USING ERRCODE = 'NB010';
    END IF;

    IF NEW.lifecycle_status IS DISTINCT FROM OLD.lifecycle_status
            OR NEW.lifecycle_changed_at IS DISTINCT FROM OLD.lifecycle_changed_at
            OR NEW.content_revision IS DISTINCT FROM OLD.content_revision
            OR (OLD.sha256 IS NOT NULL AND NEW.sha256 IS DISTINCT FROM OLD.sha256) THEN
        RAISE EXCEPTION 'Catalog file % changes lifecycle or content only through a door that records the fact',
            OLD.id USING ERRCODE = 'NB010';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER tg_catalog_file_guard
    BEFORE INSERT OR UPDATE OR DELETE ON catalog_file
    FOR EACH ROW EXECUTE FUNCTION guard_catalog_file();

-- The first placement is written beside the insert of its file, before the
-- file has a history; every one after that is a change of place, and has a
-- door. Which physical object holds the place is not a fact and stays free.
CREATE FUNCTION guard_catalog_file_location()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF catalog_door_is_open() THEN
        RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
    END IF;

    IF TG_OP = 'INSERT' THEN
        IF EXISTS (SELECT 1 FROM catalog_event WHERE catalog_file_id = NEW.catalog_file_id) THEN
            RAISE EXCEPTION 'Catalog file % is already catalogued and changes place only through a door',
                NEW.catalog_file_id USING ERRCODE = 'NB010';
        END IF;

        RETURN NEW;
    END IF;

    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'The placement of catalog file % goes only with the file', OLD.catalog_file_id
            USING ERRCODE = 'NB010';
    END IF;

    IF NEW.current_path IS DISTINCT FROM OLD.current_path OR NEW.path_flavor IS DISTINCT FROM OLD.path_flavor THEN
        RAISE EXCEPTION 'Catalog file % changes place only through a door that records the fact',
            OLD.catalog_file_id USING ERRCODE = 'NB010';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER tg_catalog_file_location_guard
    BEFORE INSERT OR UPDATE OR DELETE ON catalog_file_location
    FOR EACH ROW EXECUTE FUNCTION guard_catalog_file_location();

-- Checked at commit rather than at the insert: the file, its placement and the
-- fact are three writes of one transaction, and only the end of it can say
-- whether all three happened.
CREATE FUNCTION require_catalogued_fact()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM catalog_file WHERE id = NEW.id)
            AND NOT EXISTS (SELECT 1 FROM catalog_event WHERE catalog_file_id = NEW.id AND seq = 1) THEN
        RAISE EXCEPTION 'Catalog file % was inserted without the fact that catalogued it', NEW.id
            USING ERRCODE = 'NB010';
    END IF;

    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER tg_catalog_file_catalogued
    AFTER INSERT ON catalog_file
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION require_catalogued_fact();

-- ============================================================
-- Cataloguing
-- ============================================================

-- The file and its placement were written by the pass that found it; this says
-- so, once per file. A file that already has a history is not catalogued twice,
-- which is what makes a retried batch write nothing the second time.
CREATE FUNCTION catalogue_catalog_files(p_catalog_file_ids BIGINT[], p_event_public_ids UUID[],
        p_provenance catalog_fact_provenance)
RETURNS INTEGER
LANGUAGE plpgsql
AS $$
DECLARE
    v_supplied INT;
    v_catalogued INT;
BEGIN
    IF p_catalog_file_ids IS NULL OR p_event_public_ids IS NULL OR (p_provenance).occurred_at IS NULL
            OR (p_provenance).source IS NULL OR (p_provenance).evidence_kind IS NULL THEN
        RAISE EXCEPTION 'Cataloguing files needs the files, their event identities and how it is known'
            USING ERRCODE = 'NB006';
    END IF;

    v_supplied := array_length(p_catalog_file_ids, 1);

    IF v_supplied IS DISTINCT FROM array_length(p_event_public_ids, 1) THEN
        RAISE EXCEPTION 'Every file needs exactly one event identity: % files, % identities', v_supplied,
            array_length(p_event_public_ids, 1) USING ERRCODE = 'NB006';
    END IF;

    IF v_supplied IS NULL THEN
        RETURN 0;
    END IF;

    IF EXISTS (
        SELECT 1 FROM unnest(p_catalog_file_ids) AS i(catalog_file_id)
        WHERE NOT EXISTS (SELECT 1 FROM catalog_file_location l WHERE l.catalog_file_id = i.catalog_file_id)
    ) THEN
        RAISE EXCEPTION 'A file is catalogued at a place: one of these has none' USING ERRCODE = 'NB002';
    END IF;

    SELECT append_catalog_events(array_agg(ROW(i.event_id, i.catalog_file_id, 'CATALOGUED', NULL,
                l.current_path, l.path_flavor, f.content_revision, f.sha256, f.size_bytes, f.modified_at,
                p_provenance)::catalog_event_draft ORDER BY i.catalog_file_id))
        INTO v_catalogued
        FROM unnest(p_catalog_file_ids, p_event_public_ids) AS i(catalog_file_id, event_id)
        JOIN catalog_file f ON f.id = i.catalog_file_id
        JOIN catalog_file_location l ON l.catalog_file_id = i.catalog_file_id
        WHERE NOT EXISTS (SELECT 1 FROM catalog_event e WHERE e.catalog_file_id = i.catalog_file_id);

    RETURN COALESCE(v_catalogued, 0);
END;
$$;

COMMENT ON FUNCTION catalogue_catalog_files(BIGINT[], UUID[], catalog_fact_provenance) IS 'Records that files were catalogued, as the first fact of each: where it was found and what it held. Called in the transaction that inserted them; a file that reaches commit without this fact is refused.';

-- ============================================================
-- Changes of place
-- ============================================================

-- Internal. Every change of place, including the two that change the lifecycle
-- with it - into quarantine and back out of it - goes through here.
CREATE FUNCTION apply_location_change(p_catalog_file_id BIGINT, p_event_public_id UUID, p_event_type TEXT,
        p_expected_old_path TEXT, p_new_path TEXT, p_path_flavor TEXT, p_provenance catalog_fact_provenance)
RETURNS TABLE(event_id BIGINT, current_path TEXT, path_key TEXT, current_folder TEXT, replayed BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    v_event catalog_event%ROWTYPE;
    v_location catalog_file_location%ROWTYPE;
    v_lifecycle TEXT;
    v_new_key TEXT;
    v_occupants INT;
BEGIN
    IF p_catalog_file_id IS NULL OR p_event_public_id IS NULL OR p_event_type IS NULL
            OR p_new_path IS NULL OR p_path_flavor IS NULL OR (p_provenance).occurred_at IS NULL
            OR (p_provenance).source IS NULL OR (p_provenance).evidence_kind IS NULL THEN
        RAISE EXCEPTION 'A location change needs the file, the event, the destination, where it came from and how it is known'
            USING ERRCODE = 'NB006';
    END IF;

    v_new_key := canonicalize_catalog_path(p_new_path, p_path_flavor);

    -- The destination is locked before it is examined, and the lock is over the
    -- place rather than over a row: the row a second transaction is about to write
    -- there does not exist yet, so there is nothing for it to wait on. Folder before
    -- path, always - the folder lock is what a relocation of a whole directory
    -- holds, and the fixed order is what stops the two from deadlocking.
    PERFORM pg_advisory_xact_lock(catalog_place_lock_key(p_path_flavor,
        canonicalize_catalog_path(parent_catalog_path(p_new_path, p_path_flavor), p_path_flavor)));
    PERFORM pg_advisory_xact_lock(catalog_place_lock_key(p_path_flavor, v_new_key));

    -- Idempotency is settled before anything about the current state is read: a
    -- caller retrying after a lost response describes the world as it was before
    -- its own successful write, and judged against the world now it would be
    -- refused for having worked.
    SELECT * INTO v_event FROM catalog_event e WHERE e.catalog_event_public_id = p_event_public_id;

    IF FOUND THEN
        IF v_event.catalog_file_id <> p_catalog_file_id OR v_event.event_type <> p_event_type
                OR v_event.path_after IS DISTINCT FROM p_new_path
                OR v_event.path_before IS DISTINCT FROM p_expected_old_path
                OR v_event.evidence_kind IS DISTINCT FROM (p_provenance).evidence_kind THEN
            RAISE EXCEPTION 'Event % was already recorded describing something else', p_event_public_id
                USING ERRCODE = 'NB005';
        END IF;

        SELECT * INTO v_location FROM catalog_file_location l WHERE l.catalog_file_id = p_catalog_file_id;

        RETURN QUERY SELECT v_event.id, v_location.current_path, v_location.path_key,
                v_location.current_folder, TRUE;

        RETURN;
    END IF;

    SELECT f.lifecycle_status INTO v_lifecycle FROM catalog_file f WHERE f.id = p_catalog_file_id FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'No catalog file %', p_catalog_file_id USING ERRCODE = 'NB001';
    END IF;

    SELECT * INTO v_location FROM catalog_file_location l
        WHERE l.catalog_file_id = p_catalog_file_id FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Catalog file % has no location to change', p_catalog_file_id USING ERRCODE = 'NB002';
    END IF;

    -- Compared as written rather than canonically: a caller that believes the file
    -- is at one spelling and finds it at another is working from an outdated view
    -- even when the two spellings mean the same place.
    IF p_expected_old_path IS NOT NULL AND v_location.current_path <> p_expected_old_path THEN
        RAISE EXCEPTION 'Catalog file % is at % and not at %', p_catalog_file_id, v_location.current_path,
            p_expected_old_path USING ERRCODE = 'NB003';
    END IF;

    -- Only a file that is actually there occupies the place. One that went missing
    -- keeps its path as the last thing known about it, and a removed one is out of
    -- the library's namespace - neither is in the way of an arrival. The file being
    -- moved cannot block itself, which is what makes a case-only rename possible.
    SELECT count(*) INTO v_occupants
        FROM catalog_file_location l
        JOIN catalog_file m ON m.id = l.catalog_file_id
        WHERE l.path_flavor = p_path_flavor
            AND l.path_key = v_new_key
            AND m.lifecycle_status = 'ACTIVE'
            AND l.catalog_file_id <> p_catalog_file_id;

    IF v_occupants > 1 THEN
        RAISE EXCEPTION 'More than one present catalog file already occupies %', p_new_path
            USING ERRCODE = 'NB008';
    END IF;

    IF v_occupants = 1 THEN
        RAISE EXCEPTION 'Another present catalog file already occupies %', p_new_path USING ERRCODE = 'NB004';
    END IF;

    PERFORM append_catalog_events(ARRAY[ROW(p_event_public_id, p_catalog_file_id, p_event_type,
        v_location.current_path, p_new_path, p_path_flavor, NULL, NULL, NULL, NULL,
        p_provenance)::catalog_event_draft]);

    PERFORM catalog_door_open();

    -- path_key and current_folder are generated, and naming them here would be
    -- this function claiming to know a rule the table owns. The identity travels
    -- to the placement only when one was observed: an observer that could not
    -- supply one leaves the stored identity alone rather than erasing it.
    UPDATE catalog_file_location l
        SET current_path = p_new_path, path_flavor = p_path_flavor, updated_at = CURRENT_TIMESTAMP,
            filesystem_identity_kind = COALESCE((p_provenance).filesystem_identity_kind,
                l.filesystem_identity_kind),
            filesystem_identity_scope = CASE WHEN (p_provenance).filesystem_identity_kind IS NOT NULL
                THEN (p_provenance).filesystem_identity_scope ELSE l.filesystem_identity_scope END,
            filesystem_identity_value = CASE WHEN (p_provenance).filesystem_identity_kind IS NOT NULL
                THEN (p_provenance).filesystem_identity_value ELSE l.filesystem_identity_value END
        WHERE l.catalog_file_id = p_catalog_file_id;

    IF catalog_event_lifecycle(p_event_type) IS NOT NULL THEN
        UPDATE catalog_file f
            SET lifecycle_status = catalog_event_lifecycle(p_event_type),
                lifecycle_changed_at = (p_provenance).occurred_at
            WHERE f.id = p_catalog_file_id;
    END IF;

    PERFORM catalog_door_close();

    SELECT * INTO v_location FROM catalog_file_location l WHERE l.catalog_file_id = p_catalog_file_id;

    RETURN QUERY SELECT (SELECT e.id FROM catalog_event e WHERE e.catalog_event_public_id = p_event_public_id),
            v_location.current_path, v_location.path_key, v_location.current_folder, FALSE;
END;
$$;

COMMENT ON FUNCTION apply_location_change(BIGINT, UUID, TEXT, TEXT, TEXT, TEXT, catalog_fact_provenance) IS 'Internal. The only way a known file changes place: records the fact and moves the projection in one transaction, and for QUARANTINED and RESTORED changes the lifecycle with it. Call one of the wrappers.';

CREATE FUNCTION rename_catalog_file(p_catalog_file_id BIGINT, p_catalog_event_public_id UUID,
        p_expected_old_path TEXT, p_new_path TEXT, p_path_flavor TEXT, p_provenance catalog_fact_provenance)
RETURNS TABLE(event_id BIGINT, current_path TEXT, path_key TEXT, current_folder TEXT, replayed BOOLEAN)
LANGUAGE plpgsql
AS $$
BEGIN
    IF p_expected_old_path IS NULL THEN
        RAISE EXCEPTION 'A rename has to say what the file was called' USING ERRCODE = 'NB006';
    END IF;

    IF catalog_location_change_type(p_expected_old_path, p_new_path, p_path_flavor) <> 'RENAMED' THEN
        RAISE EXCEPTION 'A rename stays in its folder: % is not in the folder of %', p_new_path,
            p_expected_old_path USING ERRCODE = 'NB007';
    END IF;

    -- Compared as written, so changing only the case of a name on Windows is a
    -- rename even though the canonical key does not move.
    IF p_expected_old_path = p_new_path THEN
        RAISE EXCEPTION 'A rename changes the name' USING ERRCODE = 'NB007';
    END IF;

    RETURN QUERY SELECT * FROM apply_location_change(p_catalog_file_id, p_catalog_event_public_id, 'RENAMED',
        p_expected_old_path, p_new_path, p_path_flavor, p_provenance);
END;
$$;

COMMENT ON FUNCTION rename_catalog_file(BIGINT, UUID, TEXT, TEXT, TEXT, catalog_fact_provenance) IS 'A file keeps its folder and changes its name. Refuses a change that leaves the folder, which is a move.';

CREATE FUNCTION move_catalog_file(p_catalog_file_id BIGINT, p_catalog_event_public_id UUID,
        p_expected_old_path TEXT, p_new_path TEXT, p_path_flavor TEXT, p_provenance catalog_fact_provenance)
RETURNS TABLE(event_id BIGINT, current_path TEXT, path_key TEXT, current_folder TEXT, replayed BOOLEAN)
LANGUAGE plpgsql
AS $$
BEGIN
    IF p_expected_old_path IS NULL THEN
        RAISE EXCEPTION 'A move has to say where the file was' USING ERRCODE = 'NB006';
    END IF;

    -- A move that also renames is still one move: the file went somewhere else, and
    -- what it is called there is part of where it now is.
    IF catalog_location_change_type(p_expected_old_path, p_new_path, p_path_flavor) <> 'MOVED' THEN
        RAISE EXCEPTION 'A move leaves its folder: % is already in the folder of %', p_new_path,
            p_expected_old_path USING ERRCODE = 'NB007';
    END IF;

    RETURN QUERY SELECT * FROM apply_location_change(p_catalog_file_id, p_catalog_event_public_id, 'MOVED',
        p_expected_old_path, p_new_path, p_path_flavor, p_provenance);
END;
$$;

COMMENT ON FUNCTION move_catalog_file(BIGINT, UUID, TEXT, TEXT, TEXT, catalog_fact_provenance) IS 'A file goes to another folder, with or without a new name on arrival. Refuses a change that stays put, which is a rename.';

CREATE FUNCTION relocate_catalog_file(p_catalog_file_id BIGINT, p_catalog_event_public_id UUID,
        p_expected_old_path TEXT, p_new_path TEXT, p_path_flavor TEXT, p_provenance catalog_fact_provenance)
RETURNS TABLE(event_id BIGINT, current_path TEXT, path_key TEXT, current_folder TEXT, replayed BOOLEAN)
LANGUAGE plpgsql
AS $$
BEGIN
    IF p_expected_old_path IS NULL THEN
        RAISE EXCEPTION 'A relocation has to say where the file was' USING ERRCODE = 'NB006';
    END IF;

    IF p_expected_old_path = p_new_path THEN
        RAISE EXCEPTION 'A relocation goes somewhere: % is where the file already is', p_new_path
            USING ERRCODE = 'NB007';
    END IF;

    RETURN QUERY SELECT * FROM apply_location_change(p_catalog_file_id, p_catalog_event_public_id,
        catalog_location_change_type(p_expected_old_path, p_new_path, p_path_flavor), p_expected_old_path,
        p_new_path, p_path_flavor, p_provenance);
END;
$$;

COMMENT ON FUNCTION relocate_catalog_file(BIGINT, UUID, TEXT, TEXT, TEXT, catalog_fact_provenance) IS 'A file goes somewhere, and the fact is classified rather than asserted. For callers that compute a destination instead of naming an intention.';

-- Into quarantine and out of it are one fact each, not a move plus a change of
-- lifecycle: the reason the file went somewhere else is the whole of what
-- happened to it, and two facts would let a reader see one without the other.
CREATE FUNCTION quarantine_catalog_file(p_catalog_file_id BIGINT, p_catalog_event_public_id UUID,
        p_expected_old_path TEXT, p_new_path TEXT, p_path_flavor TEXT, p_provenance catalog_fact_provenance)
RETURNS TABLE(event_id BIGINT, current_path TEXT, path_key TEXT, current_folder TEXT, replayed BOOLEAN)
LANGUAGE plpgsql
AS $$
BEGIN
    IF p_expected_old_path IS NULL THEN
        RAISE EXCEPTION 'Quarantining has to say where the file was' USING ERRCODE = 'NB006';
    END IF;

    RETURN QUERY SELECT * FROM apply_location_change(p_catalog_file_id, p_catalog_event_public_id,
        'QUARANTINED', p_expected_old_path, p_new_path, p_path_flavor, p_provenance);
END;
$$;

COMMENT ON FUNCTION quarantine_catalog_file(BIGINT, UUID, TEXT, TEXT, TEXT, catalog_fact_provenance) IS 'A file goes into quarantine: its new place and its removal from the files the catalog counts, as one fact.';

CREATE FUNCTION restore_catalog_file(p_catalog_file_id BIGINT, p_catalog_event_public_id UUID,
        p_expected_old_path TEXT, p_new_path TEXT, p_path_flavor TEXT, p_provenance catalog_fact_provenance)
RETURNS TABLE(event_id BIGINT, current_path TEXT, path_key TEXT, current_folder TEXT, replayed BOOLEAN)
LANGUAGE plpgsql
AS $$
BEGIN
    IF p_expected_old_path IS NULL THEN
        RAISE EXCEPTION 'Restoring has to say where the file was' USING ERRCODE = 'NB006';
    END IF;

    RETURN QUERY SELECT * FROM apply_location_change(p_catalog_file_id, p_catalog_event_public_id,
        'RESTORED', p_expected_old_path, p_new_path, p_path_flavor, p_provenance);
END;
$$;

COMMENT ON FUNCTION restore_catalog_file(BIGINT, UUID, TEXT, TEXT, TEXT, catalog_fact_provenance) IS 'A removed or lost file is put back by an operation of ours: its new place and its return to the files the catalog counts, as one fact.';

CREATE FUNCTION relocate_catalog_folder_contents(p_catalog_file_ids BIGINT[], p_catalog_event_public_ids UUID[],
        p_old_root TEXT, p_new_root TEXT, p_path_flavor TEXT, p_provenance catalog_fact_provenance)
RETURNS TABLE(files_relocated INTEGER, replayed BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    v_old_key TEXT;
    v_new_key TEXT;
    v_supplied INT;
    v_known INT;
    v_under_root INT;
    v_occupied INT;
    v_moved INT;
    v_folder BIGINT;
BEGIN
    IF p_catalog_file_ids IS NULL OR p_catalog_event_public_ids IS NULL OR p_old_root IS NULL
            OR p_new_root IS NULL OR p_path_flavor IS NULL OR (p_provenance).occurred_at IS NULL
            OR (p_provenance).source IS NULL OR (p_provenance).evidence_kind IS NULL THEN
        RAISE EXCEPTION 'A relocation needs both roots, the files, their event identities, where it came from and how it is known'
            USING ERRCODE = 'NB006';
    END IF;

    -- A folder's identity is not any of its files' identities, and this writes one
    -- fact per file. Rather than quietly drop what it was handed, it refuses.
    IF (p_provenance).filesystem_identity_kind IS NOT NULL THEN
        RAISE EXCEPTION 'A folder relocation cannot carry a filesystem identity: it is one object and these are '
            'many facts' USING ERRCODE = 'NB006';
    END IF;

    v_supplied := array_length(p_catalog_file_ids, 1);

    IF v_supplied IS DISTINCT FROM array_length(p_catalog_event_public_ids, 1) THEN
        RAISE EXCEPTION 'Every file needs exactly one event identity: % files, % identities', v_supplied,
            array_length(p_catalog_event_public_ids, 1) USING ERRCODE = 'NB006';
    END IF;

    -- A folder with no catalogued file under it is renamed on disk and the catalog
    -- has nothing to say about it.
    IF v_supplied IS NULL THEN
        RETURN QUERY SELECT 0, FALSE;

        RETURN;
    END IF;

    IF EXISTS (SELECT 1 FROM unnest(p_catalog_event_public_ids) AS e(id)
            GROUP BY e.id HAVING count(*) > 1) THEN
        RAISE EXCEPTION 'Two files were given the same event identity' USING ERRCODE = 'NB006';
    END IF;

    v_old_key := canonicalize_catalog_path(p_old_root, p_path_flavor);
    v_new_key := canonicalize_catalog_path(p_new_root, p_path_flavor);

    IF v_old_key = v_new_key AND p_old_root = p_new_root THEN
        RAISE EXCEPTION 'A relocation goes somewhere: % is where the folder already is', p_new_root
            USING ERRCODE = 'NB007';
    END IF;

    -- The destination root first, and before anything is read: it is the one lock
    -- key both this call and any competing relocation into the same folder can
    -- name from their arguments alone.
    PERFORM pg_advisory_xact_lock(catalog_place_lock_key(p_path_flavor, v_new_key));

    -- Idempotency, all or none, before anything about the current state is read.
    -- A batch where some identities were recorded and some were not is not a
    -- retry of anything - it is two operations wearing one name.
    SELECT count(*) INTO v_known FROM catalog_event e
        WHERE e.catalog_event_public_id = ANY(p_catalog_event_public_ids);

    IF v_known = v_supplied THEN
        IF EXISTS (
            SELECT 1
            FROM unnest(p_catalog_file_ids, p_catalog_event_public_ids) AS i(catalog_file_id, event_id)
            JOIN catalog_event e ON e.catalog_event_public_id = i.event_id
            WHERE e.catalog_file_id <> i.catalog_file_id OR e.source IS DISTINCT FROM (p_provenance).source
        ) THEN
            RAISE EXCEPTION 'This batch of event identities was already recorded describing something else'
                USING ERRCODE = 'NB005';
        END IF;

        RETURN QUERY SELECT v_supplied, TRUE;

        RETURN;
    END IF;

    IF v_known > 0 THEN
        RAISE EXCEPTION 'Of % event identities, % were already recorded and % were not', v_supplied, v_known,
            v_supplied - v_known USING ERRCODE = 'NB005';
    END IF;

    -- Every distinct destination folder, ascending by key, so that two relocations
    -- whose destinations overlap queue rather than deadlock; by folder rather than
    -- by file because a lock per file would exhaust the lock table.
    FOR v_folder IN
        SELECT DISTINCT catalog_place_lock_key(p_path_flavor,
                canonicalize_catalog_path(parent_catalog_path(
                    p_new_root || substr(l.current_path, length(p_old_root) + 1), p_path_flavor), p_path_flavor))
        FROM catalog_file_location l
        WHERE l.catalog_file_id = ANY(p_catalog_file_ids)
        ORDER BY 1
    LOOP
        PERFORM pg_advisory_xact_lock(v_folder);
    END LOOP;

    -- Then the rows themselves, ascending by id - the order every door locks in.
    PERFORM 1 FROM catalog_file f WHERE f.id = ANY(p_catalog_file_ids) ORDER BY f.id FOR UPDATE;

    -- Every file the caller named must be under the old root, and every file under
    -- the old root must have been named - one that arrived while the caller was
    -- reading would otherwise be left behind.
    SELECT count(*) INTO v_under_root
        FROM catalog_file_location l
        WHERE l.path_flavor = p_path_flavor
          AND starts_with(l.path_key, v_old_key || '/');

    IF v_under_root <> v_supplied OR EXISTS (
        SELECT 1 FROM catalog_file_location l
        WHERE l.catalog_file_id = ANY(p_catalog_file_ids)
          AND (l.path_flavor <> p_path_flavor
               OR NOT starts_with(l.path_key, v_old_key || '/')
               OR canonicalize_catalog_path(substr(l.current_path, 1, length(p_old_root)), p_path_flavor)
                  IS DISTINCT FROM v_old_key)
    ) THEN
        RAISE EXCEPTION 'The folder % no longer holds exactly the % file(s) this was asked for', p_old_root,
            v_supplied USING ERRCODE = 'NB003';
    END IF;

    -- Every destination free, or none of it happens.
    SELECT count(*) INTO v_occupied
        FROM catalog_file_location moving
        JOIN catalog_file_location taken
          ON taken.path_flavor = p_path_flavor
         AND taken.path_key = canonicalize_catalog_path(
                 p_new_root || substr(moving.current_path, length(p_old_root) + 1), p_path_flavor)
        JOIN catalog_file m ON m.id = taken.catalog_file_id
        WHERE moving.catalog_file_id = ANY(p_catalog_file_ids)
          AND m.lifecycle_status = 'ACTIVE'
          AND NOT (taken.catalog_file_id = ANY(p_catalog_file_ids));

    IF v_occupied > 0 THEN
        RAISE EXCEPTION 'Relocating % to % would land on % file(s) already there', p_old_root, p_new_root,
            v_occupied USING ERRCODE = 'NB004';
    END IF;

    -- Each file gets its own fact, classified by the same rule the single-file door
    -- states: what the user did was rename a folder, but what happened to a file
    -- inside it is that its folder changed, which is a move.
    PERFORM append_catalog_events(array_agg(ROW(i.event_id, i.catalog_file_id,
            catalog_location_change_type(l.current_path,
                p_new_root || substr(l.current_path, length(p_old_root) + 1), p_path_flavor),
            l.current_path, p_new_root || substr(l.current_path, length(p_old_root) + 1), p_path_flavor,
            NULL, NULL, NULL, NULL, p_provenance)::catalog_event_draft ORDER BY i.catalog_file_id))
        FROM unnest(p_catalog_file_ids, p_catalog_event_public_ids) AS i(catalog_file_id, event_id)
        JOIN catalog_file_location l ON l.catalog_file_id = i.catalog_file_id;

    PERFORM catalog_door_open();

    UPDATE catalog_file_location l
       SET current_path = p_new_root || substr(l.current_path, length(p_old_root) + 1),
           path_flavor = p_path_flavor, updated_at = CURRENT_TIMESTAMP
     WHERE l.catalog_file_id = ANY(p_catalog_file_ids);

    GET DIAGNOSTICS v_moved = ROW_COUNT;

    PERFORM catalog_door_close();

    RETURN QUERY SELECT v_moved, FALSE;
END;
$$;

COMMENT ON FUNCTION relocate_catalog_folder_contents(BIGINT[], UUID[], TEXT, TEXT, TEXT, catalog_fact_provenance) IS 'Every catalogued file under one folder moves to another, in one transaction, recording one fact per file. Serves both a folder rename and a folder move - which of the two it was is a statement about the folder, not about the files.';

-- ============================================================
-- Changes of lifecycle without a change of place
-- ============================================================

-- Internal. The three lifecycle doors differ only in which fact they record;
-- which files can take it is the transition table's to say, so a file the fact
-- does not apply to is left out rather than refused - a library still offline is
-- marked missing again on every pass, and must write nothing the second time.
CREATE FUNCTION apply_lifecycle_change(p_event_type TEXT, p_catalog_file_ids BIGINT[], p_event_public_ids UUID[],
        p_provenance catalog_fact_provenance)
RETURNS INTEGER
LANGUAGE plpgsql
AS $$
DECLARE
    v_supplied INT;
    v_files BIGINT[];
    v_drafts catalog_event_draft[];
BEGIN
    IF p_catalog_file_ids IS NULL OR p_event_public_ids IS NULL OR (p_provenance).occurred_at IS NULL
            OR (p_provenance).source IS NULL OR (p_provenance).evidence_kind IS NULL THEN
        RAISE EXCEPTION 'A change of lifecycle needs the files, their event identities and how it is known'
            USING ERRCODE = 'NB006';
    END IF;

    v_supplied := array_length(p_catalog_file_ids, 1);

    IF v_supplied IS DISTINCT FROM array_length(p_event_public_ids, 1) THEN
        RAISE EXCEPTION 'Every file needs exactly one event identity: % files, % identities', v_supplied,
            array_length(p_event_public_ids, 1) USING ERRCODE = 'NB006';
    END IF;

    IF v_supplied IS NULL THEN
        RETURN 0;
    END IF;

    PERFORM 1 FROM catalog_file f WHERE f.id = ANY(p_catalog_file_ids) ORDER BY f.id FOR UPDATE;

    -- The files that can take the fact, decided once: the same set is recorded and
    -- moved. The last known place goes on the fact, because it is what a person
    -- asking where a file went is asking about.
    SELECT array_agg(i.catalog_file_id ORDER BY i.catalog_file_id),
           array_agg(ROW(i.event_id, i.catalog_file_id, p_event_type, l.current_path, l.current_path,
               l.path_flavor, NULL, NULL, NULL, NULL, p_provenance)::catalog_event_draft
               ORDER BY i.catalog_file_id)
        INTO v_files, v_drafts
        FROM unnest(p_catalog_file_ids, p_event_public_ids) AS i(catalog_file_id, event_id)
        JOIN catalog_file f ON f.id = i.catalog_file_id
        JOIN catalog_file_location l ON l.catalog_file_id = i.catalog_file_id
        WHERE catalog_event_follows(p_event_type, f.lifecycle_status);

    IF v_files IS NULL THEN
        RETURN 0;
    END IF;

    PERFORM append_catalog_events(v_drafts);

    -- An already-missing file is not in the set, so it keeps the moment it first
    -- went missing, which is the clock the purge counts from.
    --
    -- The optimistic version is left alone. It used to move here so that an entity
    -- read before the change could not save the old lifecycle back over it; the
    -- entity no longer writes the lifecycle at all and the guard refuses anyone
    -- who tries, so moving it would only fail an unrelated save of the same row.
    PERFORM catalog_door_open();

    UPDATE catalog_file f
       SET lifecycle_status = catalog_event_lifecycle(p_event_type),
           lifecycle_changed_at = (p_provenance).occurred_at
     WHERE f.id = ANY(v_files);

    PERFORM catalog_door_close();

    RETURN cardinality(v_files);
END;
$$;

COMMENT ON FUNCTION apply_lifecycle_change(TEXT, BIGINT[], UUID[], catalog_fact_provenance) IS 'Internal. Records one lifecycle fact for each file that can take it and moves those files to the lifecycle the fact names. Call one of the wrappers.';

CREATE FUNCTION mark_catalog_files_missing(p_catalog_file_ids BIGINT[], p_event_public_ids UUID[],
        p_provenance catalog_fact_provenance)
RETURNS INTEGER
LANGUAGE sql
AS $$
    SELECT apply_lifecycle_change('MISSING', p_catalog_file_ids, p_event_public_ids, p_provenance);
$$;

COMMENT ON FUNCTION mark_catalog_files_missing(BIGINT[], UUID[], catalog_fact_provenance) IS 'Records that files the catalog believed present are not where it said. Only ACTIVE files take it; DELETED is a decision and is never overruled here. The last known location is kept.';

CREATE FUNCTION mark_catalog_files_deleted(p_catalog_file_ids BIGINT[], p_event_public_ids UUID[],
        p_provenance catalog_fact_provenance)
RETURNS INTEGER
LANGUAGE sql
AS $$
    SELECT apply_lifecycle_change('DELETED', p_catalog_file_ids, p_event_public_ids, p_provenance);
$$;

COMMENT ON FUNCTION mark_catalog_files_deleted(BIGINT[], UUID[], catalog_fact_provenance) IS 'Records that the user removed files. Only files the catalog still counts as present or lost take it, so removing the same folder twice writes nothing the second time.';

CREATE FUNCTION reappear_catalog_files(p_catalog_file_ids BIGINT[], p_event_public_ids UUID[],
        p_provenance catalog_fact_provenance)
RETURNS INTEGER
LANGUAGE sql
AS $$
    SELECT apply_lifecycle_change('REAPPEARED', p_catalog_file_ids, p_event_public_ids, p_provenance);
$$;

COMMENT ON FUNCTION reappear_catalog_files(BIGINT[], UUID[], catalog_fact_provenance) IS 'Records that files the catalog had lost or removed were met again where it placed them, and counts them again.';

-- ============================================================
-- Purging
-- ============================================================

-- The last fact a file has, and the only one written as the file leaves: the
-- projection goes, with everything that cascades from it, and the journal is
-- what remains to say it existed.
CREATE FUNCTION purge_catalog_files(p_catalog_file_ids BIGINT[], p_event_public_ids UUID[],
        p_provenance catalog_fact_provenance)
RETURNS INTEGER
LANGUAGE plpgsql
AS $$
DECLARE
    v_supplied INT;
    v_purged INT;
BEGIN
    IF p_catalog_file_ids IS NULL OR p_event_public_ids IS NULL OR (p_provenance).occurred_at IS NULL
            OR (p_provenance).source IS NULL OR (p_provenance).evidence_kind IS NULL THEN
        RAISE EXCEPTION 'Purging files needs the files, their event identities and how it is known'
            USING ERRCODE = 'NB006';
    END IF;

    v_supplied := array_length(p_catalog_file_ids, 1);

    IF v_supplied IS DISTINCT FROM array_length(p_event_public_ids, 1) THEN
        RAISE EXCEPTION 'Every file needs exactly one event identity: % files, % identities', v_supplied,
            array_length(p_event_public_ids, 1) USING ERRCODE = 'NB006';
    END IF;

    IF v_supplied IS NULL THEN
        RETURN 0;
    END IF;

    PERFORM 1 FROM catalog_file f WHERE f.id = ANY(p_catalog_file_ids) ORDER BY f.id FOR UPDATE;

    -- A file already purged has no row to join, so a purge asked twice records
    -- nothing the second time.
    SELECT append_catalog_events(array_agg(ROW(i.event_id, i.catalog_file_id, 'PURGED', l.current_path, NULL,
                l.path_flavor, NULL, NULL, NULL, NULL, p_provenance)::catalog_event_draft
                ORDER BY i.catalog_file_id))
        INTO v_purged
        FROM unnest(p_catalog_file_ids, p_event_public_ids) AS i(catalog_file_id, event_id)
        JOIN catalog_file_location l ON l.catalog_file_id = i.catalog_file_id;

    PERFORM catalog_door_open();

    DELETE FROM catalog_file f WHERE f.id = ANY(p_catalog_file_ids);

    PERFORM catalog_door_close();

    RETURN COALESCE(v_purged, 0);
END;
$$;

COMMENT ON FUNCTION purge_catalog_files(BIGINT[], UUID[], catalog_fact_provenance) IS 'Removes files from the catalog for good, with everything that cascades from them, after recording PURGED for each. The journal is not part of the cascade: it is what remains.';

-- ============================================================
-- Changes of content
-- ============================================================

CREATE FUNCTION apply_content_change(p_catalog_file_id BIGINT, p_expected_content_revision BIGINT,
        p_expected_sha256 TEXT, p_observed_sha256 TEXT, p_observed_size_bytes BIGINT,
        p_observed_modified_at TIMESTAMPTZ, p_catalog_event_public_id UUID,
        p_provenance catalog_fact_provenance)
RETURNS TABLE(outcome TEXT, content_revision BIGINT, event_id BIGINT)
LANGUAGE plpgsql
AS $$
DECLARE
    v_file catalog_file%ROWTYPE;
    v_location catalog_file_location%ROWTYPE;
BEGIN
    IF p_catalog_file_id IS NULL OR p_expected_content_revision IS NULL OR p_observed_sha256 IS NULL
            OR p_catalog_event_public_id IS NULL OR (p_provenance).occurred_at IS NULL
            OR (p_provenance).source IS NULL OR (p_provenance).evidence_kind IS NULL THEN
        RAISE EXCEPTION 'A content change needs the file, the state it was observed from, the new digest, the '
            'event identity and how it is known' USING ERRCODE = 'NB006';
    END IF;

    -- Locked before it is read, so two observers of one edit cannot both read the
    -- old digest and both believe they were first.
    SELECT * INTO v_file FROM catalog_file f WHERE f.id = p_catalog_file_id FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'No catalog file %', p_catalog_file_id USING ERRCODE = 'NB001';
    END IF;

    -- Asked first, and on the digest rather than on the revision: whoever else
    -- applied this transition already advanced the counter, and comparing counters
    -- would read their success as our staleness.
    IF v_file.sha256 IS NOT DISTINCT FROM p_observed_sha256 THEN
        RETURN QUERY SELECT 'ALREADY_CONVERGED'::TEXT, v_file.content_revision, NULL::BIGINT;

        RETURN;
    END IF;

    IF v_file.content_revision <> p_expected_content_revision THEN
        RETURN QUERY SELECT 'STALE_OBSERVATION'::TEXT, v_file.content_revision, NULL::BIGINT;

        RETURN;
    END IF;

    IF v_file.sha256 IS DISTINCT FROM p_expected_sha256 THEN
        RETURN QUERY SELECT 'CONFLICT'::TEXT, v_file.content_revision, NULL::BIGINT;

        RETURN;
    END IF;

    SELECT * INTO v_location FROM catalog_file_location l WHERE l.catalog_file_id = p_catalog_file_id;

    PERFORM append_catalog_events(ARRAY[ROW(p_catalog_event_public_id, p_catalog_file_id, 'CONTENT_CHANGED',
        v_location.current_path, v_location.current_path, v_location.path_flavor, v_file.content_revision + 1,
        p_observed_sha256, COALESCE(p_observed_size_bytes, v_file.size_bytes),
        COALESCE(p_observed_modified_at, v_file.modified_at), p_provenance)::catalog_event_draft]);

    PERFORM catalog_door_open();

    -- The generation advances exactly here, and nowhere else. Everything computed
    -- from the previous one is, from this statement on, describing a file that no
    -- longer exists - which is what lets a late job be refused instead of
    -- resurrecting it.
    UPDATE catalog_file f
        SET sha256 = p_observed_sha256,
            size_bytes = COALESCE(p_observed_size_bytes, f.size_bytes),
            modified_at = COALESCE(p_observed_modified_at, f.modified_at),
            content_revision = v_file.content_revision + 1,
            -- Derived from the bytes, and living on this row rather than in a table of
            -- its own: a JPEG replaced by a PNG at the same path would go on being
            -- described as a JPEG.
            mime_type = NULL,
            -- The answer to "when was the current content analysed", which it never
            -- has been; a recent instant would also filter the file out of the very
            -- rebuild this change queues.
            last_analysis = NULL
        WHERE f.id = p_catalog_file_id;

    -- The object holding the path may be a different one - an atomic replace swaps
    -- it without moving anything. Written only when the observer named one.
    IF (p_provenance).filesystem_identity_kind IS NOT NULL THEN
        UPDATE catalog_file_location l
            SET filesystem_identity_kind = (p_provenance).filesystem_identity_kind,
                filesystem_identity_scope = (p_provenance).filesystem_identity_scope,
                filesystem_identity_value = (p_provenance).filesystem_identity_value,
                updated_at = CURRENT_TIMESTAMP
            WHERE l.catalog_file_id = p_catalog_file_id;
    END IF;

    PERFORM catalog_door_close();

    RETURN QUERY SELECT 'APPLIED'::TEXT, v_file.content_revision + 1,
            (SELECT e.id FROM catalog_event e WHERE e.catalog_event_public_id = p_catalog_event_public_id);
END;
$$;

COMMENT ON FUNCTION apply_content_change(BIGINT, BIGINT, TEXT, TEXT, BIGINT, TIMESTAMPTZ, UUID, catalog_fact_provenance) IS 'The only way the catalog changes its mind about what a file contains: compares the state the caller observed from against the row under lock, and either applies the transition once - advancing content_revision and recording the fact - or says which of converged, stale and conflicting it met. Derived state is cleared by the caller in the same transaction.';