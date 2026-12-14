package br.com.jorgemelo.nimbusfilemanager.duplicate.application.fingerprint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.VideoSimilarityAlgorithm;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.constants.FingerprintAlgorithm;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.DrainResult;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.FingerprintBacklogStatus;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.enums.FingerprintFailureReason;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.enums.FingerprintKind;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.model.FingerprintFailure;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.model.MediaFingerprint;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.FingerprintFailureRepository;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.FingerprintRebuildTaskRepository;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.MediaFingerprintRepository;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.FingerprintFailureCount;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.FingerprintFailureDetail;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.PendingVideo;
import br.com.jorgemelo.nimbusfilemanager.duplicate.infrastructure.persistence.FingerprintWriter;
import br.com.jorgemelo.nimbusfilemanager.duplicate.infrastructure.persistence.SimilarityRelationWriter;
import br.com.jorgemelo.nimbusfilemanager.execution.application.ExecutionErrorService;
import br.com.jorgemelo.nimbusfilemanager.execution.application.Takings;
import br.com.jorgemelo.nimbusfilemanager.execution.application.constants.ExecutionStatusNames;
import br.com.jorgemelo.nimbusfilemanager.metadata.application.ExternalToolNotRunnableException;
import br.com.jorgemelo.nimbusfilemanager.metadata.application.UnsupportedVideoFingerprintException;
import br.com.jorgemelo.nimbusfilemanager.metadata.application.VideoTooShortToFingerprintException;
import br.com.jorgemelo.nimbusfilemanager.metadata.application.dto.VideoFrameFingerprint;
import br.com.jorgemelo.nimbusfilemanager.metadata.application.dto.VideoPerceptualFingerprint;
import br.com.jorgemelo.nimbusfilemanager.processing.application.ProcessingCoordinator;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.ExecutionRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.config.properties.dto.ProcessingProperties;
import br.com.jorgemelo.nimbusfilemanager.telemetry.application.ExecutionMetricsContext;

@ExtendWith(MockitoExtension.class)
class VideoFingerprintBacklogServiceTest {

	/** This test's own context: nothing here is shared with another run. */
	private final ExecutionMetricsContext metricsContext = new ExecutionMetricsContext();

	/** The generation of bytes the work started from. */
	private static final long REVISION = 1L;

	private final FingerprintWriter fingerprintWriter = mock(FingerprintWriter.class);

	private static final String ALGORITHM = FingerprintAlgorithm.FFMPEG_LANCZOS_PHASH_256_FRAMES_V1;

	@Mock
	private MediaFingerprintRepository mediaFingerprintRepository;

	@Mock
	private FingerprintFailureRepository fingerprintFailureRepository;

	@Mock
	private ExecutionErrorService executionErrorService;

	@Mock
	private VideoSimilarityAlgorithm algorithm;

	@Mock
	private ExecutionRepository executionRepository;

	@Mock
	private FingerprintRebuildTaskRepository fingerprintRebuildTaskRepository;

	@Mock
	private SimilarityRelationWriter similarityRelationWriter;

	/**
	 * The Duplicados screen offers retry, listing and rebuild for videos exactly as
	 * it does for photos, and only the photo side was covered.
	 */
	@Test
	void resetFailuresClearsTheRetryableFailureRows() {
		when(fingerprintFailureRepository.deleteRetryableByKindAndAlgorithm(FingerprintKind.VIDEO_PHASH, ALGORITHM,
				FingerprintFailureReason.retryable())).thenReturn(4L);

		assertThat(service().resetFailures()).isEqualTo(4L);
	}

	/** A video is written off for its own content, never for a missing ffmpeg. */
	@Test
	void blamesTheToolAndNotTheFileWhenFfmpegCouldNotStart() {
		FingerprintFailureReason reason = build().reason(new PendingVideo(9L, "/tmp/trip.mp4", 12_000D, REVISION),
				new ExternalToolNotRunnableException("./tools/bin/ffmpeg.exe", new IOException("error=2")));

		assertThat(reason).isEqualTo(FingerprintFailureReason.TOOL_UNAVAILABLE);
		assertThat(reason.terminal()).isFalse();
	}

	@Test
	void failuresReturnsOnlyTheExhaustedRowsWithTheirPaths() {
		List<FingerprintFailureDetail> expected = List.of(new FingerprintFailureDetail("C:/videos/broken.mp4",
				FingerprintFailureReason.DECODER_REFUSED, "decode failed"));

		when(fingerprintFailureRepository.findExhaustedVideoWithPath(FingerprintKind.VIDEO_PHASH, ALGORITHM,
				VideoFingerprintBacklogService.MAX_ATTEMPTS)).thenReturn(expected);

		assertThat(service().failures()).isSameAs(expected);
	}

