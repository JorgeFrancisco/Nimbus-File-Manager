package br.com.jorgemelo.nimbusfilemanager.media.application;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.jorgemelo.nimbusfilemanager.media.application.dto.ByteRange;
import br.com.jorgemelo.nimbusfilemanager.media.application.dto.MediaDetails;
import br.com.jorgemelo.nimbusfilemanager.media.infrastructure.persistence.MediaContentRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.DateSource;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.FileType;

/**
 * Covers the location label localization the service applies on top of the raw
 * confidence and provider codes the repository returns. Without a Spring
 * context the base pt-BR bundle resolves the labels.
 */
class MediaContentServiceTest {

	private final MediaContentRepository repository = mock(MediaContentRepository.class);

	private final MediaContentService service = new MediaContentService(repository);

	private final UUID id = UUID.fromString("01890000-0000-7000-8000-000000000009");

	/**
	 * No usable Range header means "send the whole thing" - the lightbox and a
	 * plain download both land here, and neither is a partial response.
	 */
	@Test
	void parseRangeShouldServeTheWholeFileWhenThereIsNoUsableRangeHeader() {
		Assertions.assertThat(service.parseRange(null, 1000)).isEqualTo(new ByteRange(0, 999, false));
		Assertions.assertThat(service.parseRange("items=0-10", 1000)).isEqualTo(new ByteRange(0, 999, false));
		Assertions.assertThat(service.parseRange("bytes=0-10,20-30", 1000)).isEqualTo(new ByteRange(0, 999, false));
	}

	@Test
	void parseRangeShouldReadAClosedRangeAndClampItToTheFile() {
		Assertions.assertThat(service.parseRange("bytes=100-199", 1000)).isEqualTo(new ByteRange(100, 199, true));
		Assertions.assertThat(service.parseRange("bytes=900-5000", 1000)).isEqualTo(new ByteRange(900, 999, true));
	}

	/**
	 * An open-ended range is what a video player sends to start streaming: it asks
	 * from an offset to whatever the end happens to be.
	 */
	@Test
	void parseRangeShouldTreatAnOpenEndedRangeAsRunningToTheLastByte() {
		Assertions.assertThat(service.parseRange("bytes=500-", 1000)).isEqualTo(new ByteRange(500, 999, true));
	}

