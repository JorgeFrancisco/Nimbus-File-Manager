package br.com.jorgemelo.nimbusfilemanager.quarantine.application.dto;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Three of the four outcomes are a zero, so which of them interrupts the user
 * with the reason is decided with the outcome, not read off the counter.
 */
class QuarantineCleanupResultTest {

	@Test
	void whatDidNothingSaysWhyAndWhatIsUnderWayDoesNot() {
		Assertions.assertThat(QuarantineCleanupResult.refused("no folder").showsOutcome()).isTrue();
		Assertions.assertThat(QuarantineCleanupResult.nothingToClear("none absent").showsOutcome()).isTrue();
		Assertions.assertThat(QuarantineCleanupResult.queued("queued").showsOutcome()).isFalse();
		Assertions.assertThat(QuarantineCleanupResult.cleared(2, "2 cleared").showsOutcome()).isFalse();
		Assertions.assertThat(QuarantineCleanupResult.cleared(0, "0 cleared").showsOutcome()).isTrue();
	}
}