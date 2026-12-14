package br.com.jorgemelo.nimbusfilemanager.duplicate.application;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.DuplicateRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.CatalogFileRepository;

@ExtendWith(MockitoExtension.class)
class DuplicateSelectionServiceTest {

	@Mock
	private CatalogFileRepository catalogFileRepository;

	@Mock
	private DuplicateRepository duplicateRepository;

	private final UUID member = UUID.randomUUID();
	private final UUID lastCopy = UUID.randomUUID();

	/**
	 * On the exact tab the copy left behind by its twins is not selectable even
	 * though it is still in the library - and a request that names no tab is read
	 * as that tab, the screen's default.
	 */
	@Test
	void theExactTabKeepsOnlyFilesStillInAGroup() {
		when(duplicateRepository.findExactGroupMemberPublicIdsIn(new UUID[] { member, lastCopy }))
				.thenReturn(List.of(member));

		Assertions.assertThat(service().stillSelectable("exact", List.of(member, lastCopy))).containsExactly(member);
		Assertions.assertThat(service().stillSelectable(null, List.of(member, lastCopy))).containsExactly(member);

		verify(catalogFileRepository, never()).findActivePublicIdsIn(any());
	}

	/**
	 * A similarity tab already starts over with each analysis; it asks the
	 * library.
	 */
	@Test
	void aSimilarityTabKeepsTheFilesStillInTheLibrary() {
		when(catalogFileRepository.findActivePublicIdsIn(new UUID[] { member, lastCopy }))
				.thenReturn(List.of(member, lastCopy));

		Assertions.assertThat(service().stillSelectable("similar", List.of(member, lastCopy)))
				.containsExactly(member, lastCopy);

		verify(duplicateRepository, never()).findExactGroupMemberPublicIdsIn(any());
	}

	@Test
	void asksNothingForAnEmptySelection() {
		Assertions.assertThat(service().stillSelectable("exact", List.of())).isEmpty();
		Assertions.assertThat(service().stillSelectable("videos", null)).isEmpty();

		verifyNoInteractions(catalogFileRepository, duplicateRepository);
	}

	private DuplicateSelectionService service() {
		return new DuplicateSelectionService(catalogFileRepository, duplicateRepository);
	}
}