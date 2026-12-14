package br.com.jorgemelo.nimbusfilemanager.execution.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import br.com.jorgemelo.nimbusfilemanager.quarantine.application.constants.QuarantineConstants;
import br.com.jorgemelo.nimbusfilemanager.shared.SharedPostgresIntegrationTest;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.ExecutionRepository;

/**
 * Clearing the history of one kind of execution leaves every other kind where
 * it was: the previews can go while the organizations they led to stay.
 */
class ExecutionRetentionTypeIntegrationTest extends SharedPostgresIntegrationTest {

	private static final Set<ExecutionType> PREVIEWS = EnumSet.of(ExecutionType.ORGANIZATION_PREVIEW);

	@Autowired
	private ExecutionRepository executionRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void clearingOldPreviewsKeepsTheOrganizationsOfTheSameAge() {
		long preview = finished(ExecutionType.ORGANIZATION_PREVIEW, 0);
		long organization = finished(ExecutionType.ORGANIZATION, 0);

		assertThat(executionRepository.deleteFinishedBefore(LocalDateTime.now().plusDays(1), PREVIEWS,
				QuarantineConstants.QUARANTINED_REASONS)).isEqualTo(1);

		assertThat(exists(preview)).isFalse();
		assertThat(exists(organization)).isTrue();
	}

	/** The cutoff still decides within the chosen type. */
	@Test
	void aPreviewNewerThanTheCutoffIsKept() {
		long recent = finished(ExecutionType.ORGANIZATION_PREVIEW, 1);
		long old = finished(ExecutionType.ORGANIZATION_PREVIEW, 10);

		executionRepository.deleteFinishedBefore(LocalDateTime.now().minusDays(5), PREVIEWS,
				QuarantineConstants.QUARANTINED_REASONS);

		assertThat(exists(recent)).isTrue();
		assertThat(exists(old)).isFalse();
	}

	/**
	 * The latest are counted among the previews only, so a newer organization
	 * does not take a preview's place among the ones kept.
	 */
	@Test
	void keepingTheLatestPreviewCountsOnlyPreviews() {
		long olderPreview = finished(ExecutionType.ORGANIZATION_PREVIEW, 3);
		long newerPreview = finished(ExecutionType.ORGANIZATION_PREVIEW, 2);
		long newestOrganization = finished(ExecutionType.ORGANIZATION, 1);

		List<Long> kept = executionRepository.findFinishedIdsByStartedAtDesc(PREVIEWS, PageRequest.of(0, 1));

		assertThat(kept).containsExactly(newerPreview);

		executionRepository.deleteFinishedNotIn(kept, PREVIEWS, QuarantineConstants.QUARANTINED_REASONS);

		assertThat(exists(olderPreview)).isFalse();
		assertThat(exists(newerPreview)).isTrue();
		assertThat(exists(newestOrganization)).isTrue();
	}

	@Test
	void clearingEveryPreviewKeepsTheOtherKinds() {
		long preview = finished(ExecutionType.ORGANIZATION_PREVIEW, 0);
		long inventory = finished(ExecutionType.INVENTORY, 0);

		executionRepository.deleteAllFinished(PREVIEWS, QuarantineConstants.QUARANTINED_REASONS);

		assertThat(exists(preview)).isFalse();
		assertThat(exists(inventory)).isTrue();
	}

	/** Still running, so out of reach of any cleanup whatever its type. */
	@Test
	void aPreviewStillRunningIsNeverCleared() {
		long running = jdbcTemplate.queryForObject("""
				INSERT INTO execution (execution_public_id, execution_type, status, created_at, available_at,
						started_at)
				VALUES (gen_random_uuid(), 'ORGANIZATION_PREVIEW', 'RUNNING', now(), now(), now())
				RETURNING id
				""", Long.class);

		executionRepository.deleteAllFinished(PREVIEWS, QuarantineConstants.QUARANTINED_REASONS);

		assertThat(exists(running)).isTrue();
	}

	private boolean exists(long execution) {
		return executionRepository.findById(execution).isPresent();
	}

	private long finished(ExecutionType type, int daysAgo) {
		return jdbcTemplate.queryForObject("""
				INSERT INTO execution (execution_public_id, execution_type, status, created_at, available_at,
						started_at, finished_at)
				VALUES (gen_random_uuid(), ?, 'FINISHED', now(), now(), now() - make_interval(days => ?),
						now() - make_interval(days => ?))
				RETURNING id
				""", Long.class, type.name(), daysAgo, daysAgo);
	}
}