package br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.enums.FingerprintFailureReason;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.enums.FingerprintKind;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.model.FingerprintFailure;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.FingerprintFailureCount;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.FingerprintFailureDetail;

/**
 * Operational per-item failures. Only items that failed appear here; a
 * successful item has a {@code media_fingerprint} row and none here.
 */
public interface FingerprintFailureRepository extends JpaRepository<FingerprintFailure, Long> {

	Optional<FingerprintFailure> findByCatalogFileIdAndKindAndAlgorithm(Long catalogFileId, FingerprintKind kind,
			String algorithm);

	/**
	 * Exhausted failures of active photos, counted per reason: an error, a file
	 * left out of the comparison and one a retry can still change are told apart
	 * by what the reason means, not by the query.
	 */
	@Query("""
			SELECT new br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.FingerprintFailureCount(
				fe.reason, count(fe))
			FROM FingerprintFailure fe
			JOIN CatalogFile m ON m.id = fe.catalogFileId
			WHERE fe.kind = :kind AND fe.algorithm = :algorithm AND fe.attempts >= :attempts
			  AND m.fileType = br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.FileType.PHOTO
			  AND m.lifecycleStatus = br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.LifecycleStatus.ACTIVE
			GROUP BY fe.reason
			""")
	List<FingerprintFailureCount> countExhaustedByReason(@Param("kind") FingerprintKind kind,
			@Param("algorithm") String algorithm, @Param("attempts") int attempts);

	/**
	 * Exhausted failures with their current physical path for the UI details modal.
	 */
	@Transactional(readOnly = true)
	@Query("""
			SELECT new br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.FingerprintFailureDetail(
				l.currentPath, fe.reason, fe.lastError)
			FROM FingerprintFailure fe
			JOIN CatalogFile m ON m.id = fe.catalogFileId
			JOIN m.location l
			WHERE fe.kind = :kind AND fe.algorithm = :algorithm AND fe.attempts >= :attempts
			  AND m.fileType = br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.FileType.PHOTO
			  AND m.lifecycleStatus = br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.LifecycleStatus.ACTIVE
			ORDER BY l.currentPath ASC, fe.id ASC
			""")
	List<FingerprintFailureDetail> findExhaustedWithPath(@Param("kind") FingerprintKind kind,
			@Param("algorithm") String algorithm, @Param("attempts") int attempts);

	/** Video counterpart of {@link #countExhaustedByReason}, filtered to videos. */
	@Query("""
			SELECT new br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.FingerprintFailureCount(
				fe.reason, count(fe))
			FROM FingerprintFailure fe
			JOIN CatalogFile m ON m.id = fe.catalogFileId
			WHERE fe.kind = :kind AND fe.algorithm = :algorithm AND fe.attempts >= :attempts
			  AND m.fileType = br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.FileType.VIDEO
			  AND m.lifecycleStatus = br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.LifecycleStatus.ACTIVE
			GROUP BY fe.reason
			""")
	List<FingerprintFailureCount> countExhaustedVideoByReason(@Param("kind") FingerprintKind kind,
			@Param("algorithm") String algorithm, @Param("attempts") int attempts);

	/** Video counterpart of {@link #findExhaustedWithPath}, filtered to videos. */
	@Transactional(readOnly = true)
	@Query("""
			SELECT new br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.FingerprintFailureDetail(
				l.currentPath, fe.reason, fe.lastError)
			FROM FingerprintFailure fe
			JOIN CatalogFile m ON m.id = fe.catalogFileId
			JOIN m.location l
			WHERE fe.kind = :kind AND fe.algorithm = :algorithm AND fe.attempts >= :attempts
			  AND m.fileType = br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.FileType.VIDEO
			  AND m.lifecycleStatus = br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.LifecycleStatus.ACTIVE
			ORDER BY l.currentPath ASC, fe.id ASC
			""")
	List<FingerprintFailureDetail> findExhaustedVideoWithPath(@Param("kind") FingerprintKind kind,
			@Param("algorithm") String algorithm, @Param("attempts") int attempts);

	@Transactional
	void deleteByCatalogFileIdAndKindAndAlgorithm(Long catalogFileId, FingerprintKind kind, String algorithm);

	/**
	 * Gives every file of this target its attempts back, without forgetting why it
	 * failed.
	 *
	 * <p>
	 * Reset rather than deleted, because deleting these rows to make exhausted
	 * files pending again would take the diagnosis with them - the reason, the
	 * message the tool gave and when it was last tried are what the screen shows
	 * the user about a file it could not read. None of that stops being true
	 * because a recompute was asked for; the only thing that has to change is that
	 * the file may be attempted again. Zero is what a failure is born with, before
	 * its first attempt is counted.
	 *
	 * @return how many files got their budget back
	 */
	@Modifying
	@Query("""
			update FingerprintFailure fe
			   set fe.attempts = 0
			 where fe.kind = :kind and fe.algorithm = :algorithm and fe.attempts > 0
			""")
	int restoreAttemptBudget(@Param("kind") FingerprintKind kind, @Param("algorithm") String algorithm);

	/**
	 * Manual retry clears only what a retry can change. A terminal reason - blank
	 * bytes, a format the decoder never read - stays, so the button never promises
	 * to fix a file nothing can fix.
	 *
	 * <p>
	 * Takes every non-terminal reason rather than one, because the set grew: a
	 * failure recorded while ffmpeg could not be launched is not about the file
	 * either, and matching a single reason left those rows behind no matter which
	 * button was pressed.
	 */
	@Transactional
	@Modifying
	@Query("""
			DELETE FROM FingerprintFailure fe
			WHERE fe.kind = :kind AND fe.algorithm = :algorithm AND fe.reason IN :reasons
			""")
	long deleteRetryableByKindAndAlgorithm(@Param("kind") FingerprintKind kind, @Param("algorithm") String algorithm,
			@Param("reasons") Collection<FingerprintFailureReason> reasons);
}