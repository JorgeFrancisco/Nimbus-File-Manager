package br.com.jorgemelo.nimbusfilemanager.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.testcontainers.containers.PostgreSQLContainer;

import br.com.jorgemelo.nimbusfilemanager.shared.TestPostgres;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * V62 and V63 forget the videos refused for a short sampling, so the next pass
 * tries them again - V62 because sampling learned to plan over the picture, V63
 * because a video too short to compare got a reason of its own. Each is proven
 * on a database left as the migration before it left it, with the failures an
 * installation already holds, because that is the only database it ever meets.
 */
@Testcontainers
class ShortSamplingRetryMigrationIntegrationTest {

	private static final String SHORT_SAMPLING = "Sampling produced 4 of the 5 frames planned for video: D:\\clip.mp4";

	@Container
	private static final PostgreSQLContainer<?> POSTGRES = TestPostgres.container();

	@ParameterizedTest
	@CsvSource({ "61, 62", "62, 63" })
	void onlyTheVideosRefusedForAShortSamplingAreForgotten(String before, String migration) throws SQLException {
		// Each case starts from an empty schema: the container is shared, and the
		// rows the other case left would be counted as this one's.
		flyway(before).clean();
		flyway(before).migrate();

		try (Connection connection = connection()) {
			// One transaction, as the catalogue pass writes: a file and the fact that
			// catalogued it are only accepted together.
			connection.setAutoCommit(false);

			failure(connection, "VIDEO_PHASH", SHORT_SAMPLING, "short-video");
			failure(connection, "VIDEO_PHASH", "Video holds a single frame that could not be decoded: x",
					"other-video");
			failure(connection, "PHOTO_PHASH", "ffmpeg failed for photo: y", "photo");

			connection.commit();
		}

		flyway(migration).migrate();

		try (Connection connection = connection()) {
			assertThat(remaining(connection)).containsExactlyInAnyOrder("other-video", "photo");
		}
	}

	private static Flyway flyway(String target) {
		return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
				.locations("classpath:db/migration").target(target).cleanDisabled(false).load();
	}

	private static Connection connection() throws SQLException {
		return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
	}

	/**
	 * A file as the catalogue pass leaves one - the row, its place and the fact
	 * that catalogued it - named by its extension, and the failure it carries.
	 */
	private static void failure(Connection connection, String kind, String error, String name) throws SQLException {
		long file;

		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO catalog_file (catalog_file_public_id, extension, size_bytes, modified_at, file_type,
						lifecycle_status)
				VALUES (?, ?, 1024, now(), 'VIDEO', 'ACTIVE')
				RETURNING id
				""")) {
			statement.setObject(1, UUID.randomUUID());
			statement.setString(2, name);

			try (ResultSet rows = statement.executeQuery()) {
				rows.next();

				file = rows.getLong(1);
			}
		}

		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO catalog_file_location (catalog_file_id, current_path, path_flavor) VALUES (?, ?, 'POSIX')
				""")) {
			statement.setLong(1, file);
			statement.setString(2, "/library/" + name + ".mp4");
			statement.executeUpdate();
		}

		try (PreparedStatement statement = connection.prepareStatement("SELECT catalogue_catalog_files("
				+ "ARRAY[?]::bigint[], ARRAY[gen_random_uuid()],"
				+ " ROW(now(), 'TEST', 'NIMBUS_OPERATION', NULL, NULL, NULL)::catalog_fact_provenance)")) {
			statement.setLong(1, file);
			statement.execute();
		}

		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO fingerprint_failure (catalog_file_id, kind, algorithm, attempts, last_error, reason)
				VALUES (?, ?, 'FFMPEG_LANCZOS_PHASH_256_FRAMES_V2', 1, ?, 'UNSUPPORTED_FORMAT')
				""")) {
			statement.setLong(1, file);
			statement.setString(2, kind);
			statement.setString(3, error);
			statement.executeUpdate();
		}
	}

	private static List<String> remaining(Connection connection) throws SQLException {
		List<String> names = new ArrayList<>();

		try (PreparedStatement statement = connection.prepareStatement("""
				SELECT f.extension FROM fingerprint_failure ff JOIN catalog_file f ON f.id = ff.catalog_file_id
				""");
				ResultSet rows = statement.executeQuery()) {
			while (rows.next()) {
				names.add(rows.getString(1));
			}
		}

		return names;
	}
}