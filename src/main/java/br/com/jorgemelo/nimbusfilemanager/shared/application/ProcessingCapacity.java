package br.com.jorgemelo.nimbusfilemanager.shared.application;

/**
 * How much parallel work this machine gets when nobody configured it, derived
 * from how many processors it has.
 *
 * <p>
 * The anchor is a measurement on the machine this application was first tuned
 * on, an i7-11390H with eight logical processors. The photo hash is CPU-bound,
 * and on a laptop sustained load on every core exhausts the chip's power
 * budget: over eighteen cold runs of 300 photos, four concurrent processes held
 * the machine at 92% CPU with the processor delivering 47% of its nominal
 * performance, and three held it at 79% delivering 53%. The higher clock paid
 * most of the difference back - about 9% more wall time for 11% less CPU per
 * photo - and that 9% is what kept the computer usable for anything else during
 * a pass that runs for hours.
 *
 * <p>
 * So each value below is a share of the processors, chosen to give back that
 * eight-processor machine exactly what was measured there, and to grow from it
 * on a larger one rather than stay at a number picked for a laptop: roughly
 * half the machine goes to the work, and half stays with whoever is using it.
 * The fixed numbers are floors, which is what a machine smaller than the anchor
 * still gets.
 */
public final class ProcessingCapacity {

	private static final int MIN_WORKERS = 4;
	private static final int MIN_FFMPEG_VIDEO_FRAME_LIMIT = 4;

	private ProcessingCapacity() {
	}

	/**
	 * Threads of the shared pool: half the processors. The pool's threads mostly
	 * wait on an external process, so this is what lets every process a tool limit
	 * allows actually have a thread waiting on it.
	 */
	public static int workers(int processors) {
		return Math.max(MIN_WORKERS, processors / 2);
	}

	/**
	 * Concurrent ffmpeg processes hashing photos: half the processors, less one.
	 * The one is the share that keeps the clock up on a machine whose cores all
	 * draw on the same power budget, and on eight processors it is the measured
	 * three.
	 */
	public static int ffmpegPhotoHashLimit(int processors) {
		return Math.max(1, processors / 2 - 1);
	}

	/**
	 * Concurrent ffmpeg processes sampling video frames: a quarter of the
	 * processors. Each one is a seek and a single decoded frame, which waits on the
	 * disk far more than a photo does, so going wider gains little - tripling the
	 * processes on a 24-core machine was measured to gain about 15%.
	 */
	public static int ffmpegVideoFrameLimit(int processors) {
		return Math.max(MIN_FFMPEG_VIDEO_FRAME_LIMIT, processors / 4);
	}
}