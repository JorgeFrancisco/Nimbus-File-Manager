package br.com.jorgemelo.nimbusfilemanager.shared.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ProcessingCapacityTest {

	/**
	 * The machine the limits were measured on has eight logical processors, and
	 * on it the calculation gives back exactly what was measured there.
	 */
	@Test
	void theMachineTheLimitsWereMeasuredOnGetsWhatWasMeasured() {
		assertThat(ProcessingCapacity.workers(8)).isEqualTo(4);
		assertThat(ProcessingCapacity.ffmpegPhotoHashLimit(8)).isEqualTo(3);
		assertThat(ProcessingCapacity.ffmpegVideoFrameLimit(8)).isEqualTo(4);
	}

	/** A larger machine gets about half of itself, instead of a laptop's share. */
	@Test
	void aLargerMachineGrowsWithItsProcessors() {
		assertThat(ProcessingCapacity.workers(24)).isEqualTo(12);
		assertThat(ProcessingCapacity.ffmpegPhotoHashLimit(24)).isEqualTo(11);
		assertThat(ProcessingCapacity.ffmpegVideoFrameLimit(24)).isEqualTo(6);
	}

	/**
	 * A machine smaller than the anchor keeps the floors: a single processor still
	 * runs one photo process, and the pool keeps enough threads for every tool.
	 */
	@Test
	void aSmallMachineKeepsTheFloors() {
		assertThat(ProcessingCapacity.workers(1)).isEqualTo(4);
		assertThat(ProcessingCapacity.ffmpegPhotoHashLimit(1)).isEqualTo(1);
		assertThat(ProcessingCapacity.ffmpegPhotoHashLimit(4)).isEqualTo(1);
		assertThat(ProcessingCapacity.ffmpegVideoFrameLimit(1)).isEqualTo(4);
	}

	/** The pool always has a thread for every photo process the limit allows. */
	@Test
	void thePoolIsNeverNarrowerThanThePhotoLimit() {
		for (int processors = 1; processors <= 256; processors++) {
			assertThat(ProcessingCapacity.workers(processors))
					.isGreaterThanOrEqualTo(ProcessingCapacity.ffmpegPhotoHashLimit(processors));
		}
	}
}