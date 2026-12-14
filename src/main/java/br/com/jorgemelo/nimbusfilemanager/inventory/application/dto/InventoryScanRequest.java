package br.com.jorgemelo.nimbusfilemanager.inventory.application.dto;

import java.nio.file.Path;

import br.com.jorgemelo.nimbusfilemanager.metadata.application.dto.MetadataOptions;

/**
 * Everything one inventory pass needs to know, resolved once when it starts.
 *
 * <p>
 * As a record the arguments are typed, they travel by ordinary argument, and
 * nothing has to be a bean to receive them - a string parameter map would make
 * every reader parse every argument again.
 *
 * @param sourcePath the folder being walked, already normalised
 * @param scanOptions what the walk includes and skips
 * @param metadataOptions what the extraction computes for each file
 */
public record InventoryScanRequest(Path sourcePath, ScanOptions scanOptions, MetadataOptions metadataOptions) {
}