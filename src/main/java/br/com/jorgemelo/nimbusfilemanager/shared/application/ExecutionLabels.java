package br.com.jorgemelo.nimbusfilemanager.shared.application;

import java.util.EnumMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionPhaseType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionStatus;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExternalToolCategory;
import br.com.jorgemelo.nimbusfilemanager.shared.i18n.LocalizedComponent;

/**
 * Single localization point for execution type and status labels, shared by the
 * execution read model ({@code ExecutionMapper}) and the statistics screens,
 * which render raw telemetry projections and need the same labels by enum. The
 * switches use literal bundle keys (not a computed prefix + enum name) so every
 * key stays visible to the i18n key-parity test.
 */
@Component
public class ExecutionLabels extends LocalizedComponent {

	public String type(ExecutionType type) {
		return switch (type) {
		case INVENTORY -> message("backend.execution.type.INVENTORY");
		case ORGANIZATION -> message("backend.execution.type.ORGANIZATION");
		case ORGANIZATION_PREVIEW -> message("backend.execution.type.ORGANIZATION_PREVIEW");
		case UNDO -> message("backend.execution.type.UNDO");
		case QUARANTINE_RESTORE -> message("backend.execution.type.QUARANTINE_RESTORE");
		case QUARANTINE_PURGE -> message("backend.execution.type.QUARANTINE_PURGE");
		case QUARANTINE_CLEANUP -> message("backend.execution.type.QUARANTINE_CLEANUP");
		case DEDUP_DELETE -> message("backend.execution.type.DEDUP_DELETE");
		case RECONCILE -> message("backend.execution.type.RECONCILE");
		case CONVERSION -> message("backend.execution.type.CONVERSION");
		case EXPLORER_RENAME -> message("backend.execution.type.EXPLORER_RENAME");
		case EXPLORER_QUARANTINE -> message("backend.execution.type.EXPLORER_QUARANTINE");
		case EXPLORER_DELETE -> message("backend.execution.type.EXPLORER_DELETE");
		case CATALOG_PURGE -> message("backend.execution.type.CATALOG_PURGE");
		case LIBRARY_SWITCH -> message("backend.execution.type.LIBRARY_SWITCH");
		case SIMILARITY_PHOTO -> message("backend.execution.type.SIMILARITY_PHOTO");
		case SIMILARITY_VIDEO -> message("backend.execution.type.SIMILARITY_VIDEO");
		case FINGERPRINT_PHOTO -> message("backend.execution.type.FINGERPRINT_PHOTO");
		case FINGERPRINT_VIDEO -> message("backend.execution.type.FINGERPRINT_VIDEO");
		case METADATA_REBUILD -> message("backend.execution.type.METADATA_REBUILD");
		case CONTENT_VERIFICATION -> message("backend.execution.type.CONTENT_VERIFICATION");
		case LOCATION_REBUILD -> message("backend.execution.type.LOCATION_REBUILD");
		case GEO_DATASET_UPDATE -> message("backend.execution.type.GEO_DATASET_UPDATE");
		};
	}

	public String status(ExecutionStatus status) {
		return switch (status) {
		case PENDING -> message("backend.execution.status.pending");
		case RUNNING -> message("backend.execution.status.running");
		case FINISHED -> message("backend.execution.status.finished");
		case FINISHED_WITH_ERRORS -> message("backend.execution.status.finishedWithErrors");
		case INTERRUPTED -> message("backend.execution.status.interrupted");
		case ERROR -> message("backend.execution.status.error");
		case CANCELLED -> message("backend.execution.status.cancelled");
		case REJECTED -> message("backend.execution.status.rejected");
		};
	}

	/**
	 * The badge tone of a status, decided once for every screen. Each screen used
	 * to map it on its own, and a cancelled run read as an error on one, as
	 * nothing on another and as information on a third.
	 */
	public String statusTone(ExecutionStatus status) {
		return switch (status) {
		case FINISHED -> "ok";
		case FINISHED_WITH_ERRORS, INTERRUPTED, REJECTED -> "warn";
		case PENDING, RUNNING, CANCELLED -> "info";
		case ERROR -> "error";
		};
	}

