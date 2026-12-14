package br.com.jorgemelo.nimbusfilemanager.metadata.application;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import br.com.jorgemelo.nimbusfilemanager.metadata.application.constants.MetadataConstants;
import br.com.jorgemelo.nimbusfilemanager.metadata.application.dto.VideoFrameFingerprint;
import br.com.jorgemelo.nimbusfilemanager.metadata.application.dto.VideoFrameSamplingPlan;
import br.com.jorgemelo.nimbusfilemanager.metadata.application.dto.VideoPerceptualFingerprint;
import br.com.jorgemelo.nimbusfilemanager.metadata.application.dto.VideoPicture;
import br.com.jorgemelo.nimbusfilemanager.metadata.infrastructure.FfmpegVideoFrameProcessRunner;
import br.com.jorgemelo.nimbusfilemanager.metadata.infrastructure.FfmpegVideoFrameRunner;
import br.com.jorgemelo.nimbusfilemanager.processing.application.ExternalToolGate;
import br.com.jorgemelo.nimbusfilemanager.settings.application.ExternalToolPaths;
import br.com.jorgemelo.nimbusfilemanager.shared.application.CoverageGenerated;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExternalToolCategory;
import br.com.jorgemelo.nimbusfilemanager.telemetry.application.ProcessingMetrics;

/**
 * Computes a video's multi-frame perceptual fingerprint: a single ffmpeg pass
 * samples {@code frameCount} frames at deterministic relative positions, and
 * each frame is turned into the same 256-bit pHash + 32x32 luminance sample as
 * a photo via {@link PerceptualHashCodec}. The math is shared, only the frame
 * selection is video-specific. {@code frameCount} is supplied by the algorithm
 * (part of its identity), never a runtime setting, so a stored fingerprint's
 * frame alignment can never drift under it.
 */
@Service
public class VideoPerceptualHashService {

	/** The plan a single-frame video ends up with: one sample, at the start. */
	private static final VideoFrameSamplingPlan SINGLE_FRAME = new VideoFrameSamplingPlan(List.of(0L));

	private final ExternalToolPaths externalToolPaths;
	private final VideoFrameSampler videoFrameSampler;
	private final FfmpegVideoFrameRunner ffmpegRunner;
	private final PhotoPerceptualHashService photoPerceptualHashService;
	private final VideoPictureEndProbe videoPictureEndProbe;

	@Autowired
	@CoverageGenerated("Spring wiring: forwards to the constructor every test builds directly")
	public VideoPerceptualHashService(ExternalToolPaths externalToolPaths, VideoFrameSampler videoFrameSampler,
			ExternalToolGate externalToolGate, FfmpegVideoFrameProcessRunner processRunner,
			PhotoPerceptualHashService photoPerceptualHashService, VideoPictureEndProbe videoPictureEndProbe) {
		this(externalToolPaths, videoFrameSampler,
				(ffmpegPath, file, plan, metrics) -> externalToolGate.run(ExternalToolCategory.FFMPEG_VIDEO_FRAME,
						metrics, () -> processRunner.run(ffmpegPath, file, plan)),
				photoPerceptualHashService, videoPictureEndProbe);
	}

	VideoPerceptualHashService(ExternalToolPaths externalToolPaths, VideoFrameSampler videoFrameSampler,
			FfmpegVideoFrameRunner ffmpegRunner, PhotoPerceptualHashService photoPerceptualHashService,
			VideoPictureEndProbe videoPictureEndProbe) {
		this.externalToolPaths = externalToolPaths;
		this.videoFrameSampler = videoFrameSampler;
		this.ffmpegRunner = ffmpegRunner;
		this.photoPerceptualHashService = photoPerceptualHashService;
		this.videoPictureEndProbe = videoPictureEndProbe;
	}

