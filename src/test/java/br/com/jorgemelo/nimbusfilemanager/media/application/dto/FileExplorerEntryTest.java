package br.com.jorgemelo.nimbusfilemanager.media.application.dto;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

class FileExplorerEntryTest {

	@Test
	void shouldResolveSpecialStatesAndEveryIconFamily() {
		assertEntry(null, false, true, "bi-question-circle missing", "filetype.missing");
		assertEntry(null, true, false, "bi-folder-fill folder", "filetype.folder");
		assertEntry("pdf", false, false, "bi-file-earmark-pdf-fill pdf", "filetype.pdf");
		assertEntry("docx", false, false, "bi-file-earmark-word-fill word", "filetype.word");
		assertEntry("csv", false, false, "bi-file-earmark-spreadsheet-fill excel", "filetype.excel");
		assertEntry("pptx", false, false, "bi-file-earmark-slides-fill powerpoint", "filetype.powerpoint");
		assertEntry("zip", false, false, "bi-file-earmark-zip-fill archive", "filetype.zip");
		assertEntry("rar", false, false, "bi-file-earmark-zip-fill archive", "filetype.rar");
		assertEntry("7z", false, false, "bi-file-earmark-zip-fill archive", "filetype.sevenZip");
		assertEntry(" mp3 ", false, false, "bi-file-earmark-music-fill audio", "filetype.audio");
		assertEntry("mp4", false, false, "bi-file-earmark-play-fill video", "filetype.video");
		assertEntry("jpeg", false, false, "bi-file-earmark-image-fill image", "filetype.image");
		assertEntry("json", false, false, "bi-file-earmark-text-fill text", "filetype.text");
		assertEntry(null, false, false, "bi-file-earmark-fill generic", "filetype.generic");
	}

	@Test
	void aFileOnDiskOffersEveryAction() {
		FileExplorerEntry file = entry("JPG", false, false, true);

		Assertions.assertThat(file.canDownload()).isTrue();
		Assertions.assertThat(file.canRename()).isTrue();
		Assertions.assertThat(file.canDelete()).isTrue();
		Assertions.assertThat(file.countsContentsBeforeDeleting()).isFalse();
	}

	@Test
	void aFolderHasNothingToDownloadAndCountsWhatADeletionTakes() {
		FileExplorerEntry folder = entry("FOLDER", true, false, false);

		Assertions.assertThat(folder.canDownload()).isFalse();
		Assertions.assertThat(folder.canRename()).isTrue();
		Assertions.assertThat(folder.countsContentsBeforeDeleting()).isTrue();
	}

	/** Only the catalog record is left, and the reconcile takes care of it. */
	@Test
	void aMissingFileOffersNothingThatTouchesTheDisk() {
		FileExplorerEntry missing = entry("PHOTO", false, true, true);

		Assertions.assertThat(missing.canDownload()).isFalse();
		Assertions.assertThat(missing.canRename()).isFalse();
		Assertions.assertThat(missing.canDelete()).isFalse();
	}

	@Test
	void theStateComesWithItsTone() {
		Assertions.assertThat(entry("JPG", false, false, true).statusKey()).isEqualTo("files.status.cataloged");
		Assertions.assertThat(entry("JPG", false, false, true).statusTone()).isEqualTo("ok");
		Assertions.assertThat(entry("JPG", false, false, false).statusKey()).isEqualTo("files.status.notCataloged");
		Assertions.assertThat(entry("JPG", false, false, false).statusTone()).isEqualTo("warn");
		Assertions.assertThat(entry("PHOTO", false, true, true).statusKey()).isEqualTo("files.status.missing");
		Assertions.assertThat(entry("PHOTO", false, true, true).statusTone()).isEqualTo("warn");
		Assertions.assertThat(entry("FOLDER", true, false, false).statusKey()).isNull();
	}

	/**
	 * A known type reads as a name; one the application has no name for keeps its
	 * extension, which says more than "file".
	 */
	@Test
	void theTypeReadsAsANameWhenThereIsOne() {
		Assertions.assertThat(entry("PHOTO", false, true, true).typeLabelKey()).isEqualTo("filetype.image");
		Assertions.assertThat(entry("FOLDER", true, false, false).typeLabelKey()).isEqualTo("filetype.folder");
		Assertions.assertThat(entry("PSD", false, false, false).typeLabelKey()).isNull();
	}

	private FileExplorerEntry entry(String type, boolean directory, boolean missing, boolean registered) {
		return new FileExplorerEntry("name", "path", directory, missing, registered, type, false, false, false, false,
				false, null, null, null, null, null, null);
	}

	private void assertEntry(String type, boolean directory, boolean missing, String icon, String labelKey) {
		FileExplorerEntry entry = new FileExplorerEntry("name", "path", directory, missing, false, type, false, false,
				false, false, false, null, null, null, null, null, null);

		Assertions.assertThat(entry.iconClass()).isEqualTo(icon);
		Assertions.assertThat(entry.iconLabelKey()).isEqualTo(labelKey);
	}
}