package br.com.jorgemelo.nimbusfilemanager.metadata.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.offset;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.util.OptionalDouble;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.jorgemelo.nimbusfilemanager.metadata.application.dto.FfprobeResult;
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
		OptionalDouble end = answering("""
				{ "packets": [
				  { "pts_time": "1.099533", "duration_time": "0.033322", "flags": "K__" },
				  { "pts_time": "1.199489", "duration_time": "0.033322", "flags": "___" },
				  { "pts_time": "1.232811", "duration_time": "0.033322", "flags": "_D_" },
				  { "pts_time": "1.332767", "duration_time": "0.033322", "flags": "_D_" }
				] }""").pictureEnd(FILE, metrics);

		assertThat(end).hasValueCloseTo(1.232811, offset(1e-9));
	}

	/** A packet with no timestamp places nothing, and is passed over. */
	@Test
	void aPacketWithNoTimestampIsPassedOver() {
		OptionalDouble end = answering("""
				{ "packets": [
				  { "pts_time": "0.500000", "duration_time": "0.500000", "flags": "K__" },
				  { "pts_time": "N/A", "duration_time": "0.033322", "flags": "___" }
				] }""").pictureEnd(FILE, metrics);

		assertThat(end).hasValue(1.0);
	}

	@Test
	void aStreamWithNoShownPacketHasNoEnd() {
		assertThat(answering("""
				{ "packets": [ { "pts_time": "0.0", "duration_time": "0.0", "flags": "KD_" } ] }""")
				.pictureEnd(FILE, metrics)).isEmpty();
		assertThat(answering("{}").pictureEnd(FILE, metrics)).isEmpty();
	}

	@Test
	void anAnswerThatCannotBeReadHasNoEnd() {
		assertThat(answering("not json").pictureEnd(FILE, metrics)).isEmpty();
	}

	@Test
	void aProbeThatFailedOrNeverFinishedHasNoEnd() {
		assertThat(probe((_, _, _) -> new FfprobeResult(true, 1, "{}")).pictureEnd(FILE, metrics)).isEmpty();
		assertThat(probe((_, _, _) -> new FfprobeResult(false, -1, "{}")).pictureEnd(FILE, metrics)).isEmpty();
		assertThat(probe((_, _, _) -> {
			throw new IOException("broken pipe");
		}).pictureEnd(FILE, metrics)).isEmpty();
	}

	/** Stopped by a cancellation, the probe gives up and keeps the flag up. */
	@Test
	void anInterruptedProbeHasNoEndAndKeepsTheInterrupt() {
		OptionalDouble end = probe((_, _, _) -> {
			throw new InterruptedException("cancelled");
		}).pictureEnd(FILE, metrics);

		assertThat(end).isEmpty();
		assertThat(Thread.currentThread().isInterrupted()).isTrue();
	}

	/** A tool that never ran says nothing about the file; it is not swallowed. */
	@Test
	void aToolThatNeverStartedIsRaised() {
		VideoPictureEndProbe probe = probe((_, _, _) -> {
			throw new ExternalToolNotRunnableException("ffprobe", new IOException("missing"));
		});

		assertThatThrownBy(() -> probe.pictureEnd(FILE, metrics)).isInstanceOf(ExternalToolNotRunnableException.class);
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