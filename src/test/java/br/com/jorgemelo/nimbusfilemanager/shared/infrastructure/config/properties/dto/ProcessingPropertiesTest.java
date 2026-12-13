package br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.config.properties.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import br.com.jorgemelo.nimbusfilemanager.shared.application.ProcessingCapacity;

class ProcessingPropertiesTest {

	@Test
	void usesDocumentedDefaultsWhenUnset() {
		ProcessingProperties properties = new ProcessingProperties(null, null, null, null, null, null);

		int processors = Runtime.getRuntime().availableProcessors();

		assertThat(properties.workersOrDefault()).isEqualTo(ProcessingCapacity.workers(processors));
		assertThat(properties.queueCapacityOrDefault()).isEqualTo(ProcessingProperties.DEFAULT_QUEUE_CAPACITY);
		assertThat(properties.ffmpegPhotoHashLimitOrDefault())
				.isEqualTo(ProcessingCapacity.ffmpegPhotoHashLimit(processors));
		assertThat(properties.ffmpegVideoFrameLimitOrDefault())
				.isEqualTo(ProcessingCapacity.ffmpegVideoFrameLimit(processors));
		assertThat(properties.ffprobeVideoLimitOrDefault()).isEqualTo(ProcessingProperties.DEFAULT_FFPROBE_VIDEO_LIMIT);
		assertThat(properties.ffmpegTranscodeLimitOrDefault())
				.isEqualTo(ProcessingProperties.DEFAULT_FFMPEG_TRANSCODE_LIMIT);
	}

	/**
	 * application.properties leaves the sized values empty when the environment
	 * does not set them, and empty has to reach the record as unset - not as an
	 * error, and not as zero clamped up to the minimum.
	 */
	@Test
	void anEmptyValueIsUnsetAndSizedToTheMachine() {
		Binder binder = new Binder(new MapConfigurationPropertySource(
				Map.of("nimbus-file-manager.processing.workers", "",
						"nimbus-file-manager.processing.ffmpeg-photo-hash-limit", "12")));

		ProcessingProperties properties = binder
				.bind("nimbus-file-manager.processing", ProcessingProperties.class).get();

		assertThat(properties.workers()).isNull();
		assertThat(properties.ffmpegPhotoHashLimitOrDefault()).isEqualTo(12);
	}

	@Test
	void clampsValuesBelowTheMinimum() {
		ProcessingProperties properties = new ProcessingProperties(0, 0, 0, 0, 0, 0);

		assertThat(properties.workersOrDefault()).isEqualTo(ProcessingProperties.MIN_WORKERS);
		assertThat(properties.queueCapacityOrDefault()).isEqualTo(ProcessingProperties.MIN_QUEUE_CAPACITY);
		assertThat(properties.ffmpegPhotoHashLimitOrDefault()).isEqualTo(ProcessingProperties.MIN_EXTERNAL_LIMIT);
		assertThat(properties.ffmpegVideoFrameLimitOrDefault()).isEqualTo(ProcessingProperties.MIN_EXTERNAL_LIMIT);
		assertThat(properties.ffprobeVideoLimitOrDefault()).isEqualTo(ProcessingProperties.MIN_EXTERNAL_LIMIT);
		assertThat(properties.ffmpegTranscodeLimitOrDefault()).isEqualTo(ProcessingProperties.MIN_EXTERNAL_LIMIT);
	}

	@Test
	void clampsValuesAboveTheMaximum() {
		ProcessingProperties properties = new ProcessingProperties(10_000, 10_000_000, 999, 999, 999, 999);

		assertThat(properties.workersOrDefault()).isEqualTo(ProcessingProperties.MAX_WORKERS);
		assertThat(properties.queueCapacityOrDefault()).isEqualTo(ProcessingProperties.MAX_QUEUE_CAPACITY);
		assertThat(properties.ffmpegPhotoHashLimitOrDefault()).isEqualTo(ProcessingProperties.MAX_EXTERNAL_LIMIT);
		assertThat(properties.ffmpegVideoFrameLimitOrDefault()).isEqualTo(ProcessingProperties.MAX_EXTERNAL_LIMIT);
		assertThat(properties.ffprobeVideoLimitOrDefault()).isEqualTo(ProcessingProperties.MAX_EXTERNAL_LIMIT);
		assertThat(properties.ffmpegTranscodeLimitOrDefault()).isEqualTo(ProcessingProperties.MAX_EXTERNAL_LIMIT);
	}
}