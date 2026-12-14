package br.com.jorgemelo.nimbusfilemanager.duplicate.application;

import static br.com.jorgemelo.nimbusfilemanager.duplicate.application.constants.DuplicateConstants.TAB_EXACT;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.DuplicateRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.CatalogFileRepository;

/**
 * Which of the ids a tab of the duplicates screen kept between visits can
 * still be selected. A selection outlives the page it was made on, and the
 * files in it change in the meantime - through a deletion on this screen, the
 * file explorer, an organization.
 */
@Service
public class DuplicateSelectionService {

	private final CatalogFileRepository catalogFileRepository;
	private final DuplicateRepository duplicateRepository;

	public DuplicateSelectionService(CatalogFileRepository catalogFileRepository,
			DuplicateRepository duplicateRepository) {
		this.catalogFileRepository = catalogFileRepository;
		this.duplicateRepository = duplicateRepository;
	}

	/**
	 * On the exact tab, a file stays selectable only while it is still in a
	 * group: the copy kept when its twins left is in the library but is the last
	 * one, and sending it to quarantine is the one thing the screen must not do by
	 * leftover. The similarity tabs drop their selection with every new analysis,
	 * so there it is enough that the file is still in the library.
	 */
	public List<UUID> stillSelectable(String tab, List<UUID> publicIds) {
		if (publicIds == null || publicIds.isEmpty()) {
			return List.of();
		}

		UUID[] ids = publicIds.toArray(UUID[]::new);

		if (tab == null || TAB_EXACT.equals(tab)) {
			return duplicateRepository.findExactGroupMemberPublicIdsIn(ids);
		}

		return catalogFileRepository.findActivePublicIdsIn(ids);
	}
}