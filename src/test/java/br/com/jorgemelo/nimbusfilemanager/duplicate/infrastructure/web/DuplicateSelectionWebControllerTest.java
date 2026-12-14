package br.com.jorgemelo.nimbusfilemanager.duplicate.infrastructure.web;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.DuplicateFolderMark;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.DuplicateSelectionService;

class DuplicateSelectionWebControllerTest {

	private final DuplicateSelectionService service = mock(DuplicateSelectionService.class);
	private final DuplicateSelectionWebController controller = new DuplicateSelectionWebController(service,
			new DuplicateFolderMark());

	/**
	 * The page sends what it shows and gets back the ids left ticked - the guard
	 * keeping a survivor in each group is the backend's.
	 */
	@Test
	void answersAFolderMarkThroughRealHttp() throws Exception {
		MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

		mockMvc.perform(post("/app/duplicates/selection/folder-mark").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"scope":"replace","folder":"D:\\\\a","members":[
						{"id":"1","group":"g","folder":"D:\\\\a","recommendedKeep":true,"checked":false},
						{"id":"2","group":"g","folder":"D:\\\\a","recommendedKeep":false,"checked":false}]}"""))
				.andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0]").value("2"));
	}

	/** How the selection's size reads comes from the one formatter there is. */
	@Test
	void readsTheSizeOfTheSelectionThroughRealHttp() throws Exception {
		MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

		mockMvc.perform(get("/app/duplicates/selection/size").param("bytes", "1536")).andExpect(status().isOk())
				.andExpect(jsonPath("$.bytes").value(1536)).andExpect(jsonPath("$.formatted").isString());
	}

	/** The tab and the ids the screen sends are bound and answered as they are. */
	@Test
	void answersWhichKeptIdsAreStillSelectableThroughRealHttp() throws Exception {
		UUID member = UUID.randomUUID();
		UUID lastCopy = UUID.randomUUID();

		when(service.stillSelectable("exact", List.of(member, lastCopy))).thenReturn(List.of(member));

		MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

		mockMvc.perform(post("/app/duplicates/selection/current").contentType(MediaType.APPLICATION_JSON)
				.content("{\"tab\":\"exact\",\"ids\":[\"" + member + "\",\"" + lastCopy + "\"]}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0]").value(member.toString()));
	}

	@Test
	void answersNothingWithoutARequest() {
		Assertions.assertThat(controller.currentSelection(null)).isEmpty();

		verifyNoInteractions(service);
	}
}