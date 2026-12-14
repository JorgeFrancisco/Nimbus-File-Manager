package br.com.jorgemelo.nimbusfilemanager.execution.infrastructure.web;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import br.com.jorgemelo.nimbusfilemanager.execution.application.ExecutionRetentionService;
import br.com.jorgemelo.nimbusfilemanager.execution.application.constants.ExecutionRetentionPreferences;
import br.com.jorgemelo.nimbusfilemanager.preferences.application.UserPagePreferenceService;
import br.com.jorgemelo.nimbusfilemanager.shared.application.constants.SharedConstants;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionType;
import br.com.jorgemelo.nimbusfilemanager.shared.i18n.LocalizedComponent;
import br.com.jorgemelo.nimbusfilemanager.shared.util.EnumUtils;
import br.com.jorgemelo.nimbusfilemanager.shared.util.SecurityUtils;

/**
 * Cleanup of the execution history (and its telemetry) from the Sistema tab
 * (admin). {@code mode=age} deletes executions finished more than {@code days}
 * days ago; {@code mode=keep} keeps only the {@code keep} most recent. Both can
 * be narrowed to one {@code type}, blank meaning every type. It only removes
 * finished executions, so it is safe even during an inventory in progress.
 */
@Controller
public class SettingsExecutionRetentionWebController extends LocalizedComponent {

	private final ExecutionRetentionService executionRetentionService;
	private final UserPagePreferenceService userPagePreferenceService;

	@Autowired
	public SettingsExecutionRetentionWebController(ExecutionRetentionService executionRetentionService,
			UserPagePreferenceService userPagePreferenceService) {
		this.executionRetentionService = executionRetentionService;
		this.userPagePreferenceService = userPagePreferenceService;
	}

	@PostMapping("/app/settings/executions/cleanup")
	public String cleanupExecutions(@RequestParam(defaultValue = "age") String mode,
			@RequestParam(required = false) String type,
			@RequestParam(defaultValue = "" + ExecutionRetentionPreferences.DEFAULT_DAYS) int days,
			@RequestParam(defaultValue = "" + ExecutionRetentionPreferences.DEFAULT_KEEP) int keep,
			Authentication authentication, RedirectAttributes redirectAttributes) {
		ExecutionType selected = EnumUtils.valueOfOrNull(ExecutionType.class, type);

		// Remembered before anything can fail: the panel reopens on what was asked
		// for, also when the value was refused.
		remember(SecurityUtils.usernameOr(authentication, "system"), selected, days, keep);

		// A name this version does not know - a page left open across an update -
		// is refused rather than read as blank, which would clear every type.
		if (selected == null && type != null && !type.isBlank()) {
			redirectAttributes.addFlashAttribute(SharedConstants.ATTR_ERROR, message("backend.retention.unknownType"));

			return SharedConstants.REDIRECT_SETTINGS;
		}

		try {
			int removed = "keep".equals(mode) ? executionRetentionService.keepLatest(keep, selected)
					: executionRetentionService.deleteOlderThanDays(days, selected);

			String key = removed == 1 ? "backend.settings.executionRemoved" : "backend.settings.executionsRemoved";

			redirectAttributes.addFlashAttribute(SharedConstants.ATTR_SUCCESS, message(key, removed));
		} catch (IllegalArgumentException e) {
			redirectAttributes.addFlashAttribute(SharedConstants.ATTR_ERROR, e.getMessage());
		}

		return SharedConstants.REDIRECT_SETTINGS;
	}

	private void remember(String username, ExecutionType type, int days, int keep) {
		save(username, ExecutionRetentionPreferences.TYPE_KEY, type == null ? "" : type.name());
		save(username, ExecutionRetentionPreferences.DAYS_KEY, String.valueOf(days));
		save(username, ExecutionRetentionPreferences.KEEP_KEY, String.valueOf(keep));
	}

	private void save(String username, String key, String value) {
		userPagePreferenceService.save(username, ExecutionRetentionPreferences.PAGE_KEY, key, value);
	}
}