package br.com.jorgemelo.nimbusfilemanager.metadata.application;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.jorgemelo.nimbusfilemanager.metadata.application.dto.FfprobeResult;
import br.com.jorgemelo.nimbusfilemanager.metadata.application.dto.VideoPicture;
import br.com.jorgemelo.nimbusfilemanager.metadata.infrastructure.FfprobeProcessRunner;
import br.com.jorgemelo.nimbusfilemanager.processing.application.ExternalToolGate;
import br.com.jorgemelo.nimbusfilemanager.settings.application.ExternalToolPaths;
import br.com.jorgemelo.nimbusfilemanager.shared.application.CoverageGenerated;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExternalToolCategory;
import br.com.jorgemelo.nimbusfilemanager.telemetry.application.ProcessingMetrics;
import lombok.extern.slf4j.Slf4j;

/**
 * Where the picture of a video really ends, which is not always where its
 * declared duration says. A phone clip trimmed by an edit list keeps the cut
 * frames in the file, marked to be discarded, and the stream's duration still
 * counts them; a container whose sound runs past the last frame reports the
 * sound's length. A seek into either tail finds no frame. The last packet not
 * marked for discard is the last frame anyone will see.
 *
 * <p>
 * The same packets also say how many frames are shown at all, which is what
 * tells a clip too short to sample from a sampling that went wrong.
 */
@Slf4j
@Service
public class VideoPictureEndProbe {

	private final ObjectMapper objectMapper;
	private final ExternalToolPaths externalToolPaths;
	private final FfprobeRunner ffprobeRunner;

	@Autowired
	@CoverageGenerated("Spring wiring: forwards to the constructor every test builds directly")
	public VideoPictureEndProbe(ObjectMapper objectMapper, ExternalToolPaths externalToolPaths,
			ExternalToolGate externalToolGate, FfprobeProcessRunner processRunner) {
		this(objectMapper, externalToolPaths, (ffprobePath, file, metrics) -> externalToolGate
				.run(ExternalToolCategory.FFPROBE_VIDEO, metrics, () -> processRunner.videoPackets(ffprobePath, file)));
	}

	VideoPictureEndProbe(ObjectMapper objectMapper, ExternalToolPaths externalToolPaths, FfprobeRunner ffprobeRunner) {
		this.objectMapper = objectMapper;
		this.externalToolPaths = externalToolPaths;
		this.ffprobeRunner = ffprobeRunner;
	}

	/**
	 * Where the last shown frame ends and how many frames are shown. Empty when
	 * ffprobe cannot answer: the caller keeps the plan it had, and the short
	 * sampling that brought it here is reported as it was.
	 */
	public Optional<VideoPicture> picture(Path file, ProcessingMetrics metrics) {
		FfprobeResult result;

		try {
			result = ffprobeRunner.run(externalToolPaths.ffprobe(), file, metrics);
		} catch (ExternalToolNotRunnableException exception) {
			// A tool that never ran says nothing about the file, and must not end up
			// recorded against it.
			throw exception;
		} catch (InterruptedException _) {
			Thread.currentThread().interrupt();

			return Optional.empty();
		} catch (IOException | RuntimeException exception) {
			log.warn("Could not list the video packets of file: {}", file, exception);

			return Optional.empty();
		}

		if (!result.finished() || result.exitCode() != 0) {
			log.warn("ffprobe could not list the video packets of file: {}. Exit code: {}", file, result.exitCode());

			return Optional.empty();
		}

		try {
			return shownPicture(objectMapper.readTree(result.output()));
		} catch (JsonProcessingException exception) {
			log.warn("Could not read the video packets of file: {}", file, exception);

			return Optional.empty();
		}
	}

	private static Optional<VideoPicture> shownPicture(JsonNode root) {
		double end = 0;
		int shown = 0;

		for (JsonNode packet : root.path("packets")) {
			double start = packet.path("pts_time").asDouble(Double.NaN);

			if (!packet.path("flags").asText().contains("D") && Double.isFinite(start)) {
				end = Math.max(end, start + packet.path("duration_time").asDouble(0));
				shown++;
			}
		}

		return end > 0 ? Optional.of(new VideoPicture(end, shown)) : Optional.empty();
	}
}