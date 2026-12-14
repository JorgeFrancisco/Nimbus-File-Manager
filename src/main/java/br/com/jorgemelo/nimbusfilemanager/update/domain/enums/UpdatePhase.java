package br.com.jorgemelo.nimbusfilemanager.update.domain.enums;

/**
 * Where an update install is, for the screen to show something other than a
 * frozen page.
 *
 * <p>
 * The download is the long step - about a minute on a normal connection - and
 * inside the request that asked for it the browser would wait with nothing on
 * screen, the page only coming back when it was already over. These phases
 * exist so that wait is visible.
 */
public enum UpdatePhase {

	/** Nothing running. */
	IDLE,
	/** Fetching the installer. */
	DOWNLOADING,
	/** Comparing what arrived against the published checksum. */
	VERIFYING,
	/** The installer was started and this run is about to end. */
	STARTING,
	/** It stopped before installing; the reason is reported separately. */
	FAILED
}