package br.com.jorgemelo.nimbusfilemanager.shared.domain.model;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.LifecycleStatus;

/**
 * What the entity can say about {@code lifecycle_status}: the three
 * mutually-exclusive states it reads.
 *
 * <p>
 * Changing between them is not here, and its absence is the point. Every
 * transition is a fact with a moment, a source and a place in the file's
 * history, written by the door that records it; an entity method that changed
 * the column would be a second way to reach the same state carrying none of
 * that - and the database refuses it.
 */
class CatalogFileLifecycleTest {

	@Test
	void builderDefaultsToActive() {
		Assertions.assertThat(CatalogFile.builder().build().getLifecycleStatus()).isEqualTo(LifecycleStatus.ACTIVE);
	}

	@Test
	void statePredicatesAreMutuallyExclusive() {
		CatalogFile active = CatalogFile.builder().lifecycleStatus(LifecycleStatus.ACTIVE).build();
		CatalogFile missing = CatalogFile.builder().lifecycleStatus(LifecycleStatus.MISSING).build();
		CatalogFile deleted = CatalogFile.builder().lifecycleStatus(LifecycleStatus.DELETED).build();

		Assertions.assertThat(active.isActive()).isTrue();
		Assertions.assertThat(active.isMissing()).isFalse();
		Assertions.assertThat(active.isDeleted()).isFalse();

		Assertions.assertThat(missing.isMissing()).isTrue();
		Assertions.assertThat(missing.isActive()).isFalse();

		Assertions.assertThat(deleted.isDeleted()).isTrue();
		Assertions.assertThat(deleted.isActive()).isFalse();
	}
}