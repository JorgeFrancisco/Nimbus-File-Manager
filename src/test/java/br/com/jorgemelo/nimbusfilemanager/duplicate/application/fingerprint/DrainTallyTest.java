package br.com.jorgemelo.nimbusfilemanager.duplicate.application.fingerprint;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.BatchCounts;

class DrainTallyTest {

	/** What each write reports is the running total, never the write alone. */
	@Test
	void eachWriteReportsTheRunningTotal() {
		List<String> heard = new ArrayList<>();

		DrainTally tally = new DrainTally((processed, failed) -> heard.add(processed + "/" + failed));

		tally.write(() -> new BatchCounts(20, 5));
		tally.write(() -> new BatchCounts(25, 0));

		assertThat(heard).containsExactly("20/5", "45/5");
		assertThat(tally.result().processed()).isEqualTo(45);
		assertThat(tally.result().failed()).isEqualTo(5);
	}

	/**
	 * A refused write means the run was replaced: nothing it computes afterwards
	 * is its to store, so later writes are not even attempted.
	 */
	@Test
	void aRefusedWriteStopsEveryWriteAfterIt() {
		AtomicInteger attempted = new AtomicInteger();

		DrainTally tally = new DrainTally((_, _) -> {
		});

		boolean first = tally.write(() -> {
			attempted.incrementAndGet();

			return null;
		});
		boolean second = tally.write(() -> {
			attempted.incrementAndGet();

			return new BatchCounts(25, 0);
		});

		assertThat(first).isFalse();
		assertThat(second).isFalse();
		assertThat(attempted).hasValue(1);
		assertThat(tally.refused()).isTrue();
		assertThat(tally.result().processed()).isZero();
	}

	/** Progress mid-chunk is passed on as given and is not added to the tally. */
	@Test
	void progressBeforeAWriteIsReportedButNotCounted() {
		List<Long> heard = new ArrayList<>();

		DrainTally tally = new DrainTally((processed, _) -> heard.add(processed));

		tally.progressAt(7, 0);

		assertThat(heard).containsExactly(7L);
		assertThat(tally.refused()).isFalse();
		assertThat(tally.result().processed()).isZero();
	}
}