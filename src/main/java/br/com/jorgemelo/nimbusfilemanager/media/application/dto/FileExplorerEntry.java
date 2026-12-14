package br.com.jorgemelo.nimbusfilemanager.media.application.dto;

import java.time.LocalDateTime;
import java.util.UUID;

import br.com.jorgemelo.nimbusfilemanager.shared.util.FileTypeIcon;

public record FileExplorerEntry(

		String name,

		String path,

		boolean directory,

		boolean missing,

		boolean registered,

		String fileType,

		boolean image,

		boolean video,

		boolean pdf,

		boolean text,

		boolean audio,

		String previewUrl,

		Long sizeBytes,

		LocalDateTime modifiedAt,

		String modifiedAtLabel,

		Long catalogFileId,

		UUID mediaPublicId) {

	public String iconClass() {
		if (missing) {
			return "bi-question-circle missing";
		}

		if (directory) {
			return "bi-folder-fill folder";
		}

		return FileTypeIcon.iconClass(fileType);
	}

	/**
	 * What the menu offers for this entry. A folder has nothing to download, and
	 * an entry missing from disk has nothing left to download, rename or delete -
	 * only the catalog record, which the reconcile of the folder takes care of.
	 */
	public boolean canDownload() {
		return !directory && !missing;
	}

	public boolean canRename() {
		return !missing;
	}

	public boolean canDelete() {
		return !missing;
	}

	/**
	 * Erasing a folder takes everything under it, so the amount at stake is
	 * counted and stated before the button that cannot be undone.
	 */
	public boolean countsContentsBeforeDeleting() {
		return directory;
	}

	/**
	 * The inventory state shown next to the entry, or {@code null} for a folder.
	 */
	public String statusKey() {
		if (missing) {
			return "files.status.missing";
		}

		if (directory) {
			return null;
		}

		return registered ? "files.status.cataloged" : "files.status.notCataloged";
	}

	public String statusTone() {
		return registered && !missing ? "ok" : "warn";
	}

	/**
	 * The type as a name in the user's language, or {@code null} when the type is
	 * one the application has no name for and the extension is the best label.
	 * A missing file keeps its type: the state column already says it is gone.
	 */
	public String typeLabelKey() {
		if (directory) {
			return "filetype.folder";
		}

		String key = FileTypeIcon.iconLabelKey(fileType);

		return "filetype.generic".equals(key) ? null : key;
	}

	public String iconLabelKey() {
		if (missing) {
			return "filetype.missing";
		}

		if (directory) {
			return "filetype.folder";
		}

		return FileTypeIcon.iconLabelKey(fileType);
	}
}