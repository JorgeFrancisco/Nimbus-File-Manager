package br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto;

import java.util.List;

/**
 * What an import of exclusions did.
 *
 * @param folders the folders it added
 * @param files the files it added
 * @param replaced exclusions already here that an imported folder now covers,
 * removed in its favour
 * @param skipped every path it left out, with the reason
 */
public record ExclusionImportReport(int folders, int files, int replaced, List<ExclusionImportSkip> skipped) {
}