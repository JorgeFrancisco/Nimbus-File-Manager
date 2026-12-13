package br.com.jorgemelo.nimbusfilemanager.shared.domain.model;

import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import br.com.jorgemelo.nimbusfilemanager.shared.SharedPostgresIntegrationTest;

/**
 * The catalog's journal, proved against the database that enforces it.
 *
 * <p>
 * Everything here is written in SQL rather than through the services, because
 * what is being proved is that the schema holds on its own: a write that skips
 * the doors - an entity saved by hand, a native statement, a future feature
 * that forgot - is refused by the database, not by a convention somebody has
 * to remember. Each refusal is the last statement of its test, because a
 * refused statement ends the transaction it ran in.
 *
 * <p>
 * The last test is the one the design rests on: replaying the journal gives
 * back the projection the screens read.
 */
class CatalogJournalIntegrationTest extends SharedPostgresIntegrationTest {

	private static final String PROVENANCE = "ROW(?::timestamptz, 'TEST', 'NIMBUS_OPERATION', NULL, NULL, NULL)"
			+ "::catalog_fact_provenance";

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void aCataloguedFileStartsItsHistoryAtOne() {
		long file = catalogued("/lib/a.jpg");

		Assertions.assertThat(facts(file)).containsExactly("1:CATALOGUED:null->/lib/a.jpg");
	}

	/**
	 * Every fact names where the file was before it and where it is after, so the
	 * place can be read off the last fact alone - and the numbering has no gaps,
	 * whichever door wrote each one.
	 */
	@Test
	void theHistoryIsNumberedWithoutGapsAndSaysWhereTheFileWas() {
		long file = catalogued("/lib/a.jpg");

		locationDoor("move_catalog_file", file, "/lib/a.jpg", "/lib/x/a.jpg");
		setDoor("mark_catalog_files_missing", file);
		setDoor("reappear_catalog_files", file);
		locationDoor("rename_catalog_file", file, "/lib/x/a.jpg", "/lib/x/b.jpg");

		Assertions.assertThat(facts(file)).containsExactly("1:CATALOGUED:null->/lib/a.jpg",
				"2:MOVED:/lib/a.jpg->/lib/x/a.jpg", "3:MISSING:/lib/x/a.jpg->/lib/x/a.jpg",
				"4:REAPPEARED:/lib/x/a.jpg->/lib/x/a.jpg", "5:RENAMED:/lib/x/a.jpg->/lib/x/b.jpg");
	}

	/** Cataloguing twice is not two facts: a file is catalogued once. */
	@Test
	void cataloguingAFileThatHasAHistoryWritesNothing() {
		long file = catalogued("/lib/a.jpg");

		Assertions.assertThat(setDoor("catalogue_catalog_files", file)).isZero();
		Assertions.assertThat(facts(file)).hasSize(1);
	}

	/** A fact that would not change the file is not written. */
	@Test
	void aLifecycleDoorSkipsAFileAlreadyInTheStateItWouldReach() {
		long file = catalogued("/lib/a.jpg");

		Assertions.assertThat(setDoor("mark_catalog_files_missing", file)).isEqualTo(1);
		Assertions.assertThat(setDoor("mark_catalog_files_missing", file)).isZero();
		Assertions.assertThat(facts(file)).hasSize(2);
	}

	/**
	 * Quarantine and restore move the file and change whether the catalog counts
	 * it, as one fact each - there is no moment in the history where a file is in
	 * quarantine but still counted.
	 */
	@Test
	void quarantineAndRestoreAreOneFactEach() {
		long file = catalogued("/lib/a.jpg");

		locationDoor("quarantine_catalog_file", file, "/lib/a.jpg", "/q/a.jpg");

		Assertions.assertThat(lifecycleOf(file)).isEqualTo("DELETED");

		locationDoor("restore_catalog_file", file, "/q/a.jpg", "/lib/a.jpg");

		Assertions.assertThat(lifecycleOf(file)).isEqualTo("ACTIVE");
		Assertions.assertThat(facts(file)).containsExactly("1:CATALOGUED:null->/lib/a.jpg",
				"2:QUARANTINED:/lib/a.jpg->/q/a.jpg", "3:RESTORED:/q/a.jpg->/lib/a.jpg");
	}

