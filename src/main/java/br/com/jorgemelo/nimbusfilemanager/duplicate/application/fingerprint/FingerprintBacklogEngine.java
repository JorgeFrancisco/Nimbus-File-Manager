package br.com.jorgemelo.nimbusfilemanager.duplicate.application.fingerprint;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.function.BooleanSupplier;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.BatchCounts;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.DrainResult;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.FingerprintBacklogStatus;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.FingerprintRebuildTaskRepository;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.MediaFingerprintRepository;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.FingerprintFailureCount;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.FingerprintFailureDetail;
import br.com.jorgemelo.nimbusfilemanager.execution.application.ExecutionOwnership;
import br.com.jorgemelo.nimbusfilemanager.execution.application.constants.ExecutionStatusNames;
import br.com.jorgemelo.nimbusfilemanager.processing.application.ProcessingCoordinator;
import br.com.jorgemelo.nimbusfilemanager.processing.application.dto.Outcome;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.ExecutionRepository;
import br.com.jorgemelo.nimbusfilemanager.telemetry.application.ExecutionMetricsContext;
import br.com.jorgemelo.nimbusfilemanager.telemetry.application.ProcessingMetrics;

/**
 * Media-agnostic engine that drains a fingerprint backlog OUTSIDE the
 * inventory. It knows nothing about photos or videos: it drives a
 * {@link FingerprintProducer} through the batch loop (fetch pending → hash in
 * parallel on the shared {@link ProcessingCoordinator} → persist the batch in
 * its own short transaction), records/retires failures, and yields to any
 * active inventory. Because "done"/"failed" are the {@code media_fingerprint}/
 * {@code fingerprint_failure} rows themselves, a crash only loses the in-flight
 * batch and the next run re-derives the rest.
 *
 * <p>
 * This is the common core reused by every fingerprint kind: the photo and video
 * backlog services each hold one and pass themselves as the producer, so the
 * drain, transaction handling, retry bounds and rebuild/reset live in exactly
 * one place - with no {@code PHOTO}/{@code VIDEO} branching.
 */
@Component
class FingerprintBacklogEngine {

	private static final int BATCH_SIZE = 200;
	/**
	 * For a producer that groups, how many rounds of groups one fetch hands every
	 * worker. The pool idles only at the end of a fetch, while its last groups
	 * finish and before the next fetch arrives, so the more rounds a fetch holds
	 * the smaller that idle share - and since every group is written as soon as
	 * it is done, a larger fetch no longer costs anything a stop could throw away.
	 */
	private static final int GROUP_ROUNDS_PER_FETCH = 16;
	/**
	 * How many items are written at a time, and - for a producer that groups them -
	 * how many go into one invocation of its tool. Small on purpose: it is the
	 * amount of finished work a stop can still throw away, and the two are the same
	 * number so that a group and a write are one unit rather than two that have to
	 * be kept in step.
	 */
	private static final int PERSIST_SIZE = 25;

	private final MediaFingerprintRepository mediaFingerprintRepository;
	private final FingerprintFailureLedger failureLedger;
	private final FingerprintRebuildTaskRepository fingerprintRebuildTaskRepository;
	private final ProcessingCoordinator processingCoordinator;
	private final ExecutionRepository executionRepository;
	private final TransactionTemplate writeTransaction;
	private final Clock clock;

	public FingerprintBacklogEngine(MediaFingerprintRepository mediaFingerprintRepository,
			FingerprintFailureLedger failureLedger,
			FingerprintRebuildTaskRepository fingerprintRebuildTaskRepository,
			ProcessingCoordinator processingCoordinator, ExecutionRepository executionRepository,
			PlatformTransactionManager transactionManager, Clock clock) {
		this.mediaFingerprintRepository = mediaFingerprintRepository;
		this.failureLedger = failureLedger;
		this.fingerprintRebuildTaskRepository = fingerprintRebuildTaskRepository;
		this.processingCoordinator = processingCoordinator;
		this.executionRepository = executionRepository;
		this.writeTransaction = new TransactionTemplate(transactionManager);
		this.writeTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.clock = clock;
	}

