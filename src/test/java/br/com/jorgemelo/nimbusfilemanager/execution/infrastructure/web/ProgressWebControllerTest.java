package br.com.jorgemelo.nimbusfilemanager.execution.infrastructure.web;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;

import br.com.jorgemelo.nimbusfilemanager.execution.application.ExecutionCancellationService;
import br.com.jorgemelo.nimbusfilemanager.execution.infrastructure.persistence.ExecutionQueue;
import br.com.jorgemelo.nimbusfilemanager.execution.application.ExecutionQueryService;

class ProgressWebControllerTest {

	private final ExecutionQueue executionQueue = mock(ExecutionQueue.class);

	private final ExecutionCancellationService executionCancellationService = new ExecutionCancellationService(
			executionQueue, Clock.systemUTC());
	private final ExecutionQueryService executionQueryService = mock(ExecutionQueryService.class);
	private final ProgressWebController controller = new ProgressWebController(executionCancellationService,
			executionQueryService);

	/** An organization run leads back to its form and on to its detail. */
	@Test
	void anOrganizationRunLeadsToItsDetailWithTheMoveCounters() {
		UUID executionId = UUID.randomUUID();
		ExtendedModelMap model = new ExtendedModelMap();

		String view = controller.progress(executionId, "organization-execute", model);

		Assertions.assertThat(view).isEqualTo("app/execution-progress");
		Assertions.assertThat(model).containsEntry("executionId", executionId)
				.containsEntry("backUrl", "/app/organization")
				.containsEntry("resultUrl", "/app/executions/" + executionId)
				.containsEntry("movedLabelKey", "execution.moved")
				.containsEntry("skippedLabelKey", "execution.skipped");
	}

	/**
	 * A preview leads on to its plan, and words the counters as what would
	 * happen.
	 */
	@Test
	void aPreviewLeadsToItsPlanAndSaysWhatWouldHappen() {
		UUID executionId = UUID.randomUUID();
		ExtendedModelMap model = new ExtendedModelMap();

		controller.progress(executionId, "organization-preview", model);

		Assertions.assertThat(model).containsEntry("backUrl", "/app/organization")
				.containsEntry("resultUrl", "/app/organization/preview/" + executionId)
				.containsEntry("movedLabelKey", "execution.wouldMove")
				.containsEntry("skippedLabelKey", "org.alreadyOrganized");
	}

	/** Any other run moves nothing, so it shows no move counters. */
	@Test
	void anInventoryRunShowsNoMoveCounters() {
		UUID executionId = UUID.randomUUID();
		ExtendedModelMap model = new ExtendedModelMap();

		controller.progress(executionId, "inventory", model);

		Assertions.assertThat(model).containsEntry("backUrl", "/app")
				.containsEntry("resultUrl", "/app/executions/" + executionId).containsEntry("movedLabelKey", null)
				.containsEntry("skippedLabelKey", null);
	}

	@Test
	void cancelShouldRequestCancellationWhenTheExecutionIsStillRunning() {
		UUID publicId = UUID.randomUUID();

		when(executionQueryService.internalId(publicId)).thenReturn(5L);
		when(executionQueue.requestCancel(5L)).thenReturn(true);
		when(executionQueue.isCancelRequested(5L)).thenReturn(true);

		Map<String, Boolean> requested = controller.cancel(publicId);

		Assertions.assertThat(requested).isEqualTo(Map.of("requested", true));
		Assertions.assertThat(executionCancellationService.isCancelled(5L)).isTrue();
	}

	/**
	 * An execution that already finished has no in-memory flag left, so the JS gets
	 * "requested": false and treats it as a no-op instead of an error.
	 */
	@Test
	void cancelShouldReportNothingRequestedWhenTheExecutionIsNoLongerRunning() {
		UUID publicId = UUID.randomUUID();

		when(executionQueryService.internalId(publicId)).thenReturn(99L);
		when(executionQueue.requestCancel(99L)).thenReturn(false);

		Assertions.assertThat(controller.cancel(publicId)).isEqualTo(Map.of("requested", false));
	}
}