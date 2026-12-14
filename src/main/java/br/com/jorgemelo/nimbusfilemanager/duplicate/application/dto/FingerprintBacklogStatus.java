package br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto;

import br.com.jorgemelo.nimbusfilemanager.shared.util.ProgressMath;

/**
 * Live progress of a visual fingerprint backlog (photo or video), derived from
 * the DB counts. {@code failed} counts only items that exhausted their attempts
 * (they no longer block the screen); items still being retried count as
 * {@code pending}. The matching similarity tab is blocked while
 * {@link #blocking()} (pending &gt; 0) and unblocks once pending reaches 0,
 * even if there are failures.
 *
 * @param failed exhausted items whose reason is an error
 * @param leftOut exhausted items the comparison leaves out for a known limit,
 * which is not an error (a clip too short to compare)
 * @param retryable the exhausted items a manual retry returns to the queue - a
 * terminal reason stays whatever is pressed, so the button is offered only for
 * these
 */
public record FingerprintBacklogStatus(long pending, long done, long failed, long leftOut, long retryable) {

	public long total() {
		return pending + done + failed + leftOut;
	}

	public boolean blocking() {
		return pending > 0;
	}

	/** 0-100 completion, counting done, failed and left out as settled. */
	public double percent() {
		long total = total();

		return total == 0 ? 100 : ProgressMath.percent(done + failed + leftOut, total);
	}
}