	/**
	 * True while an inventory execution is active. Kept apart from
	 * {@link #pausedByActiveExecution()} because the Duplicados screen shows the
	 * inventory's own progress with it, and a conversion is not an inventory.
	 */
	public boolean inventoryActive() {
		return activeTypeIsOneOf(ExecutionType.INVENTORY);
	}

	/**
	 * True while a conversion is running. It holds the quarantine folder to move
	 * originals into it, which is exactly where a duplicate deletion has to write,
	 * so the Duplicados screen has to say so before the user picks files instead of
	 * refusing the click afterwards.
	 */
	public boolean conversionActive() {
		return activeTypeIsOneOf(ExecutionType.CONVERSION);
	}

	/**
	 * True while an execution the backlog has to step aside for is running.
	 *
	 * <p>
	 * An inventory, because it is about to hand the backlog more work and racing it
	 * only wastes both. A conversion, because it competes for the very same scarce
	 * resource - ffmpeg processes and the hardware encoder - on work the user is
	 * sitting in front of, waiting. Fingerprints have nobody waiting on them:
	 * stopping costs nothing, since the next run reads what is still pending from
	 * the database and everything already computed was persisted per batch.
	 */
	public boolean pausedByActiveExecution() {
		return activeTypeIsOneOf(ExecutionType.INVENTORY, ExecutionType.CONVERSION);
	}

	/**
	 * Asked of every active row rather than of the most recent one: a worker runs
	 * several executions at a time, so "the newest active execution is an
	 * inventory" answers a different question - and answers this one wrong
	 * whenever something else started later.
	 */
	private boolean activeTypeIsOneOf(ExecutionType... executionTypes) {
		return Arrays.stream(executionTypes)
				.anyMatch(type -> executionRepository.existsByExecutionTypeAndStatusIn(type,
						ExecutionStatusNames.ACTIVE));
	}

	/**
	 * What is left, and the two ways of asking it.
	 *
	 * <p>
	 * While a rebuild is open, what is owed is what the work list says - the
	 * fingerprints it is going to replace are still there, so the ordinary
	 * question ("which files have none?") would answer zero and call a rebuild
	 * that has not started finished. Outside a rebuild the ordinary question is
	 * the right one, and the two are never added together: exactly one of them is
	 * asked.
	 */
	public FingerprintBacklogStatus status(FingerprintProducer<?, ?> producer) {
		long done = mediaFingerprintRepository.countSettledCatalogFiles(producer.kind(), producer.algorithm());

		// A file the comparison leaves out for a known limit is not an error, and a
		// terminal reason is not something a retry can change: the panel offers the
		// button only for what pressing it would actually return to the queue.
		long failed = 0;
		long leftOut = 0;
		long retryable = 0;

		for (FingerprintFailureCount count : producer.exhaustedFailureCounts()) {
			if (count.reason().error()) {
				failed += count.count();
			} else {
				leftOut += count.count();
			}

			if (!count.reason().terminal()) {
				retryable += count.count();
			}
		}

		long owed = fingerprintRebuildTaskRepository.countByKindAndAlgorithm(producer.kind(), producer.algorithm());

		return new FingerprintBacklogStatus(owed > 0 ? owed : producer.countPending(), done, failed, leftOut,
				retryable);
	}

	public List<FingerprintFailureDetail> failures(FingerprintProducer<?, ?> producer) {
		return producer.exhaustedFailures();
	}

	/** Manual retry: exhausted (retryable) failures return to the pending queue. */
	public long resetFailures(FingerprintProducer<?, ?> producer) {
		return failureLedger.resetRetryable(producer);
	}

