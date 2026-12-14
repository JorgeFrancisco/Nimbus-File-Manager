package br.com.jorgemelo.nimbusfilemanager.quarantine.application.dto;

import java.time.LocalDateTime;
import java.util.UUID;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

/** Where an item stands for a restore, decided once for the screen. */
class QuarantineItemResponseTest {

	@Test
	void aFileReadyToGoBackCanBeRestored() {
		QuarantineItemResponse item = item(true, true, false);

		Assertions.assertThat(item.canRestore()).isTrue();
		Assertions.assertThat(item.restoreStateKey()).isEqualTo("quarantine.status.ready");
		Assertions.assertThat(item.restoreStateTone()).isEqualTo("ok");
	}

	@Test
	void aFileGoneFromTheQuarantineFolderHasNothingToGiveBack() {
		QuarantineItemResponse item = item(false, true, false);

		Assertions.assertThat(item.canRestore()).isFalse();
		Assertions.assertThat(item.restoreStateKey()).isEqualTo("quarantine.status.absent");
		Assertions.assertThat(item.restoreStateTone()).isEqualTo("error");
	}

	/** Both still restore, through a question the restore itself asks. */
	@Test
	void aMissingOriginOrACollisionIsAWarningThatStillRestores() {
		Assertions.assertThat(item(true, false, false).restoreStateKey()).isEqualTo("quarantine.status.originGone");
		Assertions.assertThat(item(true, false, false).restoreStateTone()).isEqualTo("warn");
		Assertions.assertThat(item(true, true, true).restoreStateKey()).isEqualTo("quarantine.status.conflict");
		Assertions.assertThat(item(true, true, true).restoreStateTone()).isEqualTo("warn");
		Assertions.assertThat(item(true, false, true).canRestore()).isTrue();
	}

	private QuarantineItemResponse item(boolean present, boolean originExists, boolean conflict) {
		return new QuarantineItemResponse(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "a.jpg",
				"C:/lib/a.jpg", "C:/lib", "C:/trash/a.jpg", "C:/trash", 1L, "1 B", LocalDateTime.now(), present,
				originExists, conflict, "PHOTO", "icon", "filetype.image", true, false, false, false, false, null);
	}
}