package br.com.jorgemelo.nimbusfilemanager.shared.application;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionStatus;

/**
 * One tone per status for every screen, so the same run never reads as an
 * error on one and as information on another.
 */
class ExecutionStatusToneTest {

	@ParameterizedTest
	@CsvSource({ "FINISHED, ok", "FINISHED_WITH_ERRORS, warn", "INTERRUPTED, warn", "REJECTED, warn",
			"PENDING, info", "RUNNING, info", "CANCELLED, info", "ERROR, error" })
	void everyStatusHasOneTone(ExecutionStatus status, String tone) {
		Assertions.assertThat(new ExecutionLabels().statusTone(status)).isEqualTo(tone);
		Assertions.assertThat(new ExecutionLabels().statusTones()).containsEntry(status, tone);
	}

	@ParameterizedTest
	@CsvSource(value = { "ERROR, error", "FINISHED_WITH_ERRORS, error", "INTERRUPTED, error", "REJECTED, warn",
			"CANCELLED, ''", "FINISHED, ok", "RUNNING, ok", "PENDING, ok" })
	void theMessageOfARunReadsByHowItEnded(ExecutionStatus status, String tone) {
		Assertions.assertThat(new ExecutionLabels().messageTone(status)).isEqualTo(tone);
	}
}