	/** And the video half asks only about videos, for the same reason. */
	@Test
	void discardingWhatIsNoLongerACandidateAsksOnlyAboutItsOwnVideos() {
		when(fingerprintRebuildTaskRepository.discardIneligibleVideos(FingerprintKind.VIDEO_PHASH.name(),
				ALGORITHM)).thenReturn(2);

		assertThat(service().discardIneligibleRebuildTasks()).isEqualTo(2);
	}

	/**
	 * With a rebuild open the owed list is the authority for videos too. Asking the
	 * ordinary question would answer nothing: every video the rebuild owes already
	 * has the fingerprint it is about to replace.
	 */
	@Test
	void aRebuildOpenForVideosReadsWhatIsOwedRatherThanWhatIsMissing() {
		PendingVideo owed = new PendingVideo(7L, "/tmp/clip.mp4", 10.0, REVISION);

		when(fingerprintRebuildTaskRepository.existsByKindAndAlgorithm(FingerprintKind.VIDEO_PHASH, ALGORITHM))
				.thenReturn(true);
		when(fingerprintRebuildTaskRepository.findOwedVideos(eq(FingerprintKind.VIDEO_PHASH), eq(ALGORITHM),
				eq(VideoFingerprintBacklogService.MAX_ATTEMPTS), any())).thenReturn(List.of(owed));

		assertThat(service().fetchPendingBatch(50)).containsExactly(owed);

		verify(mediaFingerprintRepository, never()).findPendingVideos(any(), any(), anyInt(), any());
	}

	/** The video half owes its videos the same way, and discards nothing either. */
	@Test
	void seedingARebuildOwesEveryVideoAndDiscardsNothing() {
		when(fingerprintRebuildTaskRepository.seedVideos(eq(FingerprintKind.VIDEO_PHASH.name()), eq(ALGORITHM),
				any())).thenReturn(12);

		assertThat(service().seedRebuild(Takings.unfenced(1L)).orElseThrow()).isEqualTo(12L);

		verify(fingerprintFailureRepository).restoreAttemptBudget(FingerprintKind.VIDEO_PHASH, ALGORITHM);
		verify(mediaFingerprintRepository, never()).deleteByCatalogFileIdAndKindAndAlgorithm(any(), any(), any());
	}

	/**
	 * What the handler asks before it starts and again while it drains. A
	 * conversion holds the ffmpeg this needs, and an inventory is adding the very
	 * videos it would hash - either one is a reason to step aside, and the video
	 * side has to answer it for itself because the run is its own.
	 */
	@Test
	void aConversionOrAnInventoryIsReasonEnoughToStepAside() {
		when(executionRepository.existsByExecutionTypeAndStatusIn(ExecutionType.INVENTORY, ExecutionStatusNames.ACTIVE))
				.thenReturn(false);
		when(executionRepository.existsByExecutionTypeAndStatusIn(ExecutionType.CONVERSION,
				ExecutionStatusNames.ACTIVE)).thenReturn(true);

		assertThat(build().pausedByActiveExecution()).isTrue();
	}

	private VideoFingerprintBacklogService service() {
		when(algorithm.kind()).thenReturn(FingerprintKind.VIDEO_PHASH);
		when(algorithm.algorithm()).thenReturn(ALGORITHM);

		return build();
	}

	/**
	 * Without the identity stubs, for the tests that never ask the service which
	 * kind or algorithm it speaks for.
	 */
	private VideoFingerprintBacklogService build() {
		FingerprintBacklogEngine engine = new FingerprintBacklogEngine(mediaFingerprintRepository,
				new FingerprintFailureLedger(fingerprintFailureRepository, fingerprintRebuildTaskRepository,
						executionErrorService, executionRepository, Clock.systemDefaultZone()),
				fingerprintRebuildTaskRepository,
				new ProcessingCoordinator(new ProcessingProperties(1, 8, 1, 1, 1, 1)),
				executionRepository, mock(PlatformTransactionManager.class), Clock.systemDefaultZone());

		return new VideoFingerprintBacklogService(engine, mediaFingerprintRepository, fingerprintFailureRepository,
				fingerprintRebuildTaskRepository, algorithm, similarityRelationWriter,
				fingerprintWriter, Clock.systemDefaultZone());
	}

	private VideoPerceptualFingerprint fingerprint(int frames) {
		return new VideoPerceptualFingerprint(
				List.of(frame(0, 1000), frame(1, 3000), frame(2, 5000)).subList(0, frames));
	}

	private VideoFrameFingerprint frame(int index, long positionMs) {
		return new VideoFrameFingerprint(index, positionMs, new byte[32], new byte[1024]);
	}

