package br.com.jorgemelo.nimbusfilemanager.media.application.dto;

import java.time.LocalDateTime;
import java.util.UUID;

import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.DateSource;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.FileType;

/**
 * What the lightbox shows about one media file. The labels are the readings
 * the screen prints as they are: the capture date, the duration, why the
 * location is as certain as it is, and whether the file has GPS still waiting
 * for a place.
 */
public record MediaDetails(UUID id, String fileName, FileType type, LocalDateTime captureDate, DateSource dateSource,
		LocalDateTime createdAt, LocalDateTime modifiedAt, Integer width, Integer height, String manufacturer,
		String model, Double latitude, Double longitude, Double durationSeconds, String currentPath, String contentUrl,
		String location, Double locationDistanceKm, String locationConfidence, String locationConfidenceLevel,
		String locationSource, String typeLabel, String dateSourceLabel, MediaDetailLabels labels) {

	/** The raw reading, before the service resolves its labels. */
	public MediaDetails(UUID id, String fileName, FileType type, LocalDateTime captureDate, DateSource dateSource,
			LocalDateTime createdAt, LocalDateTime modifiedAt, Integer width, Integer height, String manufacturer,
			String model, Double latitude, Double longitude, Double durationSeconds, String currentPath,
			String contentUrl, String location, Double locationDistanceKm, String locationConfidence,
			String locationConfidenceLevel, String locationSource, String typeLabel, String dateSourceLabel) {
		this(id, fileName, type, captureDate, dateSource, createdAt, modifiedAt, width, height, manufacturer, model,
				latitude, longitude, durationSeconds, currentPath, contentUrl, location, locationDistanceKm,
				locationConfidence, locationConfidenceLevel, locationSource, typeLabel, dateSourceLabel, null);
	}
}