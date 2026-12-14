-- ============================================================
-- similarity_group: review candidates count as recoverable
--
-- A group's recoverable bytes summed only the files marked for deletion. A
-- similar group leaves every file but the kept one for review, so every group
-- read "0 B recuperaveis" while the suggested selection marked those files.
-- The bytes are now those of every member but the kept one.
--
-- The published groups are recomputed here from their members, so the screen
-- shows the right amount without a new analysis. A member whose catalog file
-- is gone adds nothing, as it would to a new analysis.
-- ============================================================
UPDATE similarity_group g
SET wasted_bytes = COALESCE((
    SELECT SUM(c.size_bytes)
    FROM similarity_group_member m
    JOIN catalog_file c ON c.catalog_file_public_id = m.catalog_file_public_id
    WHERE m.group_id = g.id
      AND m.verdict <> 'KEEP'
), 0);