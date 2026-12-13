package br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto;

import java.util.List;

/**
 * An import's outcome as the settings screen shows it: one sentence, and the
 * paths left out.
 */
public record ExclusionImportResponse(String summary, List<ExclusionImportSkip> skipped) {
}