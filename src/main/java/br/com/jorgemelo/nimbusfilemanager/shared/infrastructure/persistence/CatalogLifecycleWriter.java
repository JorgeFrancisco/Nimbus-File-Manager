package br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.persistence;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import br.com.jorgemelo.nimbusfilemanager.shared.application.dto.CatalogFactProvenance;
import br.com.jorgemelo.nimbusfilemanager.shared.util.UuidV7;
import jakarta.persistence.EntityManager;

/**
 * The doors for the facts about a whole file: that it was catalogued, lost,
 * removed, met again, or purged.
 *
 * <p>
 * One statement for the whole batch, because a drive going offline takes a
 * library with it - and one fact per file inside it, because a history is read
 * one photo at a time. The identities are minted here rather than by the
 * database: they are UUIDv7, which carry the moment they were made, and the
 * ordering that buys is worth more than saving a round trip.
 *
 * <p>
 * Each door reads the tables directly, so whatever the caller still has pending
 * through JPA must be flushed first: a file inserted and not yet flushed is a
 * file the door cannot see.
 */
@Repository
public class CatalogLifecycleWriter {

	private static final String MARK_MISSING = """
			SELECT mark_catalog_files_missing(CAST(:catalogFileIds AS bigint[]), CAST(:eventIds AS uuid[]),
			     ROW(CAST(:occurredAt AS timestamptz), CAST(:source AS text), CAST(:evidenceKind AS text),
			         NULL, NULL, NULL)::catalog_fact_provenance)
			""";

	private static final String MARK_DELETED = """
			SELECT mark_catalog_files_deleted(CAST(:catalogFileIds AS bigint[]), CAST(:eventIds AS uuid[]),
			     ROW(CAST(:occurredAt AS timestamptz), CAST(:source AS text), CAST(:evidenceKind AS text),
			         NULL, NULL, NULL)::catalog_fact_provenance)
			""";

	private static final String CATALOGUE = """
			SELECT catalogue_catalog_files(CAST(:catalogFileIds AS bigint[]), CAST(:eventIds AS uuid[]),
			     ROW(CAST(:occurredAt AS timestamptz), CAST(:source AS text), CAST(:evidenceKind AS text),
			         NULL, NULL, NULL)::catalog_fact_provenance)
			""";

	private static final String PURGE = """
			SELECT purge_catalog_files(CAST(:catalogFileIds AS bigint[]), CAST(:eventIds AS uuid[]),
			     ROW(CAST(:occurredAt AS timestamptz), CAST(:source AS text), CAST(:evidenceKind AS text),
			         NULL, NULL, NULL)::catalog_fact_provenance)
			""";

	private static final String REAPPEAR = """
			SELECT reappear_catalog_files(CAST(:catalogFileIds AS bigint[]), CAST(:eventIds AS uuid[]),
			     ROW(CAST(:occurredAt AS timestamptz), CAST(:source AS text), CAST(:evidenceKind AS text),
			         NULL, NULL, NULL)::catalog_fact_provenance)
			""";

	private final NamedParameterJdbcTemplate jdbcTemplate;
	private final EntityManager entityManager;

	public CatalogLifecycleWriter(NamedParameterJdbcTemplate jdbcTemplate, EntityManager entityManager) {
		this.jdbcTemplate = jdbcTemplate;
		this.entityManager = entityManager;
	}

	/**
	 * Records that files were catalogued: the first fact of each, saying where it
	 * was found and what it held. A file inserted without it is refused when its
	 * transaction commits.
	 *
	 * @return how many were catalogued now; one that already has a history is not
	 * catalogued twice
	 */
	public int catalogue(List<Long> catalogFileIds, CatalogFactProvenance provenance) {
		if (catalogFileIds.isEmpty()) {
			return 0;
		}

		return jdbcTemplate.queryForObject(CATALOGUE, parameters(catalogFileIds, provenance), Integer.class);
	}

	/**
	 * @return how many files actually changed state, which is not how many were
	 * asked about: one already missing, or deliberately removed, is left alone and
	 * produces no fact
	 */
	public int markMissing(List<Long> catalogFileIds, CatalogFactProvenance provenance) {
		if (catalogFileIds.isEmpty()) {
			return 0;
		}

		return jdbcTemplate.queryForObject(MARK_MISSING, parameters(catalogFileIds, provenance), Integer.class);
	}

	/**
	 * Records that the user removed these files for good.
	 *
	 * @return how many actually changed state. A folder deleted twice transitions
	 * nothing the second time, so the count is what happened rather than what was
	 * asked for
	 */
	public int markDeleted(List<Long> catalogFileIds, CatalogFactProvenance provenance) {
		if (catalogFileIds.isEmpty()) {
			return 0;
		}

		return jdbcTemplate.queryForObject(MARK_DELETED, parameters(catalogFileIds, provenance), Integer.class);
	}

	/**
	 * Records that files the catalog had lost or removed were met again where it
	 * placed them, and counts them again. The door decides which of them that is
	 * true of: a file already present is left alone and produces no fact.
	 */
	public int reappear(List<Long> catalogFileIds, CatalogFactProvenance provenance) {
		if (catalogFileIds.isEmpty()) {
			return 0;
		}

		return jdbcTemplate.queryForObject(REAPPEAR, parameters(catalogFileIds, provenance), Integer.class);
	}

	/**
	 * Removes files from the catalog for good, after recording that they were
	 * purged. Everything that cascades from a file goes with it; its history does
	 * not, and is what remains to say it existed.
	 *
	 * <p>
	 * The only door that removes rows the persistence context may be holding, so
	 * it settles with the context on both sides: what is pending is written
	 * first, and what was loaded is forgotten after - an entry for a row that no
	 * longer exists is one that a later read would return and a later flush would
	 * fail on.
	 *
	 * @return how many were purged now; one already gone is not purged twice
	 */
	public int purge(List<Long> catalogFileIds, CatalogFactProvenance provenance) {
		if (catalogFileIds.isEmpty()) {
			return 0;
		}

		// Outside a transaction there is no context to settle with: every read
		// before and after is a fresh one of its own.
		boolean holdsAContext = entityManager.isJoinedToTransaction();

		if (holdsAContext) {
			entityManager.flush();
		}

		// The function answers with a count on every path, never with no row.
		int purged = Objects.requireNonNull(
				jdbcTemplate.queryForObject(PURGE, parameters(catalogFileIds, provenance), Integer.class));

		if (holdsAContext) {
			entityManager.clear();
		}

		return purged;
	}

	/**
	 * The identities are minted here rather than by the database, for the reason
	 * every other fact in this schema is: a UUIDv7 carries the time it was made, and
	 * a value generated down there would be a v4 - the ordering the catalog reads
	 * its history by, thrown away at the last step.
	 */
	private static MapSqlParameterSource parameters(List<Long> catalogFileIds, CatalogFactProvenance provenance) {
		UUID[] eventIds = new UUID[catalogFileIds.size()];

		for (int index = 0; index < eventIds.length; index++) {
			eventIds[index] = UuidV7.generate();
		}

		return new MapSqlParameterSource().addValue("catalogFileIds", catalogFileIds.toArray(Long[]::new))
				.addValue("eventIds", eventIds)
				.addValue("occurredAt", OffsetDateTime.ofInstant(provenance.occurredAt(), ZoneOffset.UTC))
				.addValue("source", provenance.source()).addValue("evidenceKind", provenance.evidence());
	}
}