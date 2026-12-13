package br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto;

/**
 * What excluding a folder from duplicate comparison did.
 *
 * @param created whether the folder became an exclusion of its own
 * @param coveringFolder when it did not, the excluded folder - itself or one
 * above it - that already hides it; null for a path that names no folder
 * @param absorbed exclusions below the folder - subfolders and single files -
 * that it now covers, and that were removed in its favour
 */
public record FolderExclusionOutcome(boolean created, String coveringFolder, int absorbed) {
}