	/**
	 * Writes down what a rebuild owes, instead of deleting what it is going to
	 * replace.
	 *
	 * <p>
	 * The fingerprints stay exactly where they are. Every eligible file of the
	 * kind gets a task, and each one is replaced later by its own short
	 * transaction, so the answer the library gives never passes through empty:
	 * before this, re-opening the work meant deleting the data, and a run
	 * interrupted after that left the whole algorithm missing until something
	 * recomputed it.
	 *
	 * <p>
	 * The attempt budget is restored rather than the failures being erased. What
	 * made a file fail is the diagnosis the screen shows - the reason, the error,
	 * when it was last tried - and none of it stops being true because the user
	 * asked for a recompute; what has to change is only that the file is allowed
	 * to be tried again.
	 *
	 * <p>
	 * Seeding and the reset are one transaction because a rebuild that owed work
	 * nobody was allowed to attempt would never finish, and a budget restored for
	 * work nobody owes would let the next incremental pass retry files this run
	 * never claimed.
	 *
	 * @return empty when the taking is over, in which case nothing was seeded and
	 * no budget was restored
	 */
	public OptionalLong seedRebuild(FingerprintProducer<?, ?> producer, ExecutionOwnership ownership) {
		return Objects.requireNonNull(writeTransaction.execute(_ -> {
			if (!ownership.pin()) {
				return OptionalLong.empty();
			}

			long seeded = producer.seedRebuildTasks(LocalDateTime.now(clock));

			failureLedger.restoreBudget(producer);

			return OptionalLong.of(seeded);
		}));
	}

	/** Whether a rebuild of this target still owes anything. */
	public boolean rebuildIsOpen(FingerprintProducer<?, ?> producer) {
		return fingerprintRebuildTaskRepository.existsByKindAndAlgorithm(producer.kind(), producer.algorithm());
	}

	/**
	 * Drops the debts of files that stopped being candidates while the rebuild ran.
	 *
	 * <p>
	 * Its own short transaction, and deliberately not part of persisting a chunk: a
	 * file that went missing produced no outcome to write down, and treating it as
	 * one would mean inventing a result for work that never ran. What it is instead
	 * is a debt that can no longer be paid, and the only thing standing between
	 * that and a rebuild which never closes is dropping it.
	 *
	 * <p>
	 * Pinned like every other mutation the worker makes: a run that has been
	 * replaced does not get to decide what the taking after it still owes.
	 */
	public int discardIneligible(FingerprintProducer<?, ?> producer, ExecutionOwnership ownership) {
		return Objects.requireNonNull(
				writeTransaction.execute(_ -> ownership.pin() ? producer.discardIneligibleRebuildTasks() : 0));
	}

	/**
	 * Drains the pending queue until empty, cancelled, or higher-priority work
	 * takes over. The heavy hashing runs off-transaction on the coordinator; only
	 * the persistence is transactional.
	 *
	 * <p>
	 * Rows are fetched in large batches, because that query is cheap, and written
	 * in small ones, because that write is the only thing standing between minutes
	 * of ffmpeg and losing it: whatever a run computed but had not yet stored dies
	 * with the process. A restart used to throw away up to a whole batch - one run
	 * hashed for thirty-nine minutes and left nothing behind. A write is
	 * {@code PERSIST_SIZE} items whatever the producer, and what a kill can still
	 * throw away is whatever was computed before the write it belonged to.
	 *
	 * <p>
	 * A producer that groups writes each group the moment it is done, from the
	 * pool thread that computed it. It used to wait for the whole fetch instead,
	 * and the measured cost of that wait was most of the run: every worker but the
	 * one on the slowest group sat idle at the end of every fetch, and the fetch
	 * was too small to keep more than a handful of them busy to begin with.
	 */
	public <P, R> DrainResult drain(FingerprintProducer<P, R> producer, BooleanSupplier stop,
			ProgressListener progress, ExecutionOwnership ownership, ExecutionMetricsContext metricsContext) {

		// Checked per item, not only between batches: a batch is BATCH_SIZE videos and
		// each one costs seconds of ffmpeg, so waiting for the batch boundary would
		// keep competing with the conversion for several minutes after it started.
		// A taking that has been replaced stops here too - that answer is free, comes
		// from memory, and only saves work: what refuses the write is the pin below.
		BooleanSupplier halt = () -> stop.getAsBoolean() || pausedByActiveExecution()
				|| !ownership.takingIsStillCurrent();

		// Before reading anything, settle the debts that cannot be paid. A file the
		// catalog lost sight of since the seed never reaches a chunk, so nothing else
		// in this loop would ever account for it, and the rebuild would stay open on
		// it for as long as it stayed away.
		if (rebuildIsOpen(producer)) {
			discardIneligible(producer, ownership);
		}

		DrainTally tally = new DrainTally(progress);

		BooleanSupplier haltOrRefused = () -> halt.getAsBoolean() || tally.refused();

		while (!haltOrRefused.getAsBoolean()) {
			List<P> batch = producer.fetchPendingBatch(fetchSize(producer));

			if (batch.isEmpty()) {
				break;
			}

			if (producer instanceof GroupedFingerprintProducer<P, R> grouped) {
				writeEachGroupAsItIsDone(grouped, batch, haltOrRefused, ownership, metricsContext.processing(),
						tally);
			} else {
				writeInChunks(producer, batch, haltOrRefused, ownership, metricsContext.processing(), tally);
			}
		}

		return tally.result();
	}

