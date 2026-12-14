package br.com.jorgemelo.nimbusfilemanager.shared.util;

import java.util.Locale;

/**
 * How a media duration reads on every screen: minutes and seconds, with the
 * hours in front only when there are any.
 */
public final class DurationFormatter {

	private static final int SECONDS_PER_MINUTE = 60;
	private static final int SECONDS_PER_HOUR = 3_600;

	private DurationFormatter() {
		throw new UnsupportedOperationException("Utility class cannot be instantiated");
	}

	/** The duration as a clock reading, or {@code null} when it is unknown. */
	public static String format(Double durationSeconds) {
		if (durationSeconds == null) {
			return null;
		}

		long total = Math.max(0, Math.round(durationSeconds));

		long hours = total / SECONDS_PER_HOUR;
		long minutes = total % SECONDS_PER_HOUR / SECONDS_PER_MINUTE;
		long seconds = total % SECONDS_PER_MINUTE;

		return hours > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
				: String.format(Locale.ROOT, "%d:%02d", minutes, seconds);
	}
}