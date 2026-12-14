package br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

class DuplicateDeletionResultTest {

	/** Only a deletion that ran and left no error counts as a success. */
	@Test
	void succeedsOnlyWhenItRanAndLeftNoError() {
		Assertions.assertThat(new DuplicateDeletionResult(true, 3, 3, 0, 0, null, null).succeeded()).isTrue();
		Assertions.assertThat(new DuplicateDeletionResult(true, 3, 2, 0, 1, null, null).succeeded()).isFalse();
		Assertions.assertThat(new DuplicateDeletionResult(false, 0, 0, 0, 0, null, null).succeeded()).isFalse();
	}
}