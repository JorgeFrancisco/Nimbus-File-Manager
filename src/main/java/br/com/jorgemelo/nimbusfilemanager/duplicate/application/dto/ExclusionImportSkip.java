package br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto;

/** A path an import left out, and the reason, already localized. */
public record ExclusionImportSkip(String path, String reason) {
}