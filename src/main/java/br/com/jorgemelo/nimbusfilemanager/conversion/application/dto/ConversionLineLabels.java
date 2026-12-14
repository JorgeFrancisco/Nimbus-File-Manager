package br.com.jorgemelo.nimbusfilemanager.conversion.application.dto;

/**
 * One line of the conversion report as the screen prints it.
 *
 * @param outcome what happened to the file, in words
 * @param tone how the outcome is shown
 * @param saved the space recovered, or a dash for a file that was not converted
 * @param detail the message and the adjustments the encoder had to make
 */
public record ConversionLineLabels(String outcome, String tone, String saved, String detail) {
}