package br.com.jorgemelo.nimbusfilemanager.duplicate.application.fingerprint;

import java.util.function.Supplier;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.BatchCounts;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.DrainResult;

/**
 * What one drain has written so far, and the one door its writes go through.
 *
 * <p>
 * Groups of photos finish on the pool's threads, each one writing what it
 * computed as soon as it is done, so the writes arrive from several threads at
 * once. They are let through one at a time. A write is milliseconds against the
 * seconds of ffmpeg that produced it, so nothing is lost by queueing them, and
 * running them side by side would gain nothing but transactions that forget
 * relations between files of different groups and wait on each other's locks.
 * One at a time also keeps the progress the listener hears going only forward.
 *
 * <p>
 * A write the taking refuses stops every write after it: the run has been
 * replaced, and whatever it still computes is no longer its to store.
 */
final class DrainTally {

	private final ProgressListener progress;
	private long processed;
	private long failed;
	private volatile boolean refused;

	DrainTally(ProgressListener progress) {
		this.progress = progress;
	}

	/**
	 * Runs {@code write} unless an earlier one was refused, and adds what it wrote
	 * to the tally. A write answering {@code null} is a refusal.
	 *
	 * @return whether the write went through
	 */
	synchronized boolean write(Supplier<BatchCounts> write) {
		if (refused) {
			return false;
		}

		BatchCounts counts = write.get();

		if (counts == null) {
			refused = true;

			return false;
		}

		processed += counts.done();
		failed += counts.failed();
		progress.onProgress(processed, failed);

		return true;
	}

	/**
	 * Progress that is not a write yet: a chunk part way through computing. It
	 * goes through the same lock, so it cannot interleave with a write's report.
	 */
	synchronized void progressAt(long processedSoFar, long failedSoFar) {
		progress.onProgress(processedSoFar, failedSoFar);
	}

	boolean refused() {
		return refused;
	}

	synchronized DrainResult result() {
		return new DrainResult(processed, failed);
	}
}