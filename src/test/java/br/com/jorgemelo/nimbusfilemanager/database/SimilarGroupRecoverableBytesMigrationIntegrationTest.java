package br.com.jorgemelo.nimbusfilemanager.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import br.com.jorgemelo.nimbusfilemanager.shared.TestPostgres;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * V64 recomputes the recoverable bytes of the groups an installation already
 * published, which counted only the files marked for deletion and so showed
 * nothing for a similar group, whose members are all left for review. Proven on
 * a database left as V63 left it, with a group as a similarity run writes one.
 */
@Testcontainers
class SimilarGroupRecoverableBytesMigrationIntegrationTest {

	@Container
	private static final PostgreSQLContainer<?> POSTGRES = TestPostgres.container();

	@Test
	void everyMemberButTheKeptOneCountsAndAMissingFileAddsNothing() throws SQLException {
		flyway("63").clean();
		flyway("63").migrate();

		long group;

		try (Connection connection = connection()) {
			group = group(connection);

			member(connection, group, file(connection, 4_000), "KEEP", 0);
			member(connection, group, file(connection, 1_500), "REVIEW", 1);
			member(connection, group, file(connection, 700), "DELETE_CANDIDATE", 2);
			member(connection, group, UUID.randomUUID(), "REVIEW", 3);
		}

		flyway("64").migrate();

		try (Connection connection = connection()) {
			assertThat(wastedBytes(connection, group)).isEqualTo(2_200L);
		}
	}

	private static Flyway flyway(String target) {
		return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
				.locations("classpath:db/migration").target(target).cleanDisabled(false).load();
	}

	private static Connection connection() throws SQLException {
		return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
	}

	/** A published photo grouping holding one group, with nothing recoverable. */
	private static long group(Connection connection) throws SQLException {
		long grouping;

		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO similarity_grouping (similarity_grouping_public_id, media_type, algorithm_id,
						grouping_version, parameters_digest, composition_digest, eligible_count, analyzed_count,
						candidate_limit, selection_policy, status, computed_at, published_at)
				VALUES (?, 'PHOTO', 'FFMPEG_LANCZOS_PHASH_256_V2', 1, 'p', 'c', 4, 4, 0,
						'OLDEST_ELIGIBLE_ID_FIRST', 'ACTIVE', now(), now())
				RETURNING id
				""")) {
			statement.setObject(1, UUID.randomUUID());
			grouping = single(statement);
		}

		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO similarity_group (grouping_id, similarity_percent, file_count, wasted_bytes, position)
				VALUES (?, 95, 4, 0, 0)
				RETURNING id
				""")) {
			statement.setLong(1, grouping);

			return single(statement);
		}
	}

	/**
	 * A file as the catalogue pass leaves one - the row, its place and the fact
	 * that catalogued it, accepted only together in one transaction.
	 */
	private static UUID file(Connection connection, long bytes) throws SQLException {
		UUID publicId = UUID.randomUUID();
		long file;

		connection.setAutoCommit(false);

		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO catalog_file (catalog_file_public_id, extension, size_bytes, modified_at, file_type,
						lifecycle_status)
				VALUES (?, 'jpg', ?, now(), 'PHOTO', 'ACTIVE')
				RETURNING id
				""")) {
			statement.setObject(1, publicId);
			statement.setLong(2, bytes);
			file = single(statement);
		}

		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO catalog_file_location (catalog_file_id, current_path, path_flavor) VALUES (?, ?, 'POSIX')
				""")) {
			statement.setLong(1, file);
			statement.setString(2, "/library/" + publicId + ".jpg");
			statement.executeUpdate();
		}

		try (PreparedStatement statement = connection.prepareStatement("SELECT catalogue_catalog_files("
				+ "ARRAY[?]::bigint[], ARRAY[gen_random_uuid()],"
				+ " ROW(now(), 'TEST', 'NIMBUS_OPERATION', NULL, NULL, NULL)::catalog_fact_provenance)")) {
			statement.setLong(1, file);
			statement.execute();
		}

		connection.commit();
		connection.setAutoCommit(true);

		return publicId;
	}

	private static void member(Connection connection, long group, UUID file, String verdict, int position)
			throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO similarity_group_member (group_id, catalog_file_public_id, verdict, position)
				VALUES (?, ?, ?, ?)
				""")) {
			statement.setLong(1, group);
			statement.setObject(2, file);
			statement.setString(3, verdict);
			statement.setInt(4, position);
			statement.executeUpdate();
		}
	}

	private static long wastedBytes(Connection connection, long group) throws SQLException {
		try (PreparedStatement statement = connection
				.prepareStatement("SELECT wasted_bytes FROM similarity_group WHERE id = ?")) {
			statement.setLong(1, group);

			return single(statement);
		}
	}

	private static long single(PreparedStatement statement) throws SQLException {
		try (ResultSet rows = statement.executeQuery()) {
			rows.next();

			return rows.getLong(1);
		}
	}
}