package br.com.jorgemelo.nimbusfilemanager.conversion.application;

import java.util.List;
import java.util.UUID;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import br.com.jorgemelo.nimbusfilemanager.conversion.application.dto.ConversionAdjustments;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.dto.ConversionFileResult;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.dto.ConversionLineLabels;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.dto.ConversionResult;
import br.com.jorgemelo.nimbusfilemanager.conversion.domain.enums.ConversionOutcome;

class ConversionReportLabelsTest {

	private final ConversionReportLabels labels = new ConversionReportLabels();

	/**
	 * A failed line says why and what the encoder had to give up, and a batch
	 * with errors is summed up by its own message, not as a success.
	 */
	@Test
	void aBatchWithErrorsKeepsItsMessageAndEachLineSaysWhatHappened() {
		ConversionFileResult failed = new ConversionFileResult(UUID.randomUUID(), "a.mkv", ConversionOutcome.FAILED,
				100, 0, 0, "0 B", 0, new ConversionAdjustments(true, true, true), true, false, "ffmpeg exited");
		ConversionFileResult cancelled = new ConversionFileResult(UUID.randomUUID(), "b.mkv",
				ConversionOutcome.CANCELLED, 100, 0, 0, "0 B", 0, ConversionAdjustments.none(), false, false, null);

		ConversionResult worded = labels.worded(new ConversionResult(true, 2, 0, 0, 1, 200, 0, 0, "0 B", 0, null,
				"Concluída com erros", List.of(failed, cancelled)));

		Assertions.assertThat(worded.succeeded()).isFalse();
		Assertions.assertThat(worded.summary()).isEqualTo("Concluída com erros");
		Assertions.assertThat(worded.items().getFirst().labels()).isEqualTo(new ConversionLineLabels("Erro", "error",
				"-", "ffmpeg exited · Áudio convertido para AAC automaticamente · Legendas descartadas: o MP4 não"
						+ " aceita o formato delas · Telemetria descartada: o MP4 não aceita os dados gravados pela"
						+ " câmera · Original movido para a quarentena"));
		Assertions.assertThat(worded.items().getLast().labels()).isEqualTo(new ConversionLineLabels("Erro", "error",
				"-", ""));
	}

	/** A batch that could not start is no success either. */
	@Test
	void aRefusedBatchIsNotASuccess() {
		ConversionResult worded = labels.worded(ConversionResult.refused("Sem quarentena"));

		Assertions.assertThat(worded.succeeded()).isFalse();
		Assertions.assertThat(worded.summary()).isEqualTo("Sem quarentena");
	}
}