	@SuppressWarnings("unchecked")
	@Test
	void drainStoresOneRowPerSampledFrame() {
		PendingVideo video = new PendingVideo(1L, "/tmp/clip.mp4", 10.0, REVISION);

		when(mediaFingerprintRepository.findPendingVideos(eq(FingerprintKind.VIDEO_PHASH), eq(ALGORITHM), anyInt(),
				any())).thenReturn(List.of(video), List.of());
		when(algorithm.fingerprint(eq(Path.of("/tmp/clip.mp4")), eq(10.0), any())).thenReturn(fingerprint(3));

		// The content is still the generation these frames were read from. A refusal
		// stops the whole video at the frame it happened on, which is a different case.
		when(fingerprintWriter.insertForRevision(any(), eq(REVISION))).thenReturn(true);

		DrainResult result = service().drainPending(() -> false, (_, _) -> {
		}, Takings.unfenced(1L), metricsContext);

		assertThat(result.processed()).isEqualTo(1);

		ArgumentCaptor<MediaFingerprint> saved = ArgumentCaptor.forClass(MediaFingerprint.class);

		// One row per sampled frame, each written for the generation the job read.
		verify(fingerprintWriter, times(3)).insertForRevision(saved.capture(), eq(REVISION));

		assertThat(saved.getAllValues()).extracting(MediaFingerprint::getSampleIndex).containsExactly(0, 1, 2);
		assertThat(saved.getAllValues()).extracting(MediaFingerprint::getPositionMs).containsExactly(1000L, 3000L,
				5000L);
		assertThat(saved.getAllValues()).allSatisfy(row -> {
			assertThat(row.getKind()).isEqualTo(FingerprintKind.VIDEO_PHASH);
			assertThat(row.getAlgorithm()).isEqualTo(ALGORITHM);
			assertThat(row.getHashBytes()).hasSize(32);
			assertThat(row.getSampleBytes()).hasSize(1024);
		});
	}

	/**
	 * A stop is honoured between the chunks of a fetch, not only between fetches:
	 * the chunk it arrived in finishes what had started, and the next chunk is
	 * never begun.
	 */
	@SuppressWarnings("unchecked")
	@Test
	void aStopEndsTheFetchBeforeItsNextChunk() {
		List<PendingVideo> thirty = IntStream.rangeClosed(1, 30)
				.mapToObj(index -> new PendingVideo((long) index, "/tmp/clip" + index + ".mp4", 10.0, REVISION))
				.toList();

		when(mediaFingerprintRepository.findPendingVideos(eq(FingerprintKind.VIDEO_PHASH), eq(ALGORITHM), anyInt(),
				any())).thenReturn(thirty);
		when(fingerprintWriter.insertForRevision(any(), eq(REVISION))).thenReturn(true);

		AtomicBoolean stop = new AtomicBoolean();

		when(algorithm.fingerprint(any(), eq(10.0), any())).thenAnswer(_ -> {
			stop.set(true);

			return fingerprint(1);
		});

		DrainResult result = service().drainPending(stop::get, (_, _) -> {
		}, Takings.unfenced(1L), metricsContext);

		assertThat(result.processed()).isEqualTo(1);

		verify(algorithm, times(1)).fingerprint(any(), eq(10.0), any());
	}

	@Test
	void statusDerivesVideoCountsFromTheTables() {
		when(mediaFingerprintRepository.countSettledCatalogFiles(FingerprintKind.VIDEO_PHASH, ALGORITHM))
				.thenReturn(6L);
		when(fingerprintFailureRepository.countExhaustedVideoByReason(eq(FingerprintKind.VIDEO_PHASH), eq(ALGORITHM),
				anyInt()))
				.thenReturn(List.of(new FingerprintFailureCount(FingerprintFailureReason.TOO_SHORT_TO_COMPARE, 2),
						new FingerprintFailureCount(FingerprintFailureReason.UNKNOWN, 1)));
		when(mediaFingerprintRepository.countPendingVideos(eq(FingerprintKind.VIDEO_PHASH), eq(ALGORITHM), anyInt()))
				.thenReturn(3L);

		FingerprintBacklogStatus status = service().status();

		assertThat(status.done()).isEqualTo(6);
		assertThat(status.failed()).as("a clip too short to compare is not an error").isEqualTo(1);
		assertThat(status.leftOut()).isEqualTo(2);
		assertThat(status.retryable()).as("only the unknown failure can change on a retry").isEqualTo(1);
		assertThat(status.pending()).isEqualTo(3);
		assertThat(status.total()).isEqualTo(12);
	}

