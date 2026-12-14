package br.com.jorgemelo.nimbusfilemanager.shared.util;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

class DurationFormatterTest {

	@Test
	void readsMinutesAndSecondsAndAddsTheHoursOnlyWhenThereAreAny() {
		Assertions.assertThat(DurationFormatter.format(65.4)).isEqualTo("1:05");
		Assertions.assertThat(DurationFormatter.format(3_599.6)).isEqualTo("1:00:00");
		Assertions.assertThat(DurationFormatter.format(3_725.0)).isEqualTo("1:02:05");
	}

	@Test
	void anUnknownDurationHasNoReadingAndANegativeOneReadsAsZero() {
		Assertions.assertThat(DurationFormatter.format(null)).isNull();
		Assertions.assertThat(DurationFormatter.format(-3.0)).isEqualTo("0:00");
	}
}