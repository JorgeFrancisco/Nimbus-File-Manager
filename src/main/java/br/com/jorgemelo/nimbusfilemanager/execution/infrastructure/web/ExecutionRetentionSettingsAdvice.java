package br.com.jorgemelo.nimbusfilemanager.execution.infrastructure.web;

import java.text.Collator;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import br.com.jorgemelo.nimbusfilemanager.execution.application.constants.ExecutionRetentionPreferences;
import br.com.jorgemelo.nimbusfilemanager.execution.application.dto.ExecutionTypeOption;
import br.com.jorgemelo.nimbusfilemanager.preferences.application.UserPagePreferenceService;
import br.com.jorgemelo.nimbusfilemanager.settings.infrastructure.web.SettingsWebController;
import br.com.jorgemelo.nimbusfilemanager.shared.application.ExecutionLabels;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionType;
import br.com.jorgemelo.nimbusfilemanager.shared.util.EnumUtils;
import br.com.jorgemelo.nimbusfilemanager.shared.util.SecurityUtils;

/**
 * Read side of the execution history cleanup panel on the settings page: the
 * kinds of execution it can be narrowed to, and the choices to reopen it on.
 * An advice for the reason the metadata panel has one - the settings
 * controller is at the parameter limit, and the panel's read side stays in the
 * domain that owns it.
 */
@ControllerAdvice(assignableTypes = SettingsWebController.class)
public class ExecutionRetentionSettingsAdvice {

	private final ExecutionLabels executionLabels;
	private final UserPagePreferenceService userPagePreferenceService;

	public ExecutionRetentionSettingsAdvice(ExecutionLabels executionLabels,
			UserPagePreferenceService userPagePreferenceService) {
		this.executionLabels = executionLabels;
		this.userPagePreferenceService = userPagePreferenceService;
	}

	@ModelAttribute
	public void addTo(Model model, Authentication authentication) {
		Map<String, String> preferences = userPagePreferenceService
				.find(SecurityUtils.usernameOr(authentication, "system"), ExecutionRetentionPreferences.PAGE_KEY);

		ExecutionType type = EnumUtils.valueOfOrNull(ExecutionType.class,
				preferences.get(ExecutionRetentionPreferences.TYPE_KEY));

		model.addAttribute("executionRetentionTypes", options());
		model.addAttribute("executionRetentionType", type == null ? "" : type.name());
		model.addAttribute("executionRetentionDays", number(preferences.get(ExecutionRetentionPreferences.DAYS_KEY),
				ExecutionRetentionPreferences.DEFAULT_DAYS));
		model.addAttribute("executionRetentionKeep", number(preferences.get(ExecutionRetentionPreferences.KEEP_KEY),
				ExecutionRetentionPreferences.DEFAULT_KEEP));
	}

	/** Every kind, in the order its name reads in the user's language. */
	private List<ExecutionTypeOption> options() {
		Collator collator = Collator.getInstance(LocaleContextHolder.getLocale());

		return Arrays.stream(ExecutionType.values())
				.map(type -> new ExecutionTypeOption(type.name(), executionLabels.type(type)))
				.sorted(Comparator.comparing(ExecutionTypeOption::label, collator)).toList();
	}

	/**
	 * A remembered number, or the default when nothing valid was stored. A
	 * negative one is kept, so the form shows what was refused.
	 */
	private static int number(String saved, int fallback) {
		try {
			return saved == null ? fallback : Integer.parseInt(saved);
		} catch (NumberFormatException _) {
			return fallback;
		}
	}
}