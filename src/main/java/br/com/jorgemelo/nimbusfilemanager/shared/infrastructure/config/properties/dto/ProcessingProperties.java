package br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.config.properties.dto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;

import br.com.jorgemelo.nimbusfilemanager.shared.application.ProcessingCapacity;

/**
 * Configuration for the central processing coordination infrastructure
 * ({@code br.com.jorgemelo.nimbusfilemanager.processing}). Standalone
 * {@link ConfigurationProperties} (prefix
 * {@code nimbus-file-manager.processing}) so it never touches the
 * {@link NimbusFileManagerProperties} record's constructor.
 *
 * <p>
 * All values are optional. An unset value falls back to a default: the pool
 * and the CPU-bound ffmpeg limits are sized to the machine by
 * {@link ProcessingCapacity}, the rest are the constants below. An
 * out-of-range value uses the nearest bound and logs a WARN, rather than
 * failing startup. External-process limits are
 * intentionally per-tool so ffmpeg-for-photo-hash and ffprobe-for-video can be
 * throttled independently; a future heavy category (e.g. H.265 transcode) would
 * add its own limit here without disturbing these.
 */
@ConfigurationProperties(prefix = "nimbus-file-manager.processing")
public record ProcessingProperties(Integer workers, Integer queueCapacity, Integer ffmpegPhotoHashLimit,
		Integer ffmpegVideoFrameLimit, Integer ffprobeVideoLimit, Integer ffmpegTranscodeLimit) {

	private static final Logger log = LoggerFactory.getLogger(ProcessingProperties.class);
	private static final int PROCESSORS = Runtime.getRuntime().availableProcessors();

	public static final int MIN_WORKERS = 1;
	public static final int MAX_WORKERS = 64;

	public static final int DEFAULT_QUEUE_CAPACITY = 64;
	public static final int MIN_QUEUE_CAPACITY = 1;
	public static final int MAX_QUEUE_CAPACITY = 100_000;

	public static final int DEFAULT_FFPROBE_VIDEO_LIMIT = 2;
	public static final int DEFAULT_FFMPEG_TRANSCODE_LIMIT = 1;
	public static final int MIN_EXTERNAL_LIMIT = 1;
	public static final int MAX_EXTERNAL_LIMIT = 32;

	public int workersOrDefault() {
		return normalize("workers", workers, ProcessingCapacity.workers(PROCESSORS), MIN_WORKERS, MAX_WORKERS);
	}

	public int queueCapacityOrDefault() {
		return normalize("queueCapacity", queueCapacity, DEFAULT_QUEUE_CAPACITY, MIN_QUEUE_CAPACITY,
				MAX_QUEUE_CAPACITY);
	}

	public int ffmpegPhotoHashLimitOrDefault() {
		return normalize("ffmpegPhotoHashLimit", ffmpegPhotoHashLimit,
				ProcessingCapacity.ffmpegPhotoHashLimit(PROCESSORS), MIN_EXTERNAL_LIMIT, MAX_EXTERNAL_LIMIT);
	}

	public int ffmpegVideoFrameLimitOrDefault() {
		return normalize("ffmpegVideoFrameLimit", ffmpegVideoFrameLimit,
				ProcessingCapacity.ffmpegVideoFrameLimit(PROCESSORS), MIN_EXTERNAL_LIMIT, MAX_EXTERNAL_LIMIT);
	}

	public int ffprobeVideoLimitOrDefault() {
		return normalize("ffprobeVideoLimit", ffprobeVideoLimit, DEFAULT_FFPROBE_VIDEO_LIMIT, MIN_EXTERNAL_LIMIT,
				MAX_EXTERNAL_LIMIT);
	}

	/**
	 * Kept far lower than the other limits (see
	 * {@link #DEFAULT_FFMPEG_TRANSCODE_LIMIT}): an H.265 encode already saturates
	 * every core on its own, so running several at once finishes none of them
	 * sooner and only makes the rest of the application crawl.
	 */
	public int ffmpegTranscodeLimitOrDefault() {
		return normalize("ffmpegTranscodeLimit", ffmpegTranscodeLimit, DEFAULT_FFMPEG_TRANSCODE_LIMIT,
				MIN_EXTERNAL_LIMIT, MAX_EXTERNAL_LIMIT);
	}

	private static int normalize(String name, Integer value, int fallback, int min, int max) {
		if (value == null) {
			return fallback;
		}

		if (value < min) {
			log.warn("nimbus-file-manager.processing.{}={} is below the minimum {}; using {}.", name, value, min, min);

			return min;
		}

		if (value > max) {
			log.warn("nimbus-file-manager.processing.{}={} is above the maximum {}; using {}.", name, value, max, max);

			return max;
		}

		return value;
	}
}