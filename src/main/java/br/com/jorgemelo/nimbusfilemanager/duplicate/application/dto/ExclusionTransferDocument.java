package br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto;

import java.util.List;

/**
 * The duplicate-comparison exclusions as one installation hands them to another.
 * Files travel by path, not by catalog identity: a new installation numbers its
 * files afresh, and the path is the only name both of them know.
 *
 * @param version the format, so a later one can still read this or refuse it
 * @param folders the excluded folders, forward-slashed as they are stored
 * @param files the paths of the files excluded one by one
 */
public record ExclusionTransferDocument(int version, List<String> folders, List<String> files) {
}