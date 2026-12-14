package br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository;

import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.DuplicateExclusionService;
import br.com.jorgemelo.nimbusfilemanager.shared.CatalogFiles;
import br.com.jorgemelo.nimbusfilemanager.shared.SharedPostgresIntegrationTest;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.FileType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.LifecycleStatus;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.CatalogFile;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.CatalogFileLocationRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.CatalogFileRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.persistence.CatalogLifecycleWriter;

/**
 * Which kept ids are still in an exact duplicate group. The case that matters
 * is the copy left behind when its twins went to quarantine: it is in the
 * library, but no longer a duplicate, and a selection that kept counting it
 * would send the last copy away.
 */
class DuplicateExactGroupMembersIntegrationTest extends SharedPostgresIntegrationTest {

	@Autowired
	private DuplicateRepository duplicateRepository;

	@Autowired
	private DuplicateExclusionService duplicateExclusionService;

	@Autowired
	private CatalogFileRepository catalogFileRepository;

	@Autowired
	private CatalogFileLocationRepository catalogFileLocationRepository;

	@Autowired
	private CatalogLifecycleWriter catalogLifecycleWriter;

	@Test
	void answersOnlyTheFilesThatStillHaveAnEligibleTwin(@TempDir Path library) {
		String pairSha = sha();
		String survivorSha = sha();
		String excludedSha = sha();

		CatalogFile pairFirst = catalogued(library, "pair-1", pairSha);
		CatalogFile pairSecond = catalogued(library, "pair-2", pairSha);
		CatalogFile survivor = catalogued(library, "survivor", survivorSha);
		CatalogFile removed = catalogued(library, "removed", survivorSha);
		CatalogFile kept = catalogued(library, "kept", excludedSha);
		CatalogFile hidden = catalogued(library, "hidden", excludedSha);

		CatalogFiles.removedSince(catalogLifecycleWriter, removed, Instant.now());
		duplicateExclusionService.excludeFile(hidden.getCatalogFilePublicId());

		UUID[] asked = { pairFirst.getCatalogFilePublicId(), pairSecond.getCatalogFilePublicId(),
				survivor.getCatalogFilePublicId(), removed.getCatalogFilePublicId(), kept.getCatalogFilePublicId(),
				hidden.getCatalogFilePublicId(), UUID.randomUUID() };

		Assertions.assertThat(duplicateRepository.findExactGroupMemberPublicIdsIn(asked))
				.containsExactlyInAnyOrder(pairFirst.getCatalogFilePublicId(), pairSecond.getCatalogFilePublicId());
	}

	private CatalogFile catalogued(Path library, String name, String sha) {
		CatalogFile file = CatalogFile.builder().catalogFilePublicId(UUID.randomUUID()).extension("jpg")
				.sizeBytes(1_024L).fileType(FileType.PHOTO).lifecycleStatus(LifecycleStatus.ACTIVE).sha256(sha)
				.modifiedAt(Instant.EPOCH).importedAt(Instant.EPOCH).build();

		return CatalogFiles.catalogued(catalogFileRepository, catalogFileLocationRepository, catalogLifecycleWriter,
				CatalogFiles.located(file, library.resolve(name + ".jpg")));
	}

	private static String sha() {
		return UUID.randomUUID().toString().replace("-", "").repeat(2);
	}
}