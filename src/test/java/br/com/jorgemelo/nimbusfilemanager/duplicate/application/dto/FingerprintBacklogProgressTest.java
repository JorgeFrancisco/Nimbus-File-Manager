package br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

class FingerprintBacklogProgressTest {

	/** Retry is offered only when a retry would change something. */
	@Test
	void offersARetryOnlyForRetryableFailures() {
		Assertions.assertThat(progress(new FingerprintBacklogStatus(0, 8, 2, 0, 2)).canRetry()).isTrue();
		Assertions.assertThat(progress(new FingerprintBacklogStatus(0, 8, 2, 0, 0)).canRetry()).isFalse();
	}

	/** The backlog is finished once nothing is pending, failures or not. */
	@Test
	void isFinishedOnceNothingIsPending() {
		Assertions.assertThat(progress(new FingerprintBacklogStatus(0, 8, 2, 0, 2)).finished()).isTrue();
		Assertions.assertThat(progress(new FingerprintBacklogStatus(1, 8, 0, 0, 0)).finished()).isFalse();
	}

	private static FingerprintBacklogProgress progress(FingerprintBacklogStatus status) {
		return FingerprintBacklogProgress.of(status, null, null, false, null);
	}
}