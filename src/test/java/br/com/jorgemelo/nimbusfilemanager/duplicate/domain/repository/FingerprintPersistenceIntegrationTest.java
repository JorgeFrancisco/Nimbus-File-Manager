package br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository;

import java.time.Instant;
import java.time.LocalDateTime;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.constants.FingerprintAlgorithm;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.enums.FingerprintFailureReason;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.enums.FingerprintKind;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.model.FingerprintFailure;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.model.MediaFingerprint;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.FingerprintFailureCount;
import br.com.jorgemelo.nimbusfilemanager.shared.CatalogFiles;
import br.com.jorgemelo.nimbusfilemanager.shared.SharedPostgresIntegrationTest;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.FileType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.PathFlavor;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.CatalogFile;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.CatalogFileLocation;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.CatalogFileLocationRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.CatalogFileRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.persistence.CatalogLifecycleWriter;

/**
 * Persistence of the fingerprint/failure tables, which are linked to
 * {@code catalog_file} by a loose id rather than a managed JPA relationship:
 * deleting the file must cascade them away through the FK
 * {@code ON DELETE CASCADE}, and the exhausted-failure lookup must expose the
 * file's current path and last error.
 */
class FingerprintPersistenceIntegrationTest extends SharedPostgresIntegrationTest {

	private static final String ALGORITHM = FingerprintAlgorithm.FFMPEG_LANCZOS_PHASH_256_V2;

	@Autowired
	private CatalogFileRepository catalogFileRepository;

	@Autowired
	private CatalogFileLocationRepository catalogFileLocationRepository;

	@Autowired
	private CatalogLifecycleWriter catalogLifecycleWriter;

	@Autowired
	private MediaFingerprintRepository mediaFingerprintRepository;

	@Autowired
	private FingerprintFailureRepository fingerprintFailureRepository;

	@Test
	void deletingCatalogFileCascadesToFingerprintsAndFailures() {
		Long id = persistCatalogFile("cascade").getId();

		mediaFingerprintRepository.saveAndFlush(MediaFingerprint.builder().catalogFileId(id)
				.kind(FingerprintKind.PHOTO_PHASH).algorithm(ALGORITHM).sampleIndex(0).hashBytes(new byte[32])
				.sampleBytes(new byte[1024]).computedAt(LocalDateTime.now()).build());
		fingerprintFailureRepository.saveAndFlush(FingerprintFailure.builder().catalogFileId(id)
				.kind(FingerprintKind.PHOTO_PHASH).algorithm(ALGORITHM).attempts(1).build());

		Assertions.assertThat(mediaFingerprintRepository.existsByCatalogFileIdAndKindAndAlgorithmAndSampleIndex(id,
				FingerprintKind.PHOTO_PHASH, ALGORITHM, 0)).isTrue();
		Assertions.assertThat(fingerprintFailureRepository.findByCatalogFileIdAndKindAndAlgorithm(id,
				FingerprintKind.PHOTO_PHASH, ALGORITHM)).isPresent();

		CatalogFiles.purged(catalogFileRepository, catalogLifecycleWriter, id);
		catalogFileRepository.flush();

		Assertions.assertThat(mediaFingerprintRepository.existsByCatalogFileIdAndKindAndAlgorithmAndSampleIndex(id,
				FingerprintKind.PHOTO_PHASH, ALGORITHM, 0)).as("fingerprint cascaded away").isFalse();
		Assertions.assertThat(fingerprintFailureRepository.findByCatalogFileIdAndKindAndAlgorithm(id,
				FingerprintKind.PHOTO_PHASH, ALGORITHM)).as("failure cascaded away").isEmpty();
	}

	/**
	 * The current photo algorithm is held to the payload every pHash row has: a
	 * hash short of 256 bits would compare as a hash and answer distances that
	 * mean nothing.
	 */
	@Test
	void aPhotoFingerprintWithAShortHashIsRefused() {
		Long id = persistCatalogFile("short").getId();

		MediaFingerprint shortHash = MediaFingerprint.builder().catalogFileId(id).kind(FingerprintKind.PHOTO_PHASH)
				.algorithm(ALGORITHM).sampleIndex(0).hashBytes(new byte[31]).sampleBytes(new byte[1024])
				.computedAt(LocalDateTime.now()).build();

		Assertions.assertThatThrownBy(() -> mediaFingerprintRepository.saveAndFlush(shortHash))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("ck_media_fingerprint_phash_payload");
	}

