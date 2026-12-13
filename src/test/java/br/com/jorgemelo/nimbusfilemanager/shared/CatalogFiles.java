package br.com.jorgemelo.nimbusfilemanager.shared;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.jorgemelo.nimbusfilemanager.shared.application.dto.CatalogFactProvenance;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.FileType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.LifecycleStatus;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.PathFlavor;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.CatalogFile;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.CatalogFileLocation;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.CatalogFileLocationRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.CatalogFileRepository;
import br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.persistence.CatalogLifecycleWriter;
import br.com.jorgemelo.nimbusfilemanager.shared.util.PathUtils;

/**
 * Catalogued files for tests, said the way the catalog says them.
 *
 * <p>
 * Where a file is stopped being a column on the file and became a row of its
 * own, so a test that wants "a catalogued photograph at this path" now has two
 * objects to build and to point at each other. Dozens of tests were doing that
 * by hand, and the ones written before the change were doing something else
 * entirely - naming a path in a field the entity no longer has.
 *
 * <p>
 * These build the pair. Nothing here is a shortcut around the model: the
 * location carries the flavor of the path it was given and the canonical
 * spelling is left to the database, exactly as production does it.
 */
public final class CatalogFiles {

	/** A catalogued file living at this path, with everything else left plain. */
	public static CatalogFile at(Path path) {
		return at(null, path);
	}

	public static CatalogFile at(Long id, Path path) {
		return located(CatalogFile.builder().id(id).catalogFilePublicId(UUID.randomUUID()).extension("jpg")
				.sizeBytes(1024L).fileType(FileType.PHOTO).lifecycleStatus(LifecycleStatus.ACTIVE)
				.modifiedAt(Instant.EPOCH).importedAt(Instant.EPOCH).build(), path);
	}

	/**
	 * Puts an already-built file at a path.
	 *
	 * <p>
	 * For the tests that care about the other fields and only need the placement
	 * wired: build the file however the test needs it and hand it here.
	 */
	public static CatalogFile located(CatalogFile file, Path path) {
		Path absolute = path.toAbsolutePath().normalize();

		file.setLocation(CatalogFileLocation.builder().catalogFile(file).currentPath(PathUtils.normalize(absolute))
				.pathFlavor(PathFlavor.of(absolute)).updatedAt(Instant.EPOCH).build());

		return file;
	}

	public static CatalogFile located(CatalogFile file, String path) {
		return located(file, Path.of(path));
	}

	/**
	 * A file catalogued for the first time, written down the way the pass that
	 * catalogues one writes it: the file, the placement it was found at, and the
	 * fact that it was catalogued.
	 *
	 * <p>
	 * The aggregate does not carry its placement to the database - saving a file is
	 * not how a file moves - so a test that wants a catalogued file on record has
	 * to say all three, in the order production says them. This is that, and only
	 * that: there is deliberately no version of it that takes a new path for a
	 * file already on record, because moving one is the doors' to do and leaves a
	 * fact behind.
	 */
	public static CatalogFile catalogued(CatalogFileRepository files, CatalogFileLocationRepository placements,
			CatalogLifecycleWriter facts, Path path) {
		return catalogued(files, placements, facts, at(null, path));
	}

	/**
	 * The same, for a test that runs outside a transaction of its own - one that
	 * commits, because what it proves survives a boundary.
	 *
	 * <p>
	 * The two writes have to share a transaction: a file saved in one of its own is
	 * detached by the time its placement is written, and a placement takes its
	 * identity from the file it places. Production has that transaction already;
	 * these tests have to say it out loud.
	 */
	public static CatalogFile catalogued(TransactionTemplate transaction, CatalogFileRepository files,
			CatalogFileLocationRepository placements, CatalogLifecycleWriter facts, Path path) {
		return transaction.execute(_ -> catalogued(files, placements, facts, path));
	}

	/** The same, for a test that built the file itself. */
	public static CatalogFile catalogued(TransactionTemplate transaction, CatalogFileRepository files,
			CatalogFileLocationRepository placements, CatalogLifecycleWriter facts, CatalogFile file) {
		return transaction.execute(_ -> catalogued(files, placements, facts, file));
	}