	/**
	 * How many pending items one fetch asks for. A producer that groups gets
	 * enough for {@link #GROUP_ROUNDS_PER_FETCH} rounds of every worker; one that
	 * does not keeps the fixed {@link #BATCH_SIZE}.
	 */
	private <P, R> int fetchSize(FingerprintProducer<P, R> producer) {
		if (!(producer instanceof GroupedFingerprintProducer)) {
			return BATCH_SIZE;
		}

		return PERSIST_SIZE * processingCoordinator.workers() * GROUP_ROUNDS_PER_FETCH;
	}

	private <P, R> void writeInChunks(FingerprintProducer<P, R> producer, List<P> batch, BooleanSupplier halt,
			ExecutionOwnership ownership, ProcessingMetrics metrics, DrainTally tally) {

		for (int start = 0; start < batch.size() && !halt.getAsBoolean(); start += PERSIST_SIZE) {
			List<P> chunk = batch.subList(start, Math.min(start + PERSIST_SIZE, batch.size()));

			DrainResult before = tally.result();

			List<Outcome<P, R>> outcomes = processingCoordinator.process(chunk, halt,
					pending -> producer.compute(pending, metrics), metrics,
					done -> tally.progressAt(before.processed() + done, before.failed()));

			write(producer, outcomes, ownership, tally);
		}
	}

	/**
	 * The pool's unit of work becomes the group, not the item, and each group is
	 * written by the thread that computed it, as soon as it is done.
	 *
	 * <p>
	 * Which is also what the task counters in {@link ProcessingMetrics} then
	 * describe, and correctly so - they are about what the pool scheduled and what
	 * the tool was made to run, and for a grouped producer that is one invocation
	 * per group. How many files were done is the execution's own counter, and it
	 * goes on counting files.
	 *
	 * <p>
	 * A producer answers for each item through its outcomes, failures included, so
	 * a group that throws instead has answered for none of them. The photo
	 * producer does that only when its thread is interrupted - the run being shut
	 * down, not anything wrong with the photos - and the group is then left
	 * pending, like one the stop reached before it started, rather than spending
	 * an attempt of every photo in it. A failed write is not a failed photo: it is
	 * raised out of the drain, as it was when the writes ran on this thread.
	 */
	private <P, R> void writeEachGroupAsItIsDone(GroupedFingerprintProducer<P, R> producer, List<P> batch,
			BooleanSupplier halt, ExecutionOwnership ownership, ProcessingMetrics metrics, DrainTally tally) {
		List<Outcome<List<P>, Boolean>> groups = processingCoordinator.process(partition(batch, PERSIST_SIZE), halt,
				group -> computeAndWrite(producer, group, ownership, metrics, tally), metrics);

		for (Outcome<List<P>, Boolean> group : groups) {
			if (group.failed()) {
				// A group's work throws nothing checked, so whatever the pool caught is the
				// write's own unchecked exception, raised as it is.
				throw (RuntimeException) group.error();
			}
		}
	}

