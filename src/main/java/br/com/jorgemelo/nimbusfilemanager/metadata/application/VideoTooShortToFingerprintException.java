package br.com.jorgemelo.nimbusfilemanager.metadata.application;

/**
 * A video that shows fewer frames than a fingerprint compares. Nothing is wrong
 * with the file: a clip of a few frames simply has too little picture for a
 * visual comparison to mean anything. Still terminal, like every refusal of
 * its parent, because no later attempt will find frames the file does not have.
 */
public class VideoTooShortToFingerprintException extends UnsupportedVideoFingerprintException {

	private static final long serialVersionUID = 1L;

	public VideoTooShortToFingerprintException(String message) {
		super(message);
	}
}