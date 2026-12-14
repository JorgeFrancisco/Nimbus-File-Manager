package br.com.jorgemelo.nimbusfilemanager.metadata.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.offset;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.jorgemelo.nimbusfilemanager.metadata.application.dto.FfprobeResult;
import br.com.jorgemelo.nimbusfilemanager.metadata.application.dto.VideoPicture;
import br.com.jorgemelo.nimbusfilemanager.settings.application.ExternalToolPaths;
import br.com.jorgemelo.nimbusfilemanager.telemetry.application.ExecutionMetricsContext;
import br.com.jorgemelo.nimbusfilemanager.telemetry.application.ProcessingMetrics;

class VideoPictureEndProbeTest {

	private static final Path FILE = Path.of("clip.mp4");

	private final ProcessingMetrics metrics = new ExecutionMetricsContext().processing();

	@AfterEach
	void clearInterruptFlag() {
		Thread.interrupted();
	}

	/**
	 * The tail an edit list cut is still in the file, marked to be discarded; the
	 * picture ends where the last packet that is not marked does.
	 */
	@Test
	void thePictureEndsWithTheLastPacketNotMarkedForDiscard() {
		VideoPicture picture = answering("""
				{ "packets": [
				  { "pts_time": "1.099533", "duration_time": "0.033322", "flags": "K__" },
				  { "pts_time": "1.199489", "duration_time": "0.033322", "flags": "___" },
				  { "pts_time": "1.232811", "duration_time": "0.033322", "flags": "_D_" },
				  { "pts_time": "1.332767", "duration_time": "0.033322", "flags": "_D_" }
				] }""").picture(FILE, metrics).orElseThrow();

		assertThat(picture.end()).isCloseTo(1.232811, offset(1e-9));
		assertThat(picture.shownFrames()).as("the frames marked for discard are not shown").isEqualTo(2);
	}

	/** A packet with no timestamp places nothing, and is passed over. */
	@Test
	void aPacketWithNoTimestampIsPassedOver() {
		VideoPicture picture = answering("""
				{ "packets": [
				  { "pts_time": "0.500000", "duration_time": "0.500000", "flags": "K__" },
				  { "pts_time": "N/A", "duration_time": "0.033322", "flags": "___" }
				] }""").picture(FILE, metrics).orElseThrow();

		assertThat(picture).isEqualTo(new VideoPicture(1.0, 1));
	}

	@Test
	void aStreamWithNoShownPacketHasNoEnd() {
		assertThat(answering("""
				{ "packets": [ { "pts_time": "0.0", "duration_time": "0.0", "flags": "KD_" } ] }""")
				.picture(FILE, metrics)).isEmpty();
		assertThat(answering("{}").picture(FILE, metrics)).isEmpty();
	}

	@Test
	void anAnswerThatCannotBeReadHasNoEnd() {
		assertThat(answering("not json").picture(FILE, metrics)).isEmpty();
	}

	@Test
	void aProbeThatFailedOrNeverFinishedHasNoEnd() {
		assertThat(probe((_, _, _) -> new FfprobeResult(true, 1, "{}")).picture(FILE, metrics)).isEmpty();
		assertThat(probe((_, _, _) -> new FfprobeResult(false, -1, "{}")).picture(FILE, metrics)).isEmpty();
		assertThat(probe((_, _, _) -> {
			throw new IOException("broken pipe");
		}).picture(FILE, metrics)).isEmpty();
	}

	/** Stopped by a cancellation, the probe gives up and keeps the flag up. */
	@Test
	void anInterruptedProbeHasNoEndAndKeepsTheInterrupt() {
		Optional<VideoPicture> picture = probe((_, _, _) -> {
			throw new InterruptedException("cancelled");
		}).picture(FILE, metrics);

		assertThat(picture).isEmpty();
		assertThat(Thread.currentThread().isInterrupted()).isTrue();
	}

	/** A tool that never ran says nothing about the file; it is not swallowed. */
	@Test
	void aToolThatNeverStartedIsRaised() {
		VideoPictureEndProbe probe = probe((_, _, _) -> {
			throw new ExternalToolNotRunnableException("ffprobe", new IOException("missing"));
		});

		assertThatThrownBy(() -> probe.picture(FILE, metrics)).isInstanceOf(ExternalToolNotRunnableException.class);
	}

	private VideoPictureEndProbe answering(String json) {
		return probe((_, _, _) -> new FfprobeResult(true, 0, json));
	}

	private VideoPictureEndProbe probe(FfprobeRunner runner) {
		ExternalToolPaths externalToolPaths = mock(ExternalToolPaths.class);

		when(externalToolPaths.ffprobe()).thenReturn("ffprobe");

		return new VideoPictureEndProbe(new ObjectMapper(), externalToolPaths, runner);
	}
}