	/**
	 * The same, for a test that built the file itself.
	 *
	 * <p>
	 * A file built as MISSING or DELETED is catalogued as found and then taken
	 * there by the door that records it, stamped with the moment the test asked
	 * for: a file never enters the catalog already lost, and a test that wants one
	 * gets it the way production does.
	 */
	public static CatalogFile catalogued(CatalogFileRepository files, CatalogFileLocationRepository placements,
			CatalogLifecycleWriter facts, CatalogFile file) {
		LifecycleStatus wanted = file.getLifecycleStatus();
		Instant since = file.getLifecycleChangedAt() == null ? Instant.EPOCH : file.getLifecycleChangedAt();

		if (wanted != LifecycleStatus.ACTIVE) {
			heldAs(file, LifecycleStatus.ACTIVE, null);
		}

		CatalogFileLocation placement = file.getLocation();

		// The file goes in on its own and the placement follows it, which is the order
		// the catalogue pass uses and the only one that works without an ambient
		// transaction: a save that flushes while the aggregate still names a placement
		// nobody has written is the one thing the mapping no longer does for anybody.
		file.setLocation(null);

		CatalogFile saved = files.save(file);

		placement.setCatalogFile(saved);

		placements.save(placement);

		// Flushed once both are written, never between them: what follows in these
		// tests is usually native SQL, and a row Hibernate is still holding is a row
		// the database has not got.
		placements.flush();

		saved.setLocation(placement);

		List<Long> id = List.of(saved.getId());

		facts.catalogue(id, provenance(since));

		if (wanted == LifecycleStatus.MISSING) {
			facts.markMissing(id, provenance(since));
		} else if (wanted == LifecycleStatus.DELETED) {
			facts.markDeleted(id, provenance(since));
		}

		if (wanted != LifecycleStatus.ACTIVE) {
			// What the door wrote, said to the entry the test holds. Neither column is
			// ever written back from the entity, so this only keeps the two in step.
			heldAs(saved, wanted, since);
		}

		return saved;
	}

	/**
	 * Files leaving the catalog for good, the one way a file can: through the
	 * purge door, which records that they were purged and lets the cascade take
	 * what hangs from them. Whatever the session still holds is written first, so
	 * the door sees the rows the test thinks it has.
	 */
	public static int purged(CatalogFileRepository files, CatalogLifecycleWriter facts, Long... ids) {
		files.flush();

		return facts.purge(List.of(ids), provenance(Instant.now()));
	}

	/** Every file in the catalog, for a test that cleans up after itself. */
	public static int purgedAll(CatalogFileRepository files, CatalogLifecycleWriter facts) {
		return purged(files, facts, files.findAll().stream().map(CatalogFile::getId).toArray(Long[]::new));
	}

	/**
	 * A catalogued file the catalog has since lost, through the door that says so,
	 * as of the moment given - which is the clock the retention counts from.
	 */
	public static void lostSince(CatalogLifecycleWriter facts, CatalogFile file, Instant since) {
		facts.markMissing(List.of(file.getId()), provenance(since));

		heldAs(file, LifecycleStatus.MISSING, since);
	}

	/** A catalogued file removed by the user, through the door that says so. */
	public static void removedSince(CatalogLifecycleWriter facts, CatalogFile file, Instant since) {
		facts.markDeleted(List.of(file.getId()), provenance(since));

		heldAs(file, LifecycleStatus.DELETED, since);
	}

	/**
	 * A lost or removed file met again where the catalog had it, through the door
	 * that says so.
	 */
	public static void foundAgain(CatalogLifecycleWriter facts, CatalogFile file) {
		Instant now = Instant.now();

		facts.reappear(List.of(file.getId()), provenance(now));

		heldAs(file, LifecycleStatus.ACTIVE, now);
	}

	/**
	 * Gives an entry the test holds the lifecycle a door wrote, or would have
	 * written, to its row. The entity has no setter for these columns, so that no
	 * code can believe it changed one when the mapping never writes it back; a
	 * fixture keeping its own copy in step is the one place that may.
	 */
	public static void heldAs(CatalogFile file, LifecycleStatus status, Instant since) {
		ReflectionTestUtils.setField(file, "lifecycleStatus", status);
		ReflectionTestUtils.setField(file, "lifecycleChangedAt", since);
	}

	/** Facts written by a test fixture rather than by a feature of the product. */
	private static CatalogFactProvenance provenance(Instant occurredAt) {
		return new CatalogFactProvenance(occurredAt, "TEST", "NIMBUS_OPERATION", null);
	}

	private CatalogFiles() {
	}
}