	@Test
	void exhaustedFingerprintFailuresExposeCurrentPathAndError() {
		CatalogFile file = persistCatalogFile("failure-details");

		fingerprintFailureRepository.saveAndFlush(FingerprintFailure.builder().catalogFileId(file.getId())
				.kind(FingerprintKind.PHOTO_PHASH).algorithm(ALGORITHM).attempts(3)
				.reason(FingerprintFailureReason.DECODER_REFUSED).lastError("decode failed").build());

		Assertions
				.assertThat(
						fingerprintFailureRepository.findExhaustedWithPath(FingerprintKind.PHOTO_PHASH, ALGORITHM, 3))
				.anySatisfy(failure -> {
					Assertions.assertThat(failure.path()).isEqualTo(file.getLocation().getCurrentPath());
					Assertions.assertThat(failure.error()).isEqualTo("decode failed");
				});
	}

	/**
	 * The panel's counts, per reason: only exhausted failures of active files of
	 * the medium asked for. A failure still below its attempt budget is pending, a
	 * removed file is not the library's, and a video never counts on the photo
	 * tab nor the other way round.
	 */
	@Test
	void exhaustedFailuresAreCountedPerReasonForActiveFilesOfTheMedium() {
		String algorithm = "count-" + System.nanoTime();

		failure(persistCatalogFile("refused-a"), algorithm, 3, FingerprintFailureReason.DECODER_REFUSED);
		failure(persistCatalogFile("refused-b"), algorithm, 3, FingerprintFailureReason.DECODER_REFUSED);
		failure(persistCatalogFile("unknown"), algorithm, 3, FingerprintFailureReason.UNKNOWN);
		failure(persistCatalogFile("still-pending"), algorithm, 2, FingerprintFailureReason.UNKNOWN);

		CatalogFile removed = persistCatalogFile("removed");

		failure(removed, algorithm, 3, FingerprintFailureReason.UNKNOWN);
		CatalogFiles.removedSince(catalogLifecycleWriter, removed, Instant.now());

		failure(persistCatalogFile("short", FileType.VIDEO), algorithm, 3,
				FingerprintFailureReason.TOO_SHORT_TO_COMPARE);

		Assertions
				.assertThat(fingerprintFailureRepository.countExhaustedByReason(FingerprintKind.PHOTO_PHASH,
						algorithm, 3))
				.containsExactlyInAnyOrder(new FingerprintFailureCount(FingerprintFailureReason.DECODER_REFUSED, 2),
						new FingerprintFailureCount(FingerprintFailureReason.UNKNOWN, 1));
		Assertions
				.assertThat(fingerprintFailureRepository.countExhaustedVideoByReason(FingerprintKind.PHOTO_PHASH,
						algorithm, 3))
				.containsExactly(new FingerprintFailureCount(FingerprintFailureReason.TOO_SHORT_TO_COMPARE, 1));
	}

	private void failure(CatalogFile file, String algorithm, int attempts, FingerprintFailureReason reason) {
		fingerprintFailureRepository.saveAndFlush(FingerprintFailure.builder().catalogFileId(file.getId())
				.kind(FingerprintKind.PHOTO_PHASH).algorithm(algorithm).attempts(attempts).reason(reason)
				.lastError("failed").build());
	}

	private CatalogFile persistCatalogFile(String key) {
		return persistCatalogFile(key, FileType.PHOTO);
	}

	private CatalogFile persistCatalogFile(String key, FileType type) {
		String path = "C:/test/" + key + "-" + System.nanoTime() + ".jpg";

		CatalogFile file = CatalogFile.builder()
				.extension("jpg").sizeBytes(1L).modifiedAt(Instant.now())
				.fileType(type).build();
		file.setLocation(CatalogFileLocation.builder().catalogFile(file).currentPath(path).currentFolder("C:/test")
				.pathFlavor(PathFlavor.WINDOWS).build());

		return CatalogFiles.catalogued(catalogFileRepository, catalogFileLocationRepository, catalogLifecycleWriter,
				file);
	}
}