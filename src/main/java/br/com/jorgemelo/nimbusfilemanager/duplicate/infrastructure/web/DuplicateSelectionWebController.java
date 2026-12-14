package br.com.jorgemelo.nimbusfilemanager.duplicate.infrastructure.web;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.DuplicateFolderMark;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.DuplicateSelectionService;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.DuplicateSelectionRequest;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.FolderMarkRequest;
import br.com.jorgemelo.nimbusfilemanager.shared.application.dto.SizeResponse;

/**
 * Answers the duplicates screen about its selection: which kept ids are still
 * selectable when it reopens, what a folder mark leaves ticked, and how the
 * size of the selection reads.
 */
@Controller
public class DuplicateSelectionWebController {

	private final DuplicateSelectionService duplicateSelectionService;
	private final DuplicateFolderMark duplicateFolderMark;

	public DuplicateSelectionWebController(DuplicateSelectionService duplicateSelectionService,
			DuplicateFolderMark duplicateFolderMark) {
		this.duplicateSelectionService = duplicateSelectionService;
		this.duplicateFolderMark = duplicateFolderMark;
	}

	@PostMapping("/app/duplicates/selection/folder-mark")
	@ResponseBody
	public List<String> folderMark(@RequestBody FolderMarkRequest request) {
		return duplicateFolderMark.apply(request);
	}

	/**
	 * The selection spans pages, so its total is summed where it is kept; how a
	 * byte count reads is still said in one place only.
	 */
	@GetMapping("/app/duplicates/selection/size")
	@ResponseBody
	public SizeResponse size(@RequestParam long bytes) {
		return SizeResponse.of(bytes);
	}

	@PostMapping("/app/duplicates/selection/current")
	@ResponseBody
	public List<UUID> currentSelection(@RequestBody DuplicateSelectionRequest request) {
		return request == null ? List.of() : duplicateSelectionService.stillSelectable(request.tab(), request.ids());
	}
}