	public VideoPerceptualFingerprint compute(Path file, Double durationSeconds, int frameCount,
			ProcessingMetrics metrics) {
		FileValidationUtils.validateFile(file);

		if (durationSeconds == null || !Double.isFinite(durationSeconds) || durationSeconds <= 0) {
			throw new UnsupportedVideoFingerprintException(
					"Video has no usable duration to sample frames from: " + file);
		}

		VideoFrameSamplingPlan plan = videoFrameSampler.plan(durationSeconds, frameCount);

		byte[] frames = sample(file, plan, metrics);
		OptionalInt shownFrames = OptionalInt.empty();

		// Some frames but not all: the plan reached past the last frame. The duration
		// it was drawn over is the catalog's, and a phone clip's picture often stops
		// before that - cut by an edit list, or outlasted by its sound - so the tail
		// of the plan lands on nothing. Planned again over the picture alone, every
		// position has a frame. Only the files that come back short pay the probe.
		if (frames.length > 0 && frames.length < plan.frameCount() * MetadataConstants.SAMPLE_BYTES) {
			Optional<VideoPicture> picture = videoPictureEndProbe.picture(file, metrics);

			shownFrames = picture.map(found -> OptionalInt.of(found.shownFrames())).orElse(OptionalInt.empty());

			if (picture.isPresent() && picture.get().end() < durationSeconds) {
				plan = videoFrameSampler.plan(picture.get().end(), frameCount);
				frames = sample(file, plan, metrics);
			}
		}

		// A video of a single frame - the clip a phone keeps beside a photo, or a
		// recording stopped the instant it started - has nothing at the sampled
		// timestamps, so sampling comes back empty. Its one frame is still a picture,
		// and hashing it is what the photos do.
		if (frames.length == 0) {
			frames = firstFrame(file, metrics);
			plan = SINGLE_FRAME;
		}

		// Only the size is checked here: an empty result already went through the
		// fallback above, which either produced a frame or refused the file.
		if (frames.length % MetadataConstants.SAMPLE_BYTES != 0) {
			throw new UnsupportedVideoFingerprintException("FFmpeg returned frames of unexpected size for video: "
					+ file + " (got " + frames.length + " bytes)");
		}

		// All of the planned frames or none of them. Each position is now sampled by
		// a process of its own, so one of them coming back empty - a seek past a
		// broken tail, a position the container cannot answer for - leaves a set that
		// is shorter but perfectly well formed, and nothing downstream could tell it
		// from a fingerprint of a shorter video. A fingerprint missing a frame is not
		// a smaller fingerprint; it is a different one, and it must not be stored as
		// if it were whole.
		if (frames.length / MetadataConstants.SAMPLE_BYTES != plan.frameCount()) {
			// Every frame the file has came back, and there are fewer than the plan asks
			// for: not a sampling that failed, but a clip too short to compare. Told
			// apart so the person reads that, rather than an error to chase.
			if (shownFrames.isPresent() && shownFrames.getAsInt() < plan.frameCount()) {
				throw new VideoTooShortToFingerprintException("Video shows " + shownFrames.getAsInt()
						+ " frames, fewer than the " + plan.frameCount() + " a fingerprint compares: " + file);
			}

			throw new UnsupportedVideoFingerprintException("Sampling produced "
					+ frames.length / MetadataConstants.SAMPLE_BYTES + " of the " + plan.frameCount()
					+ " frames planned for video: " + file);
		}

		return new VideoPerceptualFingerprint(toFrameFingerprints(frames, plan));
	}

	/**
	 * The opening frame, read the way a photo is: no timestamp selection, because a
	 * one-frame video holds nothing at the positions a plan asks for. Reusing the
	 * photo service is the point - "treat it as an image" is exactly what this
	 * fallback means, and that path is already wired and tested.
	 */
	private byte[] firstFrame(Path file, ProcessingMetrics metrics) {
		try {
			return photoPerceptualHashService.compute(file, metrics).luminance();
		} catch (RuntimeException failure) {
			// Kept as a video failure on purpose: the reason recorded for a video has to
			// read as one, and the photo path speaks about pixels and images.
			throw new UnsupportedVideoFingerprintException(
					"Video holds a single frame that could not be decoded: " + file + ". " + failure.getMessage());
		}
	}

	private byte[] sample(Path file, VideoFrameSamplingPlan plan, ProcessingMetrics metrics) {
		try {
			return ffmpegRunner.run(ffmpegPath(), file, plan, metrics);
		} catch (ExternalToolNotRunnableException exception) {
			// Rethrown whole: wrapping it below would bury the one distinction that
			// matters, and the caller would go on to blame the file for a tool that
			// never ran.
			throw exception;
		} catch (InterruptedException exception) {
			// The flag goes back on before the stack unwinds: a sampling interrupted
			// because the run is being cancelled must not read as one that merely failed.
			Thread.currentThread().interrupt();

			throw samplingFailure(file, exception);
		} catch (IOException | RuntimeException exception) {
			// The tool-not-runnable case was rethrown whole above; everything else is
			// named with the file it was sampling, which is the only thing that makes the
			// failure legible afterwards.
			throw samplingFailure(file, exception);
		}
	}

	private IllegalStateException samplingFailure(Path file, Exception cause) {
		return new IllegalStateException(
				"Could not run ffmpeg to sample video frames for file: " + file + ". " + cause.getMessage(), cause);
	}

	private List<VideoFrameFingerprint> toFrameFingerprints(byte[] frames, VideoFrameSamplingPlan plan) {
		int available = frames.length / MetadataConstants.SAMPLE_BYTES;

		int count = Math.min(available, plan.frameCount());

		List<VideoFrameFingerprint> fingerprints = new ArrayList<>(count);

		for (int index = 0; index < count; index++) {
			int start = index * MetadataConstants.SAMPLE_BYTES;

			byte[] sample = Arrays.copyOfRange(frames, start, start + MetadataConstants.SAMPLE_BYTES);

			fingerprints.add(new VideoFrameFingerprint(index, plan.positionsMs().get(index),
					PerceptualHashCodec.hash256(sample), sample));
		}

		return fingerprints;
	}

	private String ffmpegPath() {
		return externalToolPaths.ffmpeg();
	}
}