	private String phase(ExecutionPhaseType phase) {
		return switch (phase) {
		case SCAN_COUNT -> message("enum.executionPhaseType.SCAN_COUNT");
		case CACHE_CHECK -> message("enum.executionPhaseType.CACHE_CHECK");
		case EXTRACTION -> message("enum.executionPhaseType.EXTRACTION");
		case PERSISTENCE -> message("enum.executionPhaseType.PERSISTENCE");
		case PLAN -> message("enum.executionPhaseType.PLAN");
		case MOVEMENT -> message("enum.executionPhaseType.MOVEMENT");
		case RECONCILE -> message("enum.executionPhaseType.RECONCILE");
		};
	}

	private String category(ExternalToolCategory category) {
		return switch (category) {
		case FFMPEG_PHOTO_HASH -> message("enum.externalToolCategory.FFMPEG_PHOTO_HASH");
		case FFMPEG_VIDEO_FRAME -> message("enum.externalToolCategory.FFMPEG_VIDEO_FRAME");
		case FFPROBE_VIDEO -> message("enum.externalToolCategory.FFPROBE_VIDEO");
		case FFMPEG_TRANSCODE -> message("enum.externalToolCategory.FFMPEG_TRANSCODE");
		};
	}

	/**
	 * What the activity banner says about everything other than the execution it
	 * is drawing - {@code null} when that one is all there is.
	 *
	 * <p>
	 * Two numbers rather than one, because they are different facts and the
	 * banner used to add them up and call the total "in progress": a queue of five
	 * behind one inventory read as six inventories running at once, which is not
	 * something this application can even do. Composed here rather than in the
	 * page because which of the two an execution is in is a question about the
	 * domain, and the page is not allowed to answer it.
	 */
	public String othersInFlight(int running, int queued) {
		if (running <= 0 && queued <= 0) {
			return null;
		}

		if (running <= 0) {
			return message("backend.execution.activity.othersQueued", queued);
		}

		if (queued <= 0) {
			return message("backend.execution.activity.othersRunning", running);
		}

		return message("backend.execution.activity.othersJoined",
				message("backend.execution.activity.othersRunning", running),
				message("backend.execution.activity.othersQueued", queued));
	}

	/** Every type label by enum, for views that render raw telemetry rows. */
	public Map<ExecutionType, String> types() {
		Map<ExecutionType, String> labels = new EnumMap<>(ExecutionType.class);

		for (ExecutionType type : ExecutionType.values()) {
			labels.put(type, type(type));
		}

		return labels;
	}

	/** The status of a run somebody asked to stop that has not stopped yet. */
	public String cancelling() {
		return message("backend.activity.cancelling");
	}

	/**
	 * How the message of a finished run is shown: a run that ended with errors or
	 * was cut short reads as an error, a refused one as a warning, a cancelled one
	 * plainly, and anything else as done.
	 */
	public String messageTone(ExecutionStatus status) {
		return switch (status) {
		case ERROR, FINISHED_WITH_ERRORS, INTERRUPTED -> "error";
		case REJECTED -> "warn";
		case CANCELLED -> "";
		case PENDING, RUNNING, FINISHED -> "ok";
		};
	}

	/** Every status tone by enum, beside {@link #statuses()} for the same rows. */
	public Map<ExecutionStatus, String> statusTones() {
		Map<ExecutionStatus, String> tones = new EnumMap<>(ExecutionStatus.class);

		for (ExecutionStatus status : ExecutionStatus.values()) {
			tones.put(status, statusTone(status));
		}

		return tones;
	}

	/** Every status label by enum, for views that render raw telemetry rows. */
	public Map<ExecutionStatus, String> statuses() {
		Map<ExecutionStatus, String> labels = new EnumMap<>(ExecutionStatus.class);

		for (ExecutionStatus status : ExecutionStatus.values()) {
			labels.put(status, status(status));
		}

		return labels;
	}

	/**
	 * Every external-tool label by enum, so the per-category costs on the
	 * Statistics screen are named by the backend rather than translated in the
	 * page.
	 */
	public Map<ExternalToolCategory, String> externalToolCategories() {
		Map<ExternalToolCategory, String> labels = new EnumMap<>(ExternalToolCategory.class);

		for (ExternalToolCategory category : ExternalToolCategory.values()) {
			labels.put(category, category(category));
		}

		return labels;
	}

	/** Every phase label by enum, for views that render raw telemetry phases. */
	public Map<ExecutionPhaseType, String> phases() {
		Map<ExecutionPhaseType, String> labels = new EnumMap<>(ExecutionPhaseType.class);

		for (ExecutionPhaseType phase : ExecutionPhaseType.values()) {
			labels.put(phase, phase(phase));
		}

		return labels;
	}
}