	/**
	 * A malformed or unsatisfiable range comes straight from a client header, so it
	 * has to be rejected as a bad request rather than escape as a server error.
	 */
	@Test
	void parseRangeShouldRejectAnUnsatisfiableOrUnparseableRange() {
		Assertions.assertThatThrownBy(() -> service.parseRange("bytes=1000-1200", 1000))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Invalid media byte range");
		Assertions.assertThatThrownBy(() -> service.parseRange("bytes=300-100", 1000))
				.isInstanceOf(IllegalArgumentException.class);
		Assertions.assertThatThrownBy(() -> service.parseRange("bytes=-50", 1000))
				.isInstanceOf(IllegalArgumentException.class);
		Assertions.assertThatThrownBy(() -> service.parseRange("bytes=abc-def", 1000))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void safeNameShouldStripQuotesAndLineBreaksThatWouldSplitTheHeader() {
		Assertions.assertThat(service.safeName("my \"photo\"\r\nX-Injected: 1.jpg"))
				.isEqualTo("my photoX-Injected: 1.jpg");
	}

	@Test
	void findDetailsResolvesLocationLabelsFromRawCodesKeepingTheLevelCode() {
		MediaDetails raw = details("VERY_HIGH", "ADMIN_BOUNDARIES");

		when(repository.findDetails(id)).thenReturn(Optional.of(raw));

		MediaDetails resolved = service.findDetails(id).orElseThrow();

		Assertions.assertThat(resolved.locationConfidence()).isEqualTo("Muito alta");
		Assertions.assertThat(resolved.locationConfidenceLevel()).isEqualTo("VERY_HIGH");
		Assertions.assertThat(resolved.locationSource()).isEqualTo("Limites administrativos");
	}

	@Test
	void findDetailsLeavesLocationLabelsNullWhenCodesAreBlank() {
		MediaDetails raw = details(null, "  ");

		when(repository.findDetails(id)).thenReturn(Optional.of(raw));

		MediaDetails resolved = service.findDetails(id).orElseThrow();

		Assertions.assertThat(resolved.locationConfidence()).isNull();
		Assertions.assertThat(resolved.locationSource()).isNull();
	}

	@Test
	void findDetailsEchoesUnknownCodesUnchanged() {
		MediaDetails raw = details("NOT_A_CONFIDENCE", "NOT_A_PROVIDER");

		when(repository.findDetails(id)).thenReturn(Optional.of(raw));

		MediaDetails resolved = service.findDetails(id).orElseThrow();

		Assertions.assertThat(resolved.locationConfidence()).isEqualTo("NOT_A_CONFIDENCE");
		Assertions.assertThat(resolved.locationSource()).isEqualTo("NOT_A_PROVIDER");
	}

	@Test
	void findDetailsResolvesTypeAndDateSourceLabelsFromTheRawEnums() {
		MediaDetails raw = new MediaDetails(id, "f.mp4", FileType.VIDEO, null, DateSource.EXIF, null, null, null, null,
				null, null, null, null, null, null, null, null, null, null, null, null, null, null);

		when(repository.findDetails(id)).thenReturn(Optional.of(raw));

		MediaDetails resolved = service.findDetails(id).orElseThrow();

		Assertions.assertThat(resolved.typeLabel()).isEqualTo("Vídeo");
		Assertions.assertThat(resolved.dateSourceLabel()).isEqualTo("EXIF");
	}

	@Test
	void findDetailsLeavesTypeAndDateSourceLabelsNullWhenTheEnumsAreAbsent() {
		MediaDetails raw = new MediaDetails(id, "f.bin", null, null, null, null, null, null, null, null, null, null,
				null, null, null, null, null, null, null, null, null, null, null);

		when(repository.findDetails(id)).thenReturn(Optional.of(raw));

		MediaDetails resolved = service.findDetails(id).orElseThrow();

		Assertions.assertThat(resolved.typeLabel()).isNull();
		Assertions.assertThat(resolved.dateSourceLabel()).isNull();
		Assertions.assertThat(resolved.labels().captureDate()).as("no date, no row").isNull();
		Assertions.assertThat(resolved.labels().duration()).isNull();
		Assertions.assertThat(resolved.labels().locationConfidenceReason()).isNull();
		Assertions.assertThat(resolved.labels().awaitsLocation()).isFalse();
	}

	/**
	 * The lightbox prints these as they come: the capture date as every screen
	 * shows a date, the duration as a clock, and why the location is as certain as
	 * it is.
	 */
	@Test
	void findDetailsResolvesTheReadingsTheLightboxPrints() {
		MediaDetails raw = new MediaDetails(id, "f.mp4", FileType.VIDEO, LocalDateTime.of(2021, 3, 25, 20, 40, 50),
				null, null, null, null, null, null, null, -23.5, -46.6, 3_725.4, null, null, "São Paulo", null, null,
				"VERY_HIGH", null, null, null);

		when(repository.findDetails(id)).thenReturn(Optional.of(raw));

		MediaDetails resolved = service.findDetails(id).orElseThrow();

		Assertions.assertThat(resolved.labels().captureDate()).isEqualTo("25/03/2021 20:40:50.000");
		Assertions.assertThat(resolved.labels().duration()).isEqualTo("1:02:05");
		Assertions.assertThat(resolved.labels().locationConfidenceReason()).contains("município");
		Assertions.assertThat(resolved.labels().awaitsLocation()).as("the GPS has a place").isFalse();
	}

	/** Every confidence level explains itself, and a missing one says nothing. */
	@ParameterizedTest
	@CsvSource(nullValues = "null", value = { "HIGH,alta precisão", "MEDIUM,estado", "LOW,aproximada",
			"VERY_LOW,Não foi possível", "' ',null" })
	void eachConfidenceLevelHasItsOwnReason(String level, String reason) {
		MediaDetails raw = new MediaDetails(id, "f.jpg", FileType.PHOTO, null, null, null, null, null, null, null,
				null, -23.5, -46.6, null, null, null, "São Paulo", null, null, level, null, null, null);

		when(repository.findDetails(id)).thenReturn(Optional.of(raw));

		String resolved = service.findDetails(id).orElseThrow().labels().locationConfidenceReason();

		if (reason == null) {
			Assertions.assertThat(resolved).isNull();
		} else {
			Assertions.assertThat(resolved).contains(reason);
		}
	}

	/** GPS with no place is what the timeline points at when geo is missing. */
	@Test
	void aFileWithGpsAndNoPlaceAwaitsALocation() {
		MediaDetails raw = new MediaDetails(id, "f.jpg", FileType.PHOTO, null, null, null, null, null, null, null,
				null, -23.5, -46.6, null, null, null, "", null, null, "NOT_A_LEVEL", null, null, null);

		when(repository.findDetails(id)).thenReturn(Optional.of(raw));

		MediaDetails resolved = service.findDetails(id).orElseThrow();

		Assertions.assertThat(resolved.labels().awaitsLocation()).isTrue();
		Assertions.assertThat(resolved.labels().locationConfidenceReason()).as("an unknown level has no reason")
				.isNull();
	}

	private MediaDetails details(String confidenceCode, String providerCode) {
		return new MediaDetails(id, "f.jpg", FileType.PHOTO, null, null, null, null, null, null, null, null, null, null,
				null, null, null, null, null, null, confidenceCode, providerCode, null, null);
	}
}