	@SuppressWarnings("unchecked")
	@Test
	void anUndecodableVideoBecomesTerminalImmediately() {
		PendingVideo video = new PendingVideo(2L, "/tmp/broken.mp4", 5.0, REVISION);

		when(mediaFingerprintRepository.findPendingVideos(eq(FingerprintKind.VIDEO_PHASH), eq(ALGORITHM), anyInt(),
				any())).thenReturn(List.of(video), List.of());
		when(algorithm.fingerprint(eq(Path.of("/tmp/broken.mp4")), eq(5.0), any()))
				.thenThrow(new UnsupportedVideoFingerprintException("no frames"));
		when(fingerprintFailureRepository.findByCatalogFileIdAndKindAndAlgorithm(eq(2L), any(), any()))
				.thenReturn(Optional.empty());

		DrainResult result = service().drainPending(() -> false, (_, _) -> {
		}, Takings.unfenced(1L), metricsContext);

		ArgumentCaptor<FingerprintFailure> failure = ArgumentCaptor.forClass(FingerprintFailure.class);

		verify(fingerprintFailureRepository).save(failure.capture());

		assertThat(failure.getValue().getAttempts()).isEqualTo(VideoFingerprintBacklogService.MAX_ATTEMPTS);
		assertThat(failure.getValue().getReason()).isEqualTo(FingerprintFailureReason.UNSUPPORTED_FORMAT);
		assertThat(result.failed()).isEqualTo(1);

		verify(executionErrorService).save(eq(Path.of("/tmp/broken.mp4")), any(), any());
	}

	/**
	 * A clip too short to compare is written down with its own reason, so the
	 * screen can say why it has no fingerprint, and never tried again. It is not
	 * an error of the run: it moves the run forward and lists nothing to chase.
	 */
	@SuppressWarnings("unchecked")
	@Test
	void aVideoTooShortToCompareIsRecordedWithoutCountingAsAnError() {
		PendingVideo video = new PendingVideo(2L, "/tmp/blink.mp4", 0.05, REVISION);

		when(mediaFingerprintRepository.findPendingVideos(eq(FingerprintKind.VIDEO_PHASH), eq(ALGORITHM), anyInt(),
				any())).thenReturn(List.of(video), List.of());
		when(algorithm.fingerprint(eq(Path.of("/tmp/blink.mp4")), eq(0.05), any()))
				.thenThrow(new VideoTooShortToFingerprintException("shows 3 frames"));
		when(fingerprintFailureRepository.findByCatalogFileIdAndKindAndAlgorithm(eq(2L), any(), any()))
				.thenReturn(Optional.empty());

		DrainResult result = service().drainPending(() -> false, (_, _) -> {
		}, Takings.unfenced(1L), metricsContext);

		ArgumentCaptor<FingerprintFailure> failure = ArgumentCaptor.forClass(FingerprintFailure.class);

		verify(fingerprintFailureRepository).save(failure.capture());

		assertThat(failure.getValue().getAttempts()).isEqualTo(VideoFingerprintBacklogService.MAX_ATTEMPTS);
		assertThat(failure.getValue().getReason()).isEqualTo(FingerprintFailureReason.TOO_SHORT_TO_COMPARE);
		assertThat(result.failed()).isZero();
		assertThat(result.processed()).isEqualTo(1);

		verify(executionErrorService, never()).save(any(), any(), any());
	}

	/**
	 * An error the video pipeline did not raise itself says nothing about why the
	 * file failed, so the file is inspected to classify it - and an unreadable one
	 * stays UNKNOWN, which is retryable rather than terminal.
	 */
	@SuppressWarnings("unchecked")
	@Test
	void anUnexpectedErrorIsClassifiedByInspectingTheFile() {
		PendingVideo video = new PendingVideo(3L, "/tmp/vanished.mp4", 5.0, REVISION);

		when(mediaFingerprintRepository.findPendingVideos(eq(FingerprintKind.VIDEO_PHASH), eq(ALGORITHM), anyInt(),
				any())).thenReturn(List.of(video), List.of());
		when(algorithm.fingerprint(eq(Path.of("/tmp/vanished.mp4")), eq(5.0), any()))
				.thenThrow(new IllegalStateException("ffmpeg vanished"));
		when(fingerprintFailureRepository.findByCatalogFileIdAndKindAndAlgorithm(eq(3L), any(), any()))
				.thenReturn(Optional.empty());

		service().drainPending(() -> false, (_, _) -> {
		}, Takings.unfenced(1L), metricsContext);

		ArgumentCaptor<FingerprintFailure> failure = ArgumentCaptor.forClass(FingerprintFailure.class);

		verify(fingerprintFailureRepository).save(failure.capture());

		assertThat(failure.getValue().getReason()).isEqualTo(FingerprintFailureReason.UNKNOWN);
		assertThat(failure.getValue().getAttempts()).isEqualTo(1);
	}
}