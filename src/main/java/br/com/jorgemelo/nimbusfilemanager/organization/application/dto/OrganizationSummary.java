package br.com.jorgemelo.nimbusfilemanager.organization.application.dto;

/**
 * The counts of one organization plan.
 *
 * <p>
 * {@code sourceFiles} is every file under the source folder and
 * {@code sourceFilesLeft} the ones the limit kept out of this batch, which a
 * next run would reach; both are zero for a plan stored before they were
 * counted.
 */
public record OrganizationSummary(long totalFiles, long filesWithDate, long filesWithoutDate, long alreadyOrganized,
		long plannedMoves, long totalSizeBytes, long conflicts, long targetAlreadyExists, long duplicateTargets,
		long sourceFiles, long sourceFilesLeft) {
}