package br.com.jorgemelo.nimbusfilemanager.duplicate.application.fingerprint;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;

import org.springframework.stereotype.Component;

import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.enums.FingerprintFailureReason;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.model.FingerprintFailure;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.FingerprintFailureRepository;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.FingerprintRebuildTaskRepository;
import br.com.jorgemelo.nimbusfilemanager.execution.application.ExecutionErrorService;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.ExecutionRepository;

/**
 * What a fingerprint attempt that failed leaves behind, and how it is cleared.
 *
 * <p>
 * A failure is written twice, on purpose. The {@code fingerprint_failure} row
 * is the backlog's own memory - the attempt budget, the reason, whether the
 * file is tried again. The execution error is what the person who started the
 * run reads: an execution that counts a failure must also say which file failed
 * and why, or the screen announces an error it cannot show.
 */
@Component
class FingerprintFailureLedger {

	private static final int MAX_ERROR_LENGTH = 500;

	private final FingerprintFailureRepository fingerprintFailureRepository;
	private final FingerprintRebuildTaskRepository fingerprintRebuildTaskRepository;
	private final ExecutionErrorService executionErrorService;
	private final ExecutionRepository executionRepository;
	private final Clock clock;

	FingerprintFailureLedger(FingerprintFailureRepository fingerprintFailureRepository,
			FingerprintRebuildTaskRepository fingerprintRebuildTaskRepository,
			ExecutionErrorService executionErrorService, ExecutionRepository executionRepository, Clock clock) {
		this.fingerprintFailureRepository = fingerprintFailureRepository;
		this.fingerprintRebuildTaskRepository = fingerprintRebuildTaskRepository;
		this.executionErrorService = executionErrorService;
		this.executionRepository = executionRepository;
		this.clock = clock;
	}

	/**
	 * Records one failed attempt, inside the caller's pinned transaction, so the
	 * failure, its budget and the error the execution shows commit together.
	 *
	 * @return whether the run counts it as an error - see
	 *         {@link FingerprintFailureReason#error()}
	 */
	<P, R> boolean record(FingerprintProducer<P, R> producer, P item, Exception error, long executionId) {
		long catalogFileId = producer.catalogFileId(item);

		FingerprintFailure failure = fingerprintFailureRepository
				.findByCatalogFileIdAndKindAndAlgorithm(catalogFileId, producer.kind(), producer.algorithm())
				.orElseGet(() -> FingerprintFailure.builder().catalogFileId(catalogFileId).kind(producer.kind())
						.algorithm(producer.algorithm()).attempts(0).build());

		FingerprintFailureReason reason = producer.reason(item, error);

		// A terminal reason spends every attempt at once: the file will not decode on
		// the next pass either, and letting attempts climb only means decoding it again
		// on every run.
		failure.setAttempts(reason.terminal() ? producer.maxAttempts() : failure.getAttempts() + 1);
		failure.setReason(reason);
		failure.setLastError(truncate(error));
		failure.setLastAttemptAt(LocalDateTime.now(clock));

		fingerprintFailureRepository.save(failure);

		if (reason.error()) {
			executionErrorService.save(Path.of(producer.path(item)), error,
					executionRepository.getReferenceById(executionId));
		}

		// A rebuild owes a file until something is written down about it, and a spent
		// budget is an answer: this one will not decode, and no later pass is going to
		// change that. Owing it anyway would keep the rebuild open on a file nobody
		// will ever attempt again. An attempt that is still allowed leaves the debt
		// where it is, in the same transaction that recorded the failure.
		if (failure.getAttempts() >= producer.maxAttempts()) {
			fingerprintRebuildTaskRepository.consume(producer.kind(), producer.algorithm(), catalogFileId);
		}

		return reason.error();
	}

	/** A prior failed attempt that later succeeds must not linger as a failure. */
	void clear(FingerprintProducer<?, ?> producer, long catalogFileId) {
		fingerprintFailureRepository.deleteByCatalogFileIdAndKindAndAlgorithm(catalogFileId, producer.kind(),
				producer.algorithm());
	}

	/** Manual retry: exhausted (retryable) failures return to the pending queue. */
	long resetRetryable(FingerprintProducer<?, ?> producer) {
		return fingerprintFailureRepository.deleteRetryableByKindAndAlgorithm(producer.kind(), producer.algorithm(),
				FingerprintFailureReason.retryable());
	}

	/**
	 * A rebuild lets every failed file be tried again without erasing why it
	 * failed: the reason and the error stay the diagnosis the screen shows.
	 */
	void restoreBudget(FingerprintProducer<?, ?> producer) {
		fingerprintFailureRepository.restoreAttemptBudget(producer.kind(), producer.algorithm());
	}

	private String truncate(Exception error) {
		String message = String.valueOf(error.getMessage());

		return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(0, MAX_ERROR_LENGTH);
	}
}