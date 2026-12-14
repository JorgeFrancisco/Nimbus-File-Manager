package br.com.jorgemelo.nimbusfilemanager.shared.domain.repository;

import java.time.Instant;
import java.util.UUID;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.jorgemelo.nimbusfilemanager.shared.CatalogFiles;
import br.com.jorgemelo.nimbusfilemanager.shared.SharedPostgresIntegrationTest;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.FileType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.PathFlavor;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.CatalogFile;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.CatalogFileLocation;
import br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.persistence.CatalogLifecycleWriter;

/**
 * The question a screen asks about the ids it kept between visits: which of
 * them are still in the library. A file removed since and an id the catalog
 * never had both stay out of the answer.
 */
class CatalogFileActivePublicIdsIntegrationTest extends SharedPostgresIntegrationTest {

	@Autowired
	private CatalogFileRepository catalogFileRepository;

	@Autowired
	private CatalogFileLocationRepository catalogFileLocationRepository;

	@Autowired
	private CatalogLifecycleWriter catalogLifecycleWriter;

	@Test
	void answersOnlyTheFilesStillInTheLibrary() {
		CatalogFile active = catalogued("active");
		CatalogFile removed = catalogued("removed");

		CatalogFiles.removedSince(catalogLifecycleWriter, removed, Instant.now());

		UUID neverCatalogued = UUID.randomUUID();

		Assertions
				.assertThat(catalogFileRepository.findActivePublicIdsIn(new UUID[] { active.getCatalogFilePublicId(),
						removed.getCatalogFilePublicId(), neverCatalogued }))
				.containsExactly(active.getCatalogFilePublicId());
	}

	private CatalogFile catalogued(String name) {
		CatalogFile file = CatalogFile.builder().extension("jpg").sizeBytes(1_024L).modifiedAt(Instant.now())
				.fileType(FileType.PHOTO).build();

		file.setLocation(CatalogFileLocation.builder().catalogFile(file)
				.currentPath("D:\\Media\\" + name + "-" + System.nanoTime() + ".jpg").currentFolder("D:\\Media")
				.pathFlavor(PathFlavor.WINDOWS).build());

		return CatalogFiles.catalogued(catalogFileRepository, catalogFileLocationRepository, catalogLifecycleWriter,
				file);
	}
}