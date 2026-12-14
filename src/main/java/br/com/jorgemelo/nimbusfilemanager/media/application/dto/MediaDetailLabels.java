package br.com.jorgemelo.nimbusfilemanager.media.application.dto;

/**
 * The readings of a media file the backend resolves for the lightbox, so the
 * page prints them instead of formatting or translating anything.
 *
 * @param captureDate the capture date as every other screen shows a date
 * @param duration the duration as a clock reading
 * @param locationConfidenceReason why the location is as certain as it is
 * @param awaitsLocation the file has GPS but no place was resolved for it
 */
public record MediaDetailLabels(String captureDate, String duration, String locationConfidenceReason,
		boolean awaitsLocation) {
}