	/** A file the catalog lost can be put back by an operation of ours too. */
	@Test
	void aLostFileCanBeRestored() {
		long file = catalogued("/lib/a.jpg");

		setDoor("mark_catalog_files_missing", file);

		locationDoor("restore_catalog_file", file, "/lib/a.jpg", "/lib/b.jpg");

		Assertions.assertThat(lifecycleOf(file)).isEqualTo("ACTIVE");
	}

	/**
	 * Restoring a file that was never removed is a transition that does not
	 * exist.
	 */
	@Test
	void restoringAFileThatIsCountedIsRefused() {
		long file = catalogued("/lib/a.jpg");

		Assertions.assertThatThrownBy(() -> locationDoor("restore_catalog_file", file, "/lib/a.jpg", "/lib/b.jpg"))
				.satisfies(refusal -> Assertions.assertThat(stateOf(refusal)).isEqualTo("NB009"));
	}

	/**
	 * And quarantining one already removed is the same mistake from the other
	 * side.
	 */
	@Test
	void quarantiningAFileAlreadyRemovedIsRefused() {
		long file = catalogued("/lib/a.jpg");

		setDoor("mark_catalog_files_deleted", file);

		Assertions.assertThatThrownBy(() -> locationDoor("quarantine_catalog_file", file, "/lib/a.jpg", "/q/a.jpg"))
				.satisfies(refusal -> Assertions.assertThat(stateOf(refusal)).isEqualTo("NB009"));
	}

	/**
	 * A purge removes the file and everything hanging from it; its history is
	 * what remains, ending with the fact that it was purged and where from.
	 */
	@Test
	void aPurgedFileKeepsItsHistory() {
		long file = catalogued("/lib/a.jpg");

		setDoor("purge_catalog_files", file);

		Assertions.assertThat(count("SELECT count(*) FROM catalog_file WHERE id = ?", file)).isZero();
		Assertions.assertThat(facts(file)).containsExactly("1:CATALOGUED:null->/lib/a.jpg",
				"2:PURGED:/lib/a.jpg->null");
	}

	/**
	 * The stamp the retention window reads is the moment the fact says the change
	 * happened, not when it was written down.
	 */
	@Test
	void aLifecycleChangeIsStampedWithTheMomentOfItsFact() {
		long file = catalogued("/lib/a.jpg");

		Instant lostAt = Instant.parse("2020-03-01T10:00:00Z");

		setDoor("mark_catalog_files_missing", file, lostAt);

		Assertions.assertThat(jdbcTemplate.queryForObject("SELECT lifecycle_changed_at FROM catalog_file WHERE id = ?",
				Timestamp.class, file).toInstant()).isEqualTo(lostAt);
	}

	@Test
	void aFactCannotBeEdited() {
		long file = catalogued("/lib/a.jpg");

		Assertions.assertThatThrownBy(() -> jdbcTemplate
				.update("UPDATE catalog_event SET path_after = '/elsewhere' WHERE catalog_file_id = ?", file))
				.satisfies(refusal -> Assertions.assertThat(stateOf(refusal)).isEqualTo("NB011"));
	}

	@Test
	void aFactCannotBeDeleted() {
		long file = catalogued("/lib/a.jpg");

		Assertions.assertThatThrownBy(
				() -> jdbcTemplate.update("DELETE FROM catalog_event WHERE catalog_file_id = ?", file))
				.satisfies(refusal -> Assertions.assertThat(stateOf(refusal)).isEqualTo("NB011"));
	}

