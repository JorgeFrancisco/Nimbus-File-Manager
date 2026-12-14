package br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto;

import java.util.List;

/**
 * A folder mark asked for on the duplicates screen.
 *
 * @param scope {@code replace} selects exactly the folder's files,
 * {@code clear} unticks them, {@code group} marks the folder's deletion
 * candidates within one group and anything else marks them in every group
 * @param groupId the group a {@code group} mark is limited to
 * @param members the files of the groups on the page, with their current ticks
 */
public record FolderMarkRequest(String scope, String folder, String groupId, List<FolderMarkMember> members) {
}