package br.com.jorgemelo.nimbusfilemanager.metadata.application.dto;

/**
 * The picture of a video as its packets tell it: where the last shown frame
 * ends, in seconds from the start, and how many frames are shown at all.
 */
public record VideoPicture(double end, int shownFrames) {
}