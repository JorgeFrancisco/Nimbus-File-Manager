package br.com.jorgemelo.nimbusfilemanager.geolocation.infrastructure.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.ui.ExtendedModelMap;

import br.com.jorgemelo.nimbusfilemanager.execution.application.EtaLabels;
import br.com.jorgemelo.nimbusfilemanager.execution.application.InventoryRunningState;
import br.com.jorgemelo.nimbusfilemanager.geolocation.application.GeoRunReader;
import br.com.jorgemelo.nimbusfilemanager.geolocation.application.MediaLocationService;
import br.com.jorgemelo.nimbusfilemanager.geolocation.application.OfflineGeoDataset;
import br.com.jorgemelo.nimbusfilemanager.geolocation.application.ReverseGeocodingStrategyRegistry;
import br.com.jorgemelo.nimbusfilemanager.geolocation.application.constants.GeolocationConstants;
import br.com.jorgemelo.nimbusfilemanager.geolocation.application.dto.OfflineGeoDatasetStatus;
import br.com.jorgemelo.nimbusfilemanager.preferences.application.UserPagePreferenceService;
import br.com.jorgemelo.nimbusfilemanager.shared.application.dto.ChoiceOption;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.ExecutionRepository;

class GeoDatasetSettingsModelTest {

	private final OfflineGeoDataset offlineGeoDataset = mock(OfflineGeoDataset.class);
	private final MediaLocationService mediaLocationService = mock(MediaLocationService.class);
	private final GeoRunReader geoRunReader = mock(GeoRunReader.class);
	private final UserPagePreferenceService preferences = mock(UserPagePreferenceService.class);
	private final ExecutionRepository executionRepository = mock(ExecutionRepository.class);
	private final InventoryRunningState inventoryRunningState = new InventoryRunningState(executionRepository);
	private final ReverseGeocodingStrategyRegistry reverseGeocodingStrategyRegistry = mock(
			ReverseGeocodingStrategyRegistry.class);
	private final GeoDatasetSettingsModel model = new GeoDatasetSettingsModel(mock(EtaLabels.class), offlineGeoDataset,
			mediaLocationService,
			geoRunReader, preferences, inventoryRunningState,
			reverseGeocodingStrategyRegistry);
	private final TestingAuthenticationToken authentication = new TestingAuthenticationToken("Admin@Example.com", "pw");

	@BeforeEach
	void noDatasetYet() {
		when(offlineGeoDataset.status()).thenReturn(OfflineGeoDatasetStatus.unavailable("C:/geo"));
	}

	@Test
	void shouldPreselectTheSavedLocationRebuildScope() {
		when(preferences.find("Admin@Example.com", GeolocationConstants.GEO_PAGE_KEY))
				.thenReturn(Map.of(GeolocationConstants.GEO_REBUILD_SCOPE_KEY, "ALL"));

		ExtendedModelMap view = new ExtendedModelMap();

		model.addTo(view, authentication);

		Assertions.assertThat(view).containsEntry("geoRebuildScope", "ALL");
	}

	/**
	 * Every action on the dataset waits for the import, the rebuild and the
	 * inventory; the ones that read it also need it to be there.
	 */
	@Test
	void holdsTheDatasetActionsWhileAnythingUsesItAndOffersTheScopesInWords() {
		ExtendedModelMap idle = new ExtendedModelMap();
		ExtendedModelMap busy = new ExtendedModelMap();

		model.addTo(idle, authentication);

		when(geoRunReader.rebuildRunning()).thenReturn(true);

		model.addTo(busy, authentication);

		Assertions.assertThat(idle).containsEntry("geoCanChange", true)
				.as("no dataset to rebuild from or remove").containsEntry("geoCanUseDataset", false);
		Assertions.assertThat(busy).containsEntry("geoCanChange", false).containsEntry("geoCanUseDataset", false);
		Assertions.assertThat(idle.get("geoRebuildScopes")).isEqualTo(List.of(
				new ChoiceOption("PENDING", "Apenas pendentes"), new ChoiceOption("LOW_CONFIDENCE", "Baixa confiança"),
				new ChoiceOption("ALL", "Todas")));
	}

	/**
	 * An installed dataset can be used once nothing else holds it - and an import
	 * or an inventory holds it as much as a rebuild does.
	 */
	@Test
	void offersAnInstalledDatasetOnlyWhileNoImportOrInventoryRuns() {
		when(offlineGeoDataset.status()).thenReturn(
				new OfflineGeoDatasetStatus(true, "2026-08-16", 10, 100, null, "C:/geo", "geoBoundaries", "CC BY"));

		ExtendedModelMap idle = new ExtendedModelMap();
		ExtendedModelMap importing = new ExtendedModelMap();
		ExtendedModelMap inventory = new ExtendedModelMap();

		model.addTo(idle, authentication);

		when(geoRunReader.importRunning()).thenReturn(true);

		model.addTo(importing, authentication);

		when(geoRunReader.importRunning()).thenReturn(false);
		when(executionRepository.existsByExecutionTypeAndStatusIn(any(), any())).thenReturn(true);

		model.addTo(inventory, authentication);

		Assertions.assertThat(idle).containsEntry("geoCanChange", true).containsEntry("geoCanUseDataset", true);
		Assertions.assertThat(importing).containsEntry("geoCanChange", false).containsEntry("geoCanUseDataset", false);
		Assertions.assertThat(inventory).containsEntry("geoCanChange", false)
				.containsEntry("geoCanUseDataset", false);
	}

	@Test
	void shouldFallBackToPendingWhenSavedRebuildScopeIsCorrupted() {
		when(preferences.find("Admin@Example.com", GeolocationConstants.GEO_PAGE_KEY))
				.thenReturn(Map.of(GeolocationConstants.GEO_REBUILD_SCOPE_KEY, "NOT_A_REAL_SCOPE"));

		ExtendedModelMap view = new ExtendedModelMap();

		model.addTo(view, authentication);

		Assertions.assertThat(view).containsEntry("geoRebuildScope", "PENDING");
	}
}