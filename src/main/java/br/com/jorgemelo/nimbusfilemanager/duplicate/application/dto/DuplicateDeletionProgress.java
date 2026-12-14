package br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto;

/**
 * Snapshot of a background Duplicados deletion for the screen to poll: while
 * {@code running} is true it drives a "Movendo X de N" bar from
 * {@code processed}/{@code total}; once it turns false {@code result} carries
 * the final {@link DuplicateDeletionResult} (null while still running).
 *
 * <p>
 * {@code notice} is why some of the files asked for were not moved, already
 * worded, or null when nothing was left behind. The screen shows it in a
 * dialog, because a status line reading "0 moved" is read as success.
 */
public record DuplicateDeletionProgress(boolean running, int processed, int total, double percent,
		DuplicateDeletionResult result, String notice) {
}