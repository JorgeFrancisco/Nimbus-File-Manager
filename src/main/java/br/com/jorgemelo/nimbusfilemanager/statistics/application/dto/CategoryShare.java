package br.com.jorgemelo.nimbusfilemanager.statistics.application.dto;

/**
 * One category's part of the library, as the proportion chart draws it.
 *
 * @param category the category the bar is styled after
 * @param label the category in words
 * @param files how many files it has
 * @param percent its share of every file in the library
 */
public record CategoryShare(String category, String label, long files, double percent) {
}