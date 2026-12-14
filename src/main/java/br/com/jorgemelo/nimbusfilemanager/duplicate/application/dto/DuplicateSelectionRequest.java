package br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto;

import java.util.List;
import java.util.UUID;

/** The ids a tab of the duplicates screen kept between visits, and that tab. */
public record DuplicateSelectionRequest(String tab, List<UUID> ids) {
}