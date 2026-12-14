package br.com.jorgemelo.nimbusfilemanager.duplicate.application;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.FolderMarkMember;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.FolderMarkRequest;

/**
 * Which files a folder mark leaves ticked on the duplicates screen.
 *
 * <p>
 * The rule that matters is the last one: no folder action may tick every copy
 * of a group. When one would, the file the backend recommended keeping is
 * unticked again - the same one "suggest selection" protects - so a survivor
 * always remains. A manual tick can still select a whole group; only the bulk
 * marks are held to this.
 */
@Component
public class DuplicateFolderMark {

	private static final String REPLACE = "replace";
	private static final String CLEAR = "clear";
	private static final String GROUP = "group";

	/** The ids ticked after the mark, in the order the members came in. */
	public List<String> apply(FolderMarkRequest request) {
		List<FolderMarkMember> members = request.members() == null ? List.of() : request.members();
		String folder = folderKey(request.folder());
		String scope = Objects.requireNonNullElse(request.scope(), "");

		Predicate<FolderMarkMember> inFolder = member -> folderKey(member.folder()).equals(folder);
		Predicate<FolderMarkMember> marked = member -> inFolder.test(member)
				&& (!GROUP.equals(scope) || member.group().equals(request.groupId()));

		Set<String> affectedGroups = members.stream().filter(marked).map(FolderMarkMember::group)
				.collect(Collectors.toSet());

		List<FolderMarkMember> after = members.stream().map(member -> new FolderMarkMember(member.id(),
				member.group(), member.folder(), member.recommendedKeep(), ticked(scope, member, marked)))
				.toList();

		return after.stream().filter(member -> member.checked() && !undoneToKeepASurvivor(member, after,
				affectedGroups)).map(FolderMarkMember::id).toList();
	}

	private static boolean ticked(String scope, FolderMarkMember member, Predicate<FolderMarkMember> marked) {
		return switch (scope) {
		// Exactly this folder's files, the recommended keep included; the guard below
		// still stops it from emptying a group.
		case REPLACE -> marked.test(member);
		case CLEAR -> !marked.test(member) && member.checked();
		default -> marked.test(member) ? !member.recommendedKeep() : member.checked();
		};
	}

	private static boolean undoneToKeepASurvivor(FolderMarkMember member, List<FolderMarkMember> after,
			Set<String> affectedGroups) {
		if (!member.recommendedKeep() || !affectedGroups.contains(member.group())) {
			return false;
		}

		return after.stream().filter(other -> other.group().equals(member.group()))
				.allMatch(FolderMarkMember::checked);
	}

	/**
	 * Folders compare without a trailing separator and regardless of case, as
	 * Windows names them.
	 */
	private static String folderKey(String folder) {
		if (folder == null) {
			return "";
		}

		int end = folder.length();

		while (end > 0 && (folder.charAt(end - 1) == '/' || folder.charAt(end - 1) == '\\')) {
			end--;
		}

		return folder.substring(0, end).toLowerCase(Locale.ROOT);
	}
}