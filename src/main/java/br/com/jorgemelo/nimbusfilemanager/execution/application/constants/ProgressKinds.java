package br.com.jorgemelo.nimbusfilemanager.execution.application.constants;

/**
 * The kinds of run the progress screen follows, as they travel in its URL. The
 * screens that start a run name the kind; the progress screen reads it to
 * decide where it leads and which counters it shows.
 */
public final class ProgressKinds {

	public static final String INVENTORY = "inventory";
	public static final String ORGANIZATION_PREVIEW = "organization-preview";
	public static final String ORGANIZATION_EXECUTE = "organization-execute";

	private ProgressKinds() {
	}
}