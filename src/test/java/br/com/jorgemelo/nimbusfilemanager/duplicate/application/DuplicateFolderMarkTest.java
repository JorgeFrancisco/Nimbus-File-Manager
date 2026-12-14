package br.com.jorgemelo.nimbusfilemanager.duplicate.application;

import java.util.List;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.FolderMarkMember;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.FolderMarkRequest;

class DuplicateFolderMarkTest {

	private static final String HERE = "D:\\photos\\2024";
	private static final String ELSEWHERE = "D:\\backup";

	private final DuplicateFolderMark folderMark = new DuplicateFolderMark();

	/**
	 * Marking a folder picks its deletion candidates and spares the keep - and
	 * where the mark completes a group, the recommended keep ticked earlier is
	 * released.
	 */
	@Test
	void markingAFolderTicksItsCandidatesInEveryGroup() {
		List<FolderMarkMember> members = List.of(member("1", "a", HERE, true, false),
				member("2", "a", ELSEWHERE, false, false), member("3", "b", HERE, false, false),
				member("4", "b", ELSEWHERE, true, true));

		Assertions.assertThat(folderMark.apply(new FolderMarkRequest("all", HERE, null, members)))
				.containsExactly("3");
	}

	/** A group mark stays inside its group. */
	@Test
	void aGroupMarkLeavesTheOtherGroupsAlone() {
		List<FolderMarkMember> members = List.of(member("1", "a", HERE, false, false),
				member("2", "a", ELSEWHERE, true, false), member("3", "b", HERE, false, false),
				member("4", "b", ELSEWHERE, true, false));

		Assertions.assertThat(folderMark.apply(new FolderMarkRequest("group", HERE, "a", members)))
				.containsExactly("1");
	}

	/**
	 * Replacing selects exactly the folder's files - but when that would tick
	 * every copy of a group, the recommended keep is spared so a survivor stays.
	 */
	@Test
	void replacingNeverTicksAWholeGroup() {
		List<FolderMarkMember> members = List.of(member("1", "a", HERE, true, false),
				member("2", "a", HERE, false, false), member("3", "b", HERE, false, false),
				member("4", "b", ELSEWHERE, true, true));

		Assertions.assertThat(folderMark.apply(new FolderMarkRequest("replace", HERE, null, members)))
				.as("group a keeps its recommended file; the tick outside the folder is dropped")
				.containsExactly("2", "3");
	}

	/**
	 * The guard is about the folder action only: a group it did not touch keeps
	 * whatever the user ticked by hand, even a whole group.
	 */
	@Test
	void aGroupTheMarkDidNotTouchKeepsItsManualTicks() {
		List<FolderMarkMember> members = List.of(member("1", "a", HERE, false, false),
				member("2", "a", ELSEWHERE, true, false), member("3", "b", ELSEWHERE, true, true),
				member("4", "b", ELSEWHERE, false, true));

		Assertions.assertThat(folderMark.apply(new FolderMarkRequest("all", HERE, null, members)))
				.containsExactly("1", "3", "4");
	}

	/** Clearing unticks the folder's files and nothing else. */
	@Test
	void clearingUnticksOnlyTheFoldersFiles() {
		List<FolderMarkMember> members = List.of(member("1", "a", HERE, false, true),
				member("2", "a", ELSEWHERE, false, true));

		Assertions.assertThat(folderMark.apply(new FolderMarkRequest("clear", HERE, null, members)))
				.containsExactly("2");
	}

	/** Folders match regardless of case and of a trailing separator. */
	@Test
	void foldersMatchRegardlessOfCaseAndTrailingSeparator() {
		List<FolderMarkMember> members = List.of(member("1", "a", "d:\\PHOTOS\\2024\\", false, false),
				member("2", "a", ELSEWHERE, true, false));

		Assertions.assertThat(folderMark.apply(new FolderMarkRequest("all", HERE, null, members)))
				.containsExactly("1");
	}

	/** A request without members or folder ticks nothing and does not fail. */
	@Test
	void anEmptyRequestTicksNothing() {
		Assertions.assertThat(folderMark.apply(new FolderMarkRequest(null, null, null, null))).isEmpty();
	}

	private static FolderMarkMember member(String id, String group, String folder, boolean keep, boolean checked) {
		return new FolderMarkMember(id, group, folder, keep, checked);
	}
}