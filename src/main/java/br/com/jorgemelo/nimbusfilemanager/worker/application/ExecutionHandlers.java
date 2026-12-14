package br.com.jorgemelo.nimbusfilemanager.worker.application;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import br.com.jorgemelo.nimbusfilemanager.execution.application.ExecutionJobHandler;
import br.com.jorgemelo.nimbusfilemanager.execution.application.ExecutionOwnership;
import br.com.jorgemelo.nimbusfilemanager.execution.application.dto.ClaimedExecution;
import br.com.jorgemelo.nimbusfilemanager.settings.application.AppSettingService;
import br.com.jorgemelo.nimbusfilemanager.shared.application.constants.NimbusProfiles;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.Execution;

/**
 * The handler of each execution type, and how one is started.
 *
 * <p>
 * Starting is more than calling it: the job begins on the settings as they are
 * at that moment. The settings screen runs in the application, and saving there
 * evicts only the application's cache - without its own eviction the worker
 * would go on answering from what it had read before, so a quarantine folder
 * set a minute earlier would still be empty here and the deletion that needed
 * it would go nowhere. Every start drops the worker's cache, so a job reads
 * what was saved before it was queued.
 */
@Component
@Profile(NimbusProfiles.WORKER)
class ExecutionHandlers {

	private final Map<ExecutionType, ExecutionJobHandler> byType;
	private final AppSettingService appSettingService;

	ExecutionHandlers(List<ExecutionJobHandler> handlers, AppSettingService appSettingService) {
		this.byType = handlers.stream().collect(Collectors.toMap(ExecutionJobHandler::type, Function.identity()));
		this.appSettingService = appSettingService;
	}

	boolean canRun(ExecutionType type) {
		return byType.containsKey(type);
	}

	/**
	 * Whether this type locks the paths it works on. A type with no handler is
	 * taken to need them: the safe answer for work nobody here can describe.
	 */
	boolean requiresPathLock(ExecutionType type) {
		ExecutionJobHandler handler = byType.get(type);

		return handler == null || handler.requiresPathLock();
	}

	/** Runs the execution with its type's handler; {@link #canRun} said so. */
	void run(ExecutionType type, Execution execution, ClaimedExecution claimed, ExecutionOwnership ownership) {
		appSettingService.evictAll();

		byType.get(type).handle(execution, claimed, ownership);
	}
}