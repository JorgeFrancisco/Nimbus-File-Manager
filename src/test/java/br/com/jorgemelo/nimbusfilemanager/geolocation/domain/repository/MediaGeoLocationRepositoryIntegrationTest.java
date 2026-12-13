package br.com.jorgemelo.nimbusfilemanager.geolocation.domain.repository;

import java.time.Instant;
import java.util.List;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.jorgemelo.nimbusfilemanager.geolocation.domain.repository.projection.MediaCoordinatesProjection;
import br.com.jorgemelo.nimbusfilemanager.shared.CatalogFiles;
import br.com.jorgemelo.nimbusfilemanager.shared.SharedPostgresIntegrationTest;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.FileCategory;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.FileType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.MediaSubcategory;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.PathFlavor;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.CatalogFile;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.CatalogFileLocation;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.MediaMetadata;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.CatalogFileLocationRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.CatalogFileRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.persistence.CatalogLifecycleWriter;

/**
 * The coordinates a location rebuild reads, against the real PostgreSQL.
 */
class MediaGeoLocationRepositoryIntegrationTest extends SharedPostgresIntegrationTest {

	@Autowired
	private CatalogFileRepository catalogFileRepository;

	@Autowired
	private CatalogFileLocationRepository catalogFileLocationRepository;

	@Autowired
	private CatalogLifecycleWriter catalogLifecycleWriter;

	@Autowired
	private MediaGeoLocationRepository mediaGeoLocationRepository;

	/**
	 * Each medium comes with the file it belongs to, so a rebuild that fails on
	 * one can name it in the run's error list - and only the media asked for come
	 * back.
	 */
	@Test
	void theCoordinatesOfEachMediumComeWithTheFileTheyBelongTo() {
		CatalogFile asked = persist(-23.55051, -46.63334);

		// A medium nobody asked for, which must not come back.
		persist(10.0, 20.0);

		List<MediaCoordinatesProjection> coordinates = mediaGeoLocationRepository
				.findCoordinatesByIds(List.of(asked.getId()));

		Assertions.assertThat(coordinates).singleElement().satisfies(media -> {
			Assertions.assertThat(media.getId()).isEqualTo(asked.getId());
			Assertions.assertThat(media.getLatitude()).isEqualTo(-23.55051);
			Assertions.assertThat(media.getLongitude()).isEqualTo(-46.63334);
			Assertions.assertThat(media.getPath()).isEqualTo(asked.getLocation().getCurrentPath());
		});
	}

	private CatalogFile persist(double latitude, double longitude) {
		String path = "C:/Media/geo-it-" + System.nanoTime() + ".jpg";

		CatalogFile file = CatalogFile.builder().extension("jpg").sizeBytes(1024L).modifiedAt(Instant.now())
				.fileType(FileType.PHOTO).build();

		file.setLocation(CatalogFileLocation.builder().catalogFile(file).currentPath(path).currentFolder("C:/Media")
				.pathFlavor(PathFlavor.WINDOWS).build());

		file.setMetadata(MediaMetadata.builder().catalogFile(file).category(FileCategory.MEDIA)
				.subcategory(MediaSubcategory.CAMERA).latitude(latitude).longitude(longitude).build());

		return CatalogFiles.catalogued(catalogFileRepository, catalogFileLocationRepository, catalogLifecycleWriter,
				file);
	}
}