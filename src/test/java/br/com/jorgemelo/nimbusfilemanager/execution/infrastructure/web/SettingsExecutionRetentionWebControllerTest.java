package br.com.jorgemelo.nimbusfilemanager.execution.infrastructure.web;

import static br.com.jorgemelo.nimbusfilemanager.execution.application.constants.ExecutionRetentionPreferences.DAYS_KEY;
import static br.com.jorgemelo.nimbusfilemanager.execution.application.constants.ExecutionRetentionPreferences.KEEP_KEY;
import static br.com.jorgemelo.nimbusfilemanager.execution.application.constants.ExecutionRetentionPreferences.PAGE_KEY;
import static br.com.jorgemelo.nimbusfilemanager.execution.application.constants.ExecutionRetentionPreferences.TYPE_KEY;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import br.com.jorgemelo.nimbusfilemanager.execution.application.ExecutionRetentionService;
import br.com.jorgemelo.nimbusfilemanager.preferences.application.UserPagePreferenceService;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionType;

class SettingsExecutionRetentionWebControllerTest {

	private final ExecutionRetentionService retention = mock(ExecutionRetentionService.class);
	private final UserPagePreferenceService preferences = mock(UserPagePreferenceService.class);
	private final SettingsExecutionRetentionWebController controller = new SettingsExecutionRetentionWebController(
			retention, preferences);

	@Test
	void cleanupByAgeShouldDeleteFinishedOlderThanDays() {
		when(retention.deleteOlderThanDays(90, null)).thenReturn(3);

		RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

		Assertions.assertThat(controller.cleanupExecutions("age", "", 90, 50, null, redirect))
				.isEqualTo("redirect:/app/settings");

		verify(retention).deleteOlderThanDays(90, null);

		Assertions.assertThat(redirect.getFlashAttributes().get("success").toString()).contains("3");
	}

	@Test
	void cleanupByKeepShouldKeepLatestExecutions() {
		when(retention.keepLatest(50, null)).thenReturn(1);

		RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

		Assertions.assertThat(controller.cleanupExecutions("keep", null, 90, 50, null, redirect))
				.isEqualTo("redirect:/app/settings");

		verify(retention).keepLatest(50, null);

		Assertions.assertThat(redirect.getFlashAttributes().get("success").toString()).contains("1 execução removida");
	}

	@Test
	void cleanupShouldNarrowToTheChosenType() {
		RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

		controller.cleanupExecutions("keep", "ORGANIZATION_PREVIEW", 90, 5, null, redirect);

		verify(retention).keepLatest(5, ExecutionType.ORGANIZATION_PREVIEW);
	}

	/** A name the application does not know is not read as "every type". */
	@Test
	void anUnknownTypeIsRefusedInsteadOfClearingEveryType() {
		RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

		controller.cleanupExecutions("age", "NOT_A_TYPE", 30, 50, null, redirect);

		Assertions.assertThat(redirect.getFlashAttributes()).containsKey("error");

		verifyNoInteractions(retention);
	}

	@Test
	void cleanupShouldRememberTheChoicesForTheNextVisit() {
		controller.cleanupExecutions("age", "INVENTORY", 30, 20, null, new RedirectAttributesModelMap());

		verify(preferences).save("system", PAGE_KEY, TYPE_KEY, "INVENTORY");
		verify(preferences).save("system", PAGE_KEY, DAYS_KEY, "30");
		verify(preferences).save("system", PAGE_KEY, KEEP_KEY, "20");
	}

	@Test
	void cleanupShouldSurfaceValidationErrorsAndStillRememberTheChoices() {
		doThrow(new IllegalArgumentException("O número de dias não pode ser negativo.")).when(retention)
				.deleteOlderThanDays(-1, null);

		RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

		controller.cleanupExecutions("age", "", -1, 50, null, redirect);

		Assertions.assertThat(redirect.getFlashAttributes()).extractingByKey("error")
				.isEqualTo("O número de dias não pode ser negativo.");

		verify(preferences).save("system", PAGE_KEY, DAYS_KEY, "-1");
	}
}