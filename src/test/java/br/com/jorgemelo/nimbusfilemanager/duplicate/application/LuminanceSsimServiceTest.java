package br.com.jorgemelo.nimbusfilemanager.duplicate.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

class LuminanceSsimServiceTest {

	private final LuminanceSsimService service = new LuminanceSsimService();

	@Test
	void identicalSamplesAreOneHundredPercent() {
		byte[] sample = filled(120);

		assertThat(service.similarityPercent(sample, sample.clone())).isEqualTo(100);
	}

	@Test
	void veryDifferentSamplesAreNotReportedAsIdentical() {
		assertThat(service.similarityPercent(filled(0), filled(255))).isLessThan(10);
	}

	@Test
	void smallLuminanceChangeRemainsHighlySimilar() {
		assertThat(service.similarityPercent(filled(120), filled(125))).isGreaterThanOrEqualTo(95);
	}

	/**
	 * The samples come from ffmpeg: comparing anything other than a 32x32 sample
	 * would answer a similarity nobody could trust.
	 */
	@Test
	void samplesOfTheWrongSizeAreRefused() {
		byte[] sample = filled(120);

		assertThatThrownBy(() -> service.similarityPercent(sample, new byte[3]))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.similarityPercent(null, sample)).isInstanceOf(IllegalArgumentException.class);
	}

	/**
	 * Two product shots on white: the backdrop makes them nearly the same photo to
	 * the plain score, and without it only the objects - which share nothing -
	 * decide.
	 */
	@Test
	void aSharedFlatBackdropNoLongerDecidesWhenLeftOut() {
		byte[] first = onWhite(true);
		byte[] second = onWhite(false);

		assertThat(service.similarityPercent(first, second)).isGreaterThanOrEqualTo(90);
		assertThat(service.contentSimilarityPercent(first, second)).isLessThan(10);
	}

	/** The same object on the same backdrop is still the same picture. */
	@Test
	void theSameObjectOnTheSameBackdropStaysIdentical() {
		byte[] sample = onWhite(true);

		assertThat(service.contentSimilarityPercent(sample, sample.clone())).isEqualTo(100);
	}

	/**
	 * Samples flat everywhere have nothing but their tone to compare, and get the
	 * plain score rather than no answer.
	 */
	@Test
	void samplesFlatEverywhereGetThePlainScore() {
		assertThat(service.contentSimilarityPercent(filled(120), filled(125)))
				.isEqualTo(service.similarityPercent(filled(120), filled(125)));
	}

	/**
	 * A window flat in one sample and busy in the other is a real difference and
	 * keeps counting: an object against an empty backdrop is not the same photo.
	 */
	@Test
	void aWindowBusyInOnlyOneSampleStillCounts() {
		assertThat(service.contentSimilarityPercent(onWhite(true), filled(240))).isLessThan(10);
	}

	@Test
	void theContentScoreRefusesSamplesOfTheWrongSize() {
		assertThatThrownBy(() -> service.contentSimilarityPercent(filled(120), new byte[3]))
				.isInstanceOf(IllegalArgumentException.class);
	}

	/**
	 * A white sample with one busy window: stripes along the columns or along the
	 * rows, which have the same tone and no structure in common.
	 */
	private byte[] onWhite(boolean vertical) {
		byte[] sample = filled(240);

		for (int row = 8; row < 16; row++) {
			for (int column = 8; column < 16; column++) {
				int stripe = vertical ? column : row;

				sample[row * 32 + column] = (byte) (stripe % 2 == 0 ? 0 : 255);
			}
		}

		return sample;
	}

	private byte[] filled(int value) {
		byte[] sample = new byte[1024];

		Arrays.fill(sample, (byte) value);

		return sample;
	}
}