	private <P, R> boolean computeAndWrite(GroupedFingerprintProducer<P, R> producer, List<P> group,
			ExecutionOwnership ownership, ProcessingMetrics metrics, DrainTally tally) {
		List<Outcome<P, R>> outcomes = outcomesOf(producer, group, metrics);

		return outcomes.isEmpty() || write(producer, outcomes, ownership, tally);
	}

	private static <P, R> List<Outcome<P, R>> outcomesOf(GroupedFingerprintProducer<P, R> producer, List<P> group,
			ProcessingMetrics metrics) {
		try {
			return producer.computeGroup(group, metrics);
		} catch (RuntimeException _) {
			return List.of();
		}
	}

	/**
	 * A write is one unit against the taking: everything it writes - the
	 * fingerprint, the failure it retires on success, the failure it records - is
	 * inside this transaction, behind this pin. Work computed by a run that has
	 * since been replaced is thrown away whole rather than half written, which is
	 * the only shape that cannot contradict the taking that replaced it.
	 */
	private <P, R> boolean write(FingerprintProducer<P, R> producer, List<Outcome<P, R>> outcomes,
			ExecutionOwnership ownership, DrainTally tally) {
		return tally.write(() -> writeTransaction
				.execute(_ -> ownership.pin() ? persistBatch(producer, outcomes, ownership.executionId()) : null));
	}

	private static <P> List<List<P>> partition(List<P> items, int size) {
		List<List<P>> groups = new ArrayList<>();

		for (int start = 0; start < items.size(); start += size) {
			groups.add(items.subList(start, Math.min(start + size, items.size())));
		}

		return groups;
	}

	private <P, R> BatchCounts persistBatch(FingerprintProducer<P, R> producer, List<Outcome<P, R>> outcomes,
			long executionId) {
		long done = 0;

		long failed = 0;

		for (Outcome<P, R> outcome : outcomes) {
			P item = outcome.item();

			if (outcome.executed()) {
				replace(producer, item, outcome.value());

				done++;
			} else if (outcome.failed()) {
				// A file left out for a known limit is handled, not failed: it moves the
				// run forward like a fingerprinted one and adds nothing to its errors.
				if (failureLedger.record(producer, item, outcome.error(), executionId)) {
					failed++;
				} else {
					done++;
				}
			}
			// CANCELLED: left pending, picked up by the next run.
		}

		return new BatchCounts(done, failed);
	}

	/**
	 * One file changing hands, whole.
	 *
	 * <p>
	 * The old rows go before the new ones arrive, because a replacement may be a
	 * different size: a video re-read at a new duration is sampled at different
	 * frames, and writing over it sample by sample would leave the tail of the old
	 * set behind, attributed to a hash that never produced it.
	 *
	 * <p>
	 * What was concluded from the old fingerprint goes with it. Nothing published
	 * can tell a relation computed from the hash that was just replaced from one
	 * computed from the hash that replaced it - the composition digest a grouping
	 * carries is over the files it examined, not over their fingerprints - so a
	 * relation left behind would be indistinguishable from a current one and would
	 * be read as an answer.
	 *
	 * <p>
	 * All of it inside the caller's pinned transaction, so a file is either
	 * entirely replaced or entirely untouched.
	 */
	private <P, R> void replace(FingerprintProducer<P, R> producer, P item, R value) {
		long catalogFileId = producer.catalogFileId(item);

		mediaFingerprintRepository.deleteByCatalogFileIdAndKindAndAlgorithm(catalogFileId, producer.kind(),
				producer.algorithm());

		producer.store(item, value);

		failureLedger.clear(producer, catalogFileId);

		producer.forgetWhatWasDerivedFrom(catalogFileId);

		fingerprintRebuildTaskRepository.consume(producer.kind(), producer.algorithm(), catalogFileId);
	}
}