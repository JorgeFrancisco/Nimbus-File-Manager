package br.com.jorgemelo.nimbusfilemanager.duplicate.infrastructure.web;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.DuplicateExclusionService;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.DuplicateExclusionTransfer;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionImportReport;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionImportResponse;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionTransferDocument;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.FolderExclusionOutcome;
import br.com.jorgemelo.nimbusfilemanager.shared.application.constants.SharedConstants;
import br.com.jorgemelo.nimbusfilemanager.shared.i18n.LocalizedComponent;

/**
 * Hides a folder from duplicate comparison, carries the exclusions to and from
 * another installation, or restores files or folders to comparison, undoing an
 * "Excluir da comparação" done from the Duplicados screen. Both duplicate tabs
 * pick the change up again: the exact queries re-filter on the next visit and
 * both similar caches (photo and video) are cleared so they recompute with the
 * item back in - a restore does not move any fingerprint, so the caches would
 * otherwise keep serving the stale, excluded-item-missing grouping.
 */
@Controller
public class SettingsDuplicateExclusionWebController extends LocalizedComponent {

	private static final String EXPORT_FILE_NAME = "nimbus-duplicate-exclusions.json";

	private final DuplicateExclusionService duplicateExclusionService;
	private final DuplicateExclusionTransfer duplicateExclusionTransfer;

	@Autowired
	public SettingsDuplicateExclusionWebController(DuplicateExclusionService duplicateExclusionService,
			DuplicateExclusionTransfer duplicateExclusionTransfer) {
		this.duplicateExclusionService = duplicateExclusionService;
		this.duplicateExclusionTransfer = duplicateExclusionTransfer;
	}

	/** Every exclusion of this installation, for another one to import. */
	@GetMapping("/app/settings/duplicate-exclusions/export")
	public ResponseEntity<ExclusionTransferDocument> exportDuplicateExclusions() {
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
				.header(HttpHeaders.CONTENT_DISPOSITION,
						ContentDisposition.attachment().filename(EXPORT_FILE_NAME).build().toString())
				.body(duplicateExclusionTransfer.export());
	}

	/**
	 * Imports an export, checking every path on this computer first. The screen
	 * reads the file and sends its text; what comes back is one sentence and every
	 * path left out with its reason, or the reason the whole file was refused.
	 */
	@PostMapping("/app/settings/duplicate-exclusions/import")
	@ResponseBody
	public ResponseEntity<Object> importDuplicateExclusions(@RequestBody(required = false) String json) {
		ExclusionImportReport report;

		try {
			report = duplicateExclusionTransfer.importFrom(json);
		} catch (IllegalArgumentException refused) {
			return ResponseEntity.badRequest().body(Map.of(SharedConstants.ATTR_ERROR, refused.getMessage()));
		}

		String summary = report.replaced() > 0
				? message("backend.settings.dupExclImportDoneReplacing", report.folders(), report.files(),
						report.replaced())
				: message("backend.settings.dupExclImportDone", report.folders(), report.files());

		return ResponseEntity.ok(new ExclusionImportResponse(summary, report.skipped()));
	}

	/**
	 * Hides a whole folder (recursively) from duplicate comparison, the same
	 * exclusion the Duplicados screen makes, for a folder chosen here directly.
	 * What it replaced, or which folder already hides it, is said back.
	 * Only a folder that exists on this computer is taken: a mistyped path would
	 * hide nothing and still show as hidden.
	 */
	@PostMapping("/app/settings/duplicate-exclusions/folder/add")
	public String addDuplicateFolderExclusion(@RequestParam(required = false) String folderPath,
			RedirectAttributes redirectAttributes) {
		if (!isExistingFolder(folderPath)) {
			redirectAttributes.addFlashAttribute(SharedConstants.ATTR_ERROR,
					message("backend.settings.dupExclFolderMissing"));

			return SharedConstants.REDIRECT_SETTINGS;
		}

		FolderExclusionOutcome outcome = duplicateExclusionService.excludeFolder(folderPath);

		if (!outcome.created()) {
			redirectAttributes.addFlashAttribute(SharedConstants.ATTR_ERROR,
					message("backend.settings.dupExclFolderCovered", outcome.coveringFolder()));
		} else if (outcome.absorbed() > 0) {
			redirectAttributes.addFlashAttribute(SharedConstants.ATTR_SUCCESS,
					message("backend.settings.dupExclFolderAbsorbed", outcome.absorbed()));
		} else {
			redirectAttributes.addFlashAttribute(SharedConstants.ATTR_SUCCESS,
					message("backend.settings.dupExclFolderAdded"));
		}

		return SharedConstants.REDIRECT_SETTINGS;
	}

	/** Restores a single file to duplicate comparison. */
	@PostMapping("/app/settings/duplicate-exclusions/file/remove")
	public String removeDuplicateFileExclusion(@RequestParam Long id, RedirectAttributes redirectAttributes) {
		duplicateExclusionService.removeFileExclusion(id);

		redirectAttributes.addFlashAttribute(SharedConstants.ATTR_SUCCESS, message("backend.settings.dupExclRemoved"));

		return SharedConstants.REDIRECT_SETTINGS;
	}

	/** Restores a whole folder (recursively) to duplicate comparison. */
	@PostMapping("/app/settings/duplicate-exclusions/folder/remove")
	public String removeDuplicateFolderExclusion(@RequestParam Long id, RedirectAttributes redirectAttributes) {
		duplicateExclusionService.removeFolderExclusion(id);

		redirectAttributes.addFlashAttribute(SharedConstants.ATTR_SUCCESS, message("backend.settings.dupExclRemoved"));

		return SharedConstants.REDIRECT_SETTINGS;
	}

	private static boolean isExistingFolder(String folderPath) {
		if (folderPath == null || folderPath.isBlank()) {
			return false;
		}

		try {
			return Files.isDirectory(Path.of(folderPath.strip()));
		} catch (InvalidPathException _) {
			return false;
		}
	}
}