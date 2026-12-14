package br.com.jorgemelo.nimbusfilemanager.execution.application.constants;

/**
 * Page and preference keys that remember what the admin last asked the
 * execution history cleanup for, shared between the cleanup action and the
 * panel that shows the choices again.
 */
public final class ExecutionRetentionPreferences {

	public static final String PAGE_KEY = "execution-retention";
	public static final String TYPE_KEY = "type";
	public static final String DAYS_KEY = "days";
	public static final String KEEP_KEY = "keep";

	/** The days offered before anything was chosen. */
	public static final int DEFAULT_DAYS = 90;

	/** The executions kept before anything was chosen. */
	public static final int DEFAULT_KEEP = 50;

	private ExecutionRetentionPreferences() {
	}
}