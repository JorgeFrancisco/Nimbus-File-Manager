package br.com.jorgemelo.nimbusfilemanager.conversion.application;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import br.com.jorgemelo.nimbusfilemanager.conversion.application.dto.ConversionFileResult;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.dto.ConversionLineLabels;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.dto.ConversionResult;
import br.com.jorgemelo.nimbusfilemanager.conversion.domain.enums.ConversionOutcome;
import br.com.jorgemelo.nimbusfilemanager.shared.i18n.LocalizedComponent;

/**
 * Puts the conversion report into words: each line's outcome, tone, savings
 * and detail, and the sentence that sums the batch up. The screen prints them
 * as they come.
 */
@Component
public class ConversionReportLabels extends LocalizedComponent {

	private static final String SEPARATOR = " · ";

	public ConversionResult worded(ConversionResult result) {
		List<ConversionFileResult> items = result.items().stream().map(this::worded).toList();
		String summary = result.succeeded()
				? message("backend.conversion.done", result.converted(),
						Objects.requireNonNullElse(result.savedLabel(), "0 B"))
				: result.message();

		return new ConversionResult(result.configured(), result.total(), result.converted(), result.skipped(),
				result.errors(), result.originalBytes(), result.convertedBytes(), result.savedBytes(),
				result.savedLabel(), result.savedPercent(), result.executionId(), result.message(), items,
				result.succeeded(), summary);
	}

	private ConversionFileResult worded(ConversionFileResult item) {
		boolean converted = item.outcome() == ConversionOutcome.CONVERTED;

		ConversionLineLabels labels = new ConversionLineLabels(outcome(item.outcome()), tone(item.outcome()),
				converted ? item.savedLabel() : "-", detail(item));

		return new ConversionFileResult(item.mediaId(), item.fileName(), item.outcome(), item.originalBytes(),
				item.convertedBytes(), item.savedBytes(), item.savedLabel(), item.elapsedMillis(), item.adjustments(),
				item.originalQuarantined(), item.revivedCatalogEntry(), item.message(), labels);
	}

	private String outcome(ConversionOutcome outcome) {
		return switch (outcome) {
		case CONVERTED -> message("conversion.outcome.CONVERTED");
		case SKIPPED -> message("conversion.outcome.SKIPPED");
		case FAILED, CANCELLED -> message("conversion.outcome.FAILED");
		};
	}

	private static String tone(ConversionOutcome outcome) {
		return switch (outcome) {
		case CONVERTED -> "ok";
		case SKIPPED -> "muted";
		case FAILED, CANCELLED -> "error";
		};
	}

	private String detail(ConversionFileResult item) {
		return Stream.of(item.message(),
				item.adjustments().audioFallback() ? message("conversion.report.audioFallback") : null,
				item.adjustments().subtitlesDropped() ? message("conversion.report.subtitlesDropped") : null,
				item.adjustments().dataDropped() ? message("conversion.report.dataDropped") : null,
				item.originalQuarantined() ? message("conversion.report.quarantined") : null)
				.filter(text -> text != null && !text.isEmpty()).collect(Collectors.joining(SEPARATOR));
	}
}