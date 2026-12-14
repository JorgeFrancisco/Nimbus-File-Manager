package br.com.jorgemelo.nimbusfilemanager.duplicate.infrastructure.web;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.DuplicateSelectionService;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.DuplicateSelectionRequest;

/**
 * Answers the duplicates screen when it reopens with a selection kept from an
 * earlier visit, so that ids no longer selectable stop being counted.
 */
@Controller
public class DuplicateSelectionWebController {

	private final DuplicateSelectionService duplicateSelectionService;

	public DuplicateSelectionWebController(DuplicateSelectionService duplicateSelectionService) {
		this.duplicateSelectionService = duplicateSelectionService;
	}

	@PostMapping("/app/duplicates/selection/current")
	@ResponseBody
	public List<UUID> currentSelection(@RequestBody DuplicateSelectionRequest request) {
		return request == null ? List.of() : duplicateSelectionService.stillSelectable(request.tab(), request.ids());
	}
}