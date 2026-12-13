package br.com.jorgemelo.nimbusfilemanager.duplicate.application;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionImportReport;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionImportSkip;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionTransferDocument;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.FolderExclusionOutcome;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.DuplicateExclusionFileView;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.PathFlavor;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.CatalogFile;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.CatalogFileLocationRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.i18n.LocalizedComponent;
import br.com.jorgemelo.nimbusfilemanager.shared.util.PathUtils;

/**
 * Carries the duplicate-comparison exclusions from one installation to another.
 *
 * <p>
 * An import checks every path on this computer before it adds anything. A list
 * written somewhere else names folders and files that may not be here, and an
 * exclusion of a path that does not exist hides nothing while still showing as
 * hidden - so such a path is left out, and said to be. A file must also be in
 * the catalog already: its exclusion is kept against the catalogued file, so a
 * file the inventory has not reached yet cannot be excluded until it does.
 */
@Service
public class DuplicateExclusionTransfer extends LocalizedComponent {

	private static final int FORMAT_VERSION = 1;

	private final DuplicateExclusionService duplicateExclusionService;
	private final CatalogFileLocationRepository catalogFileLocationRepository;
	private final ObjectMapper objectMapper;

	@Autowired
	public DuplicateExclusionTransfer(DuplicateExclusionService duplicateExclusionService,
			CatalogFileLocationRepository catalogFileLocationRepository, ObjectMapper objectMapper) {
		this.duplicateExclusionService = duplicateExclusionService;
		this.catalogFileLocationRepository = catalogFileLocationRepository;
		this.objectMapper = objectMapper;
	}

	/** Every exclusion of this installation, as another one imports them. */
	public ExclusionTransferDocument export() {
		List<String> folders = duplicateExclusionService.excludedFolders().stream().sorted().toList();
		List<String> files = duplicateExclusionService.fileExclusions().stream()
				.map(DuplicateExclusionFileView::currentPath).filter(Objects::nonNull).sorted().toList();

		return new ExclusionTransferDocument(FORMAT_VERSION, folders, files);
	}

	/**
	 * Adds the exclusions a document names, folders first: an imported folder then
	 * covers the files under it, and they are not added one by one.
	 *
	 * @throws IllegalArgumentException with the reason, already localized, when
	 * the text is not an export of exclusions this version can read
	 */
	public ExclusionImportReport importFrom(String json) {
		ExclusionTransferDocument document = read(json);

		List<ExclusionImportSkip> skipped = new ArrayList<>();
		int folders = 0;
		int replaced = 0;

		for (String folder : listed(document.folders())) {
			if (!isFolder(folder)) {
				skipped.add(new ExclusionImportSkip(folder, message("backend.settings.dupExclImportFolderMissing")));
				continue;
			}

			FolderExclusionOutcome outcome = duplicateExclusionService.excludeFolder(folder);

			if (outcome.created()) {
				folders++;
				replaced += outcome.absorbed();
			} else {
				skipped.add(covered(folder, outcome.coveringFolder()));
			}
		}

		List<String> excludedFolders = duplicateExclusionService.excludedFolders();
		int files = 0;

		for (String file : listed(document.files())) {
			Optional<String> refusal = importFile(file, excludedFolders);

			if (refusal.isPresent()) {
				skipped.add(new ExclusionImportSkip(file, refusal.get()));
			} else {
				files++;
			}
		}

		return new ExclusionImportReport(folders, files, replaced, skipped);
	}

	private ExclusionTransferDocument read(String json) {
		ExclusionTransferDocument document;

		try {
			document = json == null ? null : objectMapper.readValue(json, ExclusionTransferDocument.class);
		} catch (JsonProcessingException _) {
			document = null;
		}

		if (document == null) {
			throw new IllegalArgumentException(message("backend.settings.dupExclImportInvalid"));
		}

		if (document.version() != FORMAT_VERSION) {
			throw new IllegalArgumentException(
					message("backend.settings.dupExclImportVersion", String.valueOf(document.version())));
		}

		return document;
	}

	/** Adds one file's exclusion, or says why it did not. */
	private Optional<String> importFile(String file, List<String> excludedFolders) {
		if (!isFile(file)) {
			return Optional.of(message("backend.settings.dupExclImportFileMissing"));
		}

		Optional<String> covering = duplicateExclusionService.coveringFolder(file, excludedFolders);

		if (covering.isPresent()) {
			return Optional.of(message("backend.settings.dupExclImportCovered", covering.get()));
		}

		Optional<CatalogFile> catalogFile = catalogued(file);

		if (catalogFile.isEmpty()) {
			return Optional.of(message("backend.settings.dupExclImportNotCatalogued"));
		}

		if (!duplicateExclusionService.excludeFile(catalogFile.get().getCatalogFilePublicId())) {
			return Optional.of(message("backend.settings.dupExclImportFileAlready"));
		}

		return Optional.empty();
	}

	private ExclusionImportSkip covered(String path, String coveringFolder) {
		return new ExclusionImportSkip(path, message("backend.settings.dupExclImportCovered", coveringFolder));
	}

	private Optional<CatalogFile> catalogued(String file) {
		Path path = Path.of(file);

		return catalogFileLocationRepository.findPresentByPath(PathUtils.normalize(path), PathFlavor.of(path).name());
	}

	private static List<String> listed(List<String> paths) {
		return paths == null ? List.of() : paths.stream().filter(path -> path != null && !path.isBlank()).toList();
	}

	private static boolean isFolder(String path) {
		try {
			return Files.isDirectory(Path.of(path));
		} catch (InvalidPathException _) {
			return false;
		}
	}

	private static boolean isFile(String path) {
		try {
			return Files.isRegularFile(Path.of(path));
		} catch (InvalidPathException _) {
			return false;
		}
	}
}