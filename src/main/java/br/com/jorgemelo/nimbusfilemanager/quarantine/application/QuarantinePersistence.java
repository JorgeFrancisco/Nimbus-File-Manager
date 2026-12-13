package br.com.jorgemelo.nimbusfilemanager.quarantine.application;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import br.com.jorgemelo.nimbusfilemanager.catalog.application.ContentReconciliation;
import br.com.jorgemelo.nimbusfilemanager.organization.application.dto.MoveBaseline;
import br.com.jorgemelo.nimbusfilemanager.shared.application.constants.CatalogEventEvidence;
import br.com.jorgemelo.nimbusfilemanager.shared.application.constants.CatalogEventSources;
import br.com.jorgemelo.nimbusfilemanager.shared.application.dto.AppliedLocationChange;
import br.com.jorgemelo.nimbusfilemanager.shared.application.dto.CatalogFactProvenance;
import br.com.jorgemelo.nimbusfilemanager.shared.application.dto.LocationChange;
import br.com.jorgemelo.nimbusfilemanager.shared.application.dto.PreparedMovement;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.CatalogFile;
import br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.persistence.CatalogLocationWriter;
import br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.persistence.MovementWriter;

/**
 * Closing a quarantine: the fact, and the operation that produced it, together.
 *
 * <p>
 * Going into quarantine is one fact - the file went to the quarantine folder
 * and the catalog stops counting it - and coming back is another. Each is
 * recorded by its own door, which moves the placement and the lifecycle with
 * the fact in one statement: a reader of the history never meets a file that
 * was moved to quarantine but still counted, or counted again while still in
 * quarantine. What is left here is settling the movement that carried the bytes
 * and learning what the secure move proved about them.
 *
 * <p>
 * Both directions live here because they compose the same collaborators.
 * What they are <em>not</em> is inverses: a restore is its own operation with
 * its own identity, and the quarantine it follows keeps saying, truthfully,
 * that the file was once moved out of the library.
 *
 * <p>
 * Not to be confused with {@code QuarantinePurgePersistence}: this puts files in
 * and takes them out, that one erases them for good.
 */
@Service
public class QuarantinePersistence {

	private final CatalogLocationWriter catalogLocationWriter;
	private final ContentReconciliation contentReconciliation;
	private final MovementWriter movementWriter;
	private final Clock clock;

	public QuarantinePersistence(CatalogLocationWriter catalogLocationWriter,
			ContentReconciliation contentReconciliation, MovementWriter movementWriter, Clock clock) {
		this.catalogLocationWriter = catalogLocationWriter;
		this.contentReconciliation = contentReconciliation;
		this.movementWriter = movementWriter;
		this.clock = clock;
	}

	/**
	 * The file is in quarantine: record the fact, settle the operation and learn
	 * what the move proved - all or none.
	 *
	 * <p>
	 * The fact is recorded under the identity the operation reserved before the
	 * file was touched, so an attempt that has already done this finds the fact
	 * already there rather than writing a second one.
	 *
	 * @param operation the movement prepared before the file moved, still pending
	 */
	@Transactional
	public void persistQuarantine(long executionId, PreparedMovement operation, CatalogFile catalogFile, Path original,
			Path quarantine, MoveBaseline moved) {
		AppliedLocationChange applied = catalogLocationWriter.quarantine(new LocationChange(catalogFile.getId(),
				operation.catalogEventPublicId(), original, quarantine, provenance()));

		settle(executionId, operation, catalogFile, applied, moved);
	}

	/**
	 * The file is back in the library: record the fact, settle the operation and
	 * learn what the move proved - all or none.
	 *
	 * <p>
	 * The quarantine operation that put the file there is deliberately untouched.
	 * It moved the file, which remains true, and a restore is not its reversal -
	 * the destination may not even be where the file came from. Marking it undone
	 * would rewrite one operation's record with another operation's outcome.
	 *
	 * @param operation the restore movement, prepared before the file moved
	 */
	@Transactional
	public void persistRestore(long executionId, PreparedMovement operation, CatalogFile catalogFile, Path quarantine,
			Path destination, MoveBaseline moved) {
		AppliedLocationChange applied = catalogLocationWriter.restore(new LocationChange(catalogFile.getId(),
				operation.catalogEventPublicId(), quarantine, destination, provenance()));

		settle(executionId, operation, catalogFile, applied, moved);
	}

	private CatalogFactProvenance provenance() {
		return new CatalogFactProvenance(Instant.now(clock), CatalogEventSources.QUARANTINE,
				CatalogEventEvidence.NIMBUS_OPERATION, null);
	}

	/**
	 * Where the file is now is copied onto the entry the caller holds, so whatever
	 * it does with that entry next reads the placement the door wrote rather than
	 * the one it read before.
	 */
	private void settle(long executionId, PreparedMovement operation, CatalogFile catalogFile,
			AppliedLocationChange applied, MoveBaseline moved) {
		catalogFile.getLocation().placedAt(applied.currentPath(), applied.pathKey(), applied.currentFolder());

		movementWriter.markMoved(executionId, List.of(operation.movementPublicId()));

		learn(catalogFile, moved);
	}

	/**
	 * The digest the secure move already proved, handed to the one place that
	 * decides what it means. No file is read again: the move read it twice to
	 * verify itself, and this is that answer rather than a new one.
	 */
	private void learn(CatalogFile catalogFile, MoveBaseline moved) {
		if (moved == null) {
			return;
		}

		contentReconciliation.reconcileFromDigest(catalogFile, moved.sha256(), moved.sizeBytes(),
				CatalogEventSources.QUARANTINE, Instant.now(clock));
	}
}