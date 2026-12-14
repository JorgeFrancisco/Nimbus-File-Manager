package br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto;

/**
 * One file of a group on the page, as the folder mark sees it: where it lives,
 * whether the backend recommended keeping it, and whether it is ticked now.
 */
public record FolderMarkMember(String id, String group, String folder, boolean recommendedKeep, boolean checked) {
}