	@Test
	void theJournalCannotBeEmptied() {
		Assertions.assertThatThrownBy(() -> jdbcTemplate.execute("TRUNCATE catalog_event"))
				.satisfies(refusal -> Assertions.assertThat(stateOf(refusal)).isEqualTo("NB011"));
	}

	/** A file enters the catalog found, never already lost. */
	@Test
	void aFileCannotBeInsertedAlreadyMissing() {
		Assertions.assertThatThrownBy(() -> file("MISSING"))
				.satisfies(refusal -> Assertions.assertThat(stateOf(refusal)).isEqualTo("NB010"));
	}

	@Test
	void aLifecycleCannotBeWrittenAroundTheDoors() {
		long file = catalogued("/lib/a.jpg");

		Assertions.assertThatThrownBy(
				() -> jdbcTemplate.update("UPDATE catalog_file SET lifecycle_status = 'DELETED' WHERE id = ?", file))
				.satisfies(refusal -> Assertions.assertThat(stateOf(refusal)).isEqualTo("NB010"));
	}

	@Test
	void aPlaceCannotBeWrittenAroundTheDoors() {
		long file = catalogued("/lib/a.jpg");

		Assertions.assertThatThrownBy(() -> jdbcTemplate.update(
				"UPDATE catalog_file_location SET current_path = '/lib/b.jpg' WHERE catalog_file_id = ?", file))
				.satisfies(refusal -> Assertions.assertThat(stateOf(refusal)).isEqualTo("NB010"));
	}

	/** A digest on record is replaced only by the fact that the content changed. */
	@Test
	void aDigestOnRecordCannotBeOverwrittenAroundTheDoors() {
		long file = catalogued("/lib/a.jpg");

		jdbcTemplate.update("UPDATE catalog_file SET sha256 = 'first' WHERE id = ?", file);

		Assertions.assertThatThrownBy(
				() -> jdbcTemplate.update("UPDATE catalog_file SET sha256 = 'second' WHERE id = ?", file))
				.satisfies(refusal -> Assertions.assertThat(stateOf(refusal)).isEqualTo("NB010"));
	}

	/**
	 * What stays free, so the guards above are not read as freezing the row:
	 * learning a first digest, the observed size and the filesystem identity are
	 * not facts and need no door.
	 */
	@Test
	void whatIsNotAFactIsWrittenFreely() {
		long file = catalogued("/lib/a.jpg");

		jdbcTemplate.update("UPDATE catalog_file SET sha256 = 'learned', size_bytes = 2048 WHERE id = ?", file);
		jdbcTemplate.update("UPDATE catalog_file_location SET filesystem_identity_kind = 'FRN',"
				+ " filesystem_identity_scope = 'VOLUME-1', filesystem_identity_value = '42' WHERE catalog_file_id = ?",
				file);

		Assertions.assertThat(jdbcTemplate.queryForObject("SELECT sha256 FROM catalog_file WHERE id = ?", String.class,
				file)).isEqualTo("learned");
	}

	@Test
	void aFileCannotBeDeletedAroundThePurge() {
		long file = catalogued("/lib/a.jpg");

		Assertions.assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM catalog_file WHERE id = ?", file))
				.satisfies(refusal -> Assertions.assertThat(stateOf(refusal)).isEqualTo("NB010"));
	}

	/**
	 * A file with a history moves only through a door, not by a second
	 * placement.
	 */
	@Test
	void aFileWithAHistoryCannotBePlacedAgainByHand() {
		long file = catalogued("/lib/a.jpg");

		jdbcTemplate.execute("SELECT catalog_door_open()");
		jdbcTemplate.update("DELETE FROM catalog_file_location WHERE catalog_file_id = ?", file);
		jdbcTemplate.execute("SELECT catalog_door_close()");

		Assertions.assertThatThrownBy(() -> place(file, "/lib/b.jpg"))
				.satisfies(refusal -> Assertions.assertThat(stateOf(refusal)).isEqualTo("NB010"));
	}

	/**
	 * A file that reaches commit without the fact that catalogued it is refused.
	 * Asked for here instead of at commit, which is when it would otherwise run,
	 * because the test transaction never commits.
	 */
	@Test
	void aFileWithoutItsFirstFactIsRefusedWhenItsTransactionCloses() {
		long file = file("ACTIVE");

		place(file, "/lib/a.jpg");

		Assertions
				.assertThatThrownBy(() -> jdbcTemplate.execute("SET CONSTRAINTS tg_catalog_file_catalogued IMMEDIATE"))
				.satisfies(refusal -> Assertions.assertThat(stateOf(refusal)).isEqualTo("NB010"));
	}

	/** The same check passes for a file that was catalogued. */
	@Test
	void aCataloguedFilePassesTheCheckAtTheClose() {
		catalogued("/lib/a.jpg");

		jdbcTemplate.execute("SET CONSTRAINTS tg_catalog_file_catalogued IMMEDIATE");

		Assertions.assertThat(count("SELECT count(*) FROM catalog_event WHERE path_after = ?", "/lib/a.jpg"))
				.isEqualTo(1);
	}

	/**
	 * The property the design rests on: the projection is what the journal says.
	 * Several files are taken through every kind of fact, and folding their
	 * histories gives back, for each, the place, the lifecycle, the moment it last
	 * changed and the revision of its content that the rows hold.
	 */
	@Test
	void replayingTheJournalGivesBackTheProjection() {
		long moved = catalogued("/lib/moved.jpg");
		long lost = catalogued("/lib/lost.jpg");
		long quarantined = catalogued("/lib/quarantined.jpg");
		long restored = catalogued("/lib/restored.jpg");
		long edited = catalogued("/lib/edited.jpg");
		long relocated = catalogued("/lib/folder/relocated.jpg");

		locationDoor("move_catalog_file", moved, "/lib/moved.jpg", "/lib/2020/moved.jpg");
		locationDoor("rename_catalog_file", moved, "/lib/2020/moved.jpg", "/lib/2020/renamed.jpg");

		setDoor("mark_catalog_files_missing", lost, Instant.parse("2021-01-01T00:00:00Z"));

		locationDoor("quarantine_catalog_file", quarantined, "/lib/quarantined.jpg", "/q/quarantined.jpg");

		locationDoor("quarantine_catalog_file", restored, "/lib/restored.jpg", "/q/restored.jpg");
		locationDoor("restore_catalog_file", restored, "/q/restored.jpg", "/lib/back/restored.jpg");

		jdbcTemplate.queryForList("SELECT outcome FROM apply_content_change(?, 1, NULL, 'new-bytes', 9, now(),"
				+ " gen_random_uuid(), " + PROVENANCE + ")", edited, Timestamp.from(Instant.now()));

		jdbcTemplate.queryForObject("SELECT files_relocated FROM relocate_catalog_folder_contents(ARRAY[?]::bigint[],"
				+ " ARRAY[?]::uuid[], '/lib/folder', '/lib/elsewhere', 'POSIX', " + PROVENANCE + ")", Integer.class,
				relocated, UUID.randomUUID(), Timestamp.from(Instant.now()));

		List<Map<String, Object>> disagreements = jdbcTemplate.queryForList("""
				WITH facts AS (
				    SELECT e.* FROM catalog_event e WHERE e.catalog_file_id = ANY(?::bigint[])
				), place AS (
				    SELECT DISTINCT ON (catalog_file_id) catalog_file_id, path_after
				    FROM facts ORDER BY catalog_file_id, seq DESC
				), lifecycle AS (
				    SELECT DISTINCT ON (catalog_file_id) catalog_file_id,
				           catalog_event_lifecycle(event_type) AS status, occurred_at
				    FROM facts WHERE catalog_event_lifecycle(event_type) IS NOT NULL
				    ORDER BY catalog_file_id, seq DESC
				), content AS (
				    SELECT catalog_file_id, max(content_revision) AS revision FROM facts GROUP BY catalog_file_id
				)
				SELECT f.id
				FROM catalog_file f
				JOIN catalog_file_location l ON l.catalog_file_id = f.id
				JOIN place p ON p.catalog_file_id = f.id
				JOIN lifecycle s ON s.catalog_file_id = f.id
				JOIN content c ON c.catalog_file_id = f.id
				WHERE l.current_path IS DISTINCT FROM p.path_after
				   OR f.lifecycle_status IS DISTINCT FROM s.status
				   OR f.content_revision IS DISTINCT FROM c.revision
				   OR (s.status <> 'ACTIVE' AND f.lifecycle_changed_at IS DISTINCT FROM s.occurred_at)
				""", (Object) new Long[] { moved, lost, quarantined, restored, edited, relocated });

		Assertions.assertThat(disagreements).isEmpty();
		Assertions.assertThat(count("SELECT count(DISTINCT catalog_file_id) FROM catalog_event"
				+ " WHERE catalog_file_id = ANY(?::bigint[])",
				(Object) new Long[] { moved, lost, quarantined, restored, edited, relocated })).isEqualTo(6);
		Assertions.assertThat(lifecycleOf(edited)).isEqualTo("ACTIVE");
	}

	private long catalogued(String path) {
		long file = file("ACTIVE");

		place(file, path);

		setDoor("catalogue_catalog_files", file);

		return file;
	}

	private long file(String lifecycle) {
		return jdbcTemplate.queryForObject("""
				INSERT INTO catalog_file (catalog_file_public_id, extension, size_bytes, modified_at, file_type,
				                          lifecycle_status)
				VALUES (gen_random_uuid(), 'jpg', 1024, now(), 'PHOTO', ?)
				RETURNING id
				""", Long.class, lifecycle);
	}

	private void place(long file, String path) {
		jdbcTemplate.update("INSERT INTO catalog_file_location (catalog_file_id, current_path, path_flavor)"
				+ " VALUES (?, ?, 'POSIX')", file, path);
	}

	private int setDoor(String function, long file) {
		return setDoor(function, file, Instant.now());
	}

	/** One of the doors that take a set of files and one fact for each. */
	private int setDoor(String function, long file, Instant occurredAt) {
		return jdbcTemplate.queryForObject("SELECT " + function + "(ARRAY[?]::bigint[], ARRAY[?]::uuid[], "
				+ PROVENANCE + ")", Integer.class, file, UUID.randomUUID(), Timestamp.from(occurredAt));
	}

	/** One of the doors that move one file from where it is believed to be. */
	private void locationDoor(String function, long file, String from, String to) {
		jdbcTemplate.queryForList("SELECT replayed FROM " + function + "(?, ?, ?, ?, 'POSIX', " + PROVENANCE + ")",
				file, UUID.randomUUID(), from, to, Timestamp.from(Instant.now()));
	}

	/** The file's history, one readable line per fact. */
	private List<String> facts(long file) {
		return jdbcTemplate.queryForList("""
				SELECT seq || ':' || event_type || ':' || coalesce(path_before, 'null') || '->'
				       || coalesce(path_after, 'null')
				FROM catalog_event WHERE catalog_file_id = ? ORDER BY seq
				""", String.class, file);
	}

	private String lifecycleOf(long file) {
		return jdbcTemplate.queryForObject("SELECT lifecycle_status FROM catalog_file WHERE id = ?", String.class,
				file);
	}

	private long count(String sql, Object argument) {
		return jdbcTemplate.queryForObject(sql, Long.class, argument);
	}

	/** The SQLSTATE the database refused with, wherever the driver wrapped it. */
	private static String stateOf(Throwable refusal) {
		for (Throwable cause = refusal; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLException sql) {
				return sql.getSQLState();
			}
		}

		return null;
	}
}