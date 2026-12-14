package br.com.jorgemelo.nimbusfilemanager.update.infrastructure.web;

import java.util.Locale;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

import br.com.jorgemelo.nimbusfilemanager.shared.application.InstalledVersion;
import br.com.jorgemelo.nimbusfilemanager.shared.i18n.LocalizedComponent;
import br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.config.properties.UpdateProperties;
import br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.web.SettingsSectionModel;
import br.com.jorgemelo.nimbusfilemanager.update.application.UpdateCheckService;
import br.com.jorgemelo.nimbusfilemanager.update.application.UpdateInstallProgress;
import br.com.jorgemelo.nimbusfilemanager.update.application.UpdateInstallService;
import br.com.jorgemelo.nimbusfilemanager.update.application.dto.AvailableUpdate;
import br.com.jorgemelo.nimbusfilemanager.update.application.dto.UpdateInstallSnapshot;
import br.com.jorgemelo.nimbusfilemanager.update.application.dto.UpdateStatus;
import br.com.jorgemelo.nimbusfilemanager.update.domain.enums.UpdatePhase;

/**
 * Read-side assembler for the update section of the settings page, split from
 * its actions the same way the embedded-database section is.
 *
 * <p>
 * Checking is offered only to a run that knows its own version. Outside a
 * packaged build there is nothing to compare against, and a button that could
 * only ever answer "nothing found" would be a button that lies about why.
 */
@Component
public class UpdateSettingsModel extends LocalizedComponent implements SettingsSectionModel {

	private final UpdateCheckService updateCheckService;
	private final UpdateInstallService updateInstallService;
	private final UpdateProperties updateProperties;
	private final UpdateInstallProgress progress;

	@Autowired
	public UpdateSettingsModel(UpdateCheckService updateCheckService, UpdateInstallService updateInstallService,
			UpdateProperties updateProperties, UpdateInstallProgress progress) {
		this.updateCheckService = updateCheckService;
		this.updateInstallService = updateInstallService;
		this.updateProperties = updateProperties;
		this.progress = progress;
	}

	@Override
	public void addTo(Model model, Authentication authentication) {
		Optional<String> installed = InstalledVersion.current();
		Optional<AvailableUpdate> update = updateCheckService.available();

		model.addAttribute("updateStatus",
				new UpdateStatus(installed.orElse(null), update.isPresent(),
						update.map(AvailableUpdate::published).orElse(null),
						update.map(found -> found.release().page()).orElse(null),
						updateProperties.enabled() && installed.isPresent(), updateInstallService.canInstall(),
						updateCheckService.lastCheckedAt()));

		// The install outlives the request that started it, so the screen reads its
		// state here rather than from a flash attribute that only existed once.
		UpdateInstallSnapshot snapshot = progress.snapshot();

		model.addAttribute("updateProgress", snapshot);

		// What the panel says about the install, decided here: offered only when
		// nothing is installing, the running phase in words, and a failure only with
		// a message to show.
		model.addAttribute("updateCanInstall", updateInstallService.canInstall() && !snapshot.running());
		model.addAttribute("updatePhaseLabel", snapshot.running() ? phaseLabel(snapshot) : null);
		model.addAttribute("updateFailure", snapshot.phase() == UpdatePhase.FAILED ? snapshot.message() : null);

		// The installer is taking over: the page waits for the application to come
		// back.
		model.addAttribute("updateRestarting", snapshot.phase() == UpdatePhase.STARTING);
	}

	private String phaseLabel(UpdateInstallSnapshot snapshot) {
		return switch (snapshot.phase()) {
		case DOWNLOADING -> snapshot.percent() >= 0
				? message("settings.update.downloading", String.format(Locale.ROOT, "%.0f", snapshot.percent()))
				: message("settings.update.downloadingUnknown");
		case VERIFYING -> message("settings.update.verifying");
		case STARTING -> message("settings.update.starting");
		case IDLE, FAILED -> null;
		};
	}
}