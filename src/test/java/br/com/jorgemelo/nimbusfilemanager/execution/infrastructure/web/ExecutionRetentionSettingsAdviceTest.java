package br.com.jorgemelo.nimbusfilemanager.execution.infrastructure.web;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.text.Collator;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.ui.ConcurrentModel;
import org.springframework.ui.Model;

import br.com.jorgemelo.nimbusfilemanager.execution.application.constants.ExecutionRetentionPreferences;
import br.com.jorgemelo.nimbusfilemanager.execution.application.dto.ExecutionTypeOption;
import br.com.jorgemelo.nimbusfilemanager.preferences.application.UserPagePreferenceService;
import br.com.jorgemelo.nimbusfilemanager.shared.application.ExecutionLabels;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionType;

/** Read side of the execution history cleanup: the types and the choices. */
class ExecutionRetentionSettingsAdviceTest {

	private final UserPagePreferenceService preferences = mock(UserPagePreferenceService.class);
	private final ExecutionRetentionSettingsAdvice advice = new ExecutionRetentionSettingsAdvice(new ExecutionLabels(),
			preferences);

	@Test
	void offersEveryTypeByItsNameInAlphabeticalOrder() {
		Model model = new ConcurrentModel();

		advice.addTo(model, null);

		@SuppressWarnings("unchecked")
		List<ExecutionTypeOption> options = (List<ExecutionTypeOption>) model.getAttribute("executionRetentionTypes");

		Assertions.assertThat(options).hasSize(ExecutionType.values().length)
				.contains(new ExecutionTypeOption("ORGANIZATION_PREVIEW", "Prévia de organização"));
		Assertions.assertThat(options).extracting(ExecutionTypeOption::label)
				.isSortedAccordingTo(Collator.getInstance(LocaleContextHolder.getLocale()));
	}

	@Test
	void opensOnEveryTypeAndTheDefaultNumbersBeforeAnythingWasChosen() {
		Model model = new ConcurrentModel();

		advice.addTo(model, null);

		Assertions.assertThat(model.getAttribute("executionRetentionType")).isEqualTo("");
		Assertions.assertThat(model.getAttribute("executionRetentionDays"))
				.isEqualTo(ExecutionRetentionPreferences.DEFAULT_DAYS);
		Assertions.assertThat(model.getAttribute("executionRetentionKeep"))
				.isEqualTo(ExecutionRetentionPreferences.DEFAULT_KEEP);
	}

	@Test
	void reopensOnWhatWasLastChosen() {
		when(preferences.find("system", ExecutionRetentionPreferences.PAGE_KEY))
				.thenReturn(Map.of(ExecutionRetentionPreferences.TYPE_KEY, "ORGANIZATION_PREVIEW",
						ExecutionRetentionPreferences.DAYS_KEY, "7", ExecutionRetentionPreferences.KEEP_KEY, "0"));

		Model model = new ConcurrentModel();

		advice.addTo(model, null);

		Assertions.assertThat(model.getAttribute("executionRetentionType")).isEqualTo("ORGANIZATION_PREVIEW");
		Assertions.assertThat(model.getAttribute("executionRetentionDays")).isEqualTo(7);
		Assertions.assertThat(model.getAttribute("executionRetentionKeep")).isEqualTo(0);
	}

	/**
	 * A stored type this version no longer has, or a number that does not parse,
	 * falls back instead of failing the whole settings page.
	 */
	@Test
	void fallsBackWhenWhatWasStoredNoLongerReads() {
		when(preferences.find("system", ExecutionRetentionPreferences.PAGE_KEY))
				.thenReturn(Map.of(ExecutionRetentionPreferences.TYPE_KEY, "GONE",
						ExecutionRetentionPreferences.DAYS_KEY, "many"));

		Model model = new ConcurrentModel();

		advice.addTo(model, null);

		Assertions.assertThat(model.getAttribute("executionRetentionType")).isEqualTo("");
		Assertions.assertThat(model.getAttribute("executionRetentionDays"))
				.isEqualTo(ExecutionRetentionPreferences.DEFAULT_DAYS);
	}
}