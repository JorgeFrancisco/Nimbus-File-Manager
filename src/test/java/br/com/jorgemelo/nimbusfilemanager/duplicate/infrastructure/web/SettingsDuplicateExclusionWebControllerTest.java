package br.com.jorgemelo.nimbusfilemanager.duplicate.infrastructure.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.DuplicateExclusionService;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.DuplicateExclusionTransfer;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionImportReport;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionImportResponse;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionImportSkip;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionTransferDocument;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.FolderExclusionOutcome;

class SettingsDuplicateExclusionWebControllerTest {

	private final DuplicateExclusionService duplicateExclusions = mock(DuplicateExclusionService.class);
	private final DuplicateExclusionTransfer transfer = mock(DuplicateExclusionTransfer.class);
	private final SettingsDuplicateExclusionWebController controller = new SettingsDuplicateExclusionWebController(
			duplicateExclusions, transfer);

	@TempDir
	Path tempDir;

	@Test
	void anExistingFolderIsHiddenFromComparison() {
		RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();
		String folder = tempDir.toString();

		when(duplicateExclusions.excludeFolder(folder)).thenReturn(new FolderExclusionOutcome(true, null, 0));

		Assertions.assertThat(controller.addDuplicateFolderExclusion(folder, redirect))
				.isEqualTo("redirect:/app/settings");

		verify(duplicateExclusions).excludeFolder(folder);
		Assertions.assertThat(redirect.getFlashAttributes()).containsKey("success");
	}

	/** A folder already hidden is said to be, naming what hides it. */
	@Test
	void aFolderAlreadyHiddenNamesWhatHidesIt() {
		RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();
		String folder = tempDir.toString();

		when(duplicateExclusions.excludeFolder(folder)).thenReturn(new FolderExclusionOutcome(false, "D:/Fotos", 0));

		controller.addDuplicateFolderExclusion(folder, redirect);

		Assertions.assertThat(redirect.getFlashAttributes().get("error"))
				.isEqualTo("A pasta não foi incluída: ela já está oculta pela exclusão de D:/Fotos.");
	}

	/** What the new folder replaced is said, so the shorter list is no surprise. */
	@Test
	void aFolderThatReplacedExclusionsSaysHowMany() {
		RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();
		String folder = tempDir.toString();

		when(duplicateExclusions.excludeFolder(folder)).thenReturn(new FolderExclusionOutcome(true, null, 3));

		controller.addDuplicateFolderExclusion(folder, redirect);

		Assertions.assertThat(redirect.getFlashAttributes().get("success")).asString().contains("3");
	}

	/**
	 * A path that names no folder here - empty, missing, a file, or not a path at
	 * all - would hide nothing and still show as hidden, so it is refused.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "missing", "a-file.txt", "bad\u0000path" })
	void aPathThatNamesNoFolderIsRefused(String name) throws IOException {
		Files.writeString(tempDir.resolve("a-file.txt"), "x");

		RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();
		String path = name.isBlank() ? name : tempDir + "/" + name;

		controller.addDuplicateFolderExclusion(path, redirect);

		verify(duplicateExclusions, never()).excludeFolder(any());
		Assertions.assertThat(redirect.getFlashAttributes()).containsKey("error");
	}

	@Test
	void noPathAtAllIsRefused() {
		RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

		controller.addDuplicateFolderExclusion(null, redirect);

		verify(duplicateExclusions, never()).excludeFolder(any());
		Assertions.assertThat(redirect.getFlashAttributes()).containsKey("error");
	}

	/** The export downloads as a file, named so it is recognizable later. */
	@Test
	void theExportDownloadsAsAFile() {
		ExclusionTransferDocument document = new ExclusionTransferDocument(1, List.of("D:/a"), List.of());

		when(transfer.export()).thenReturn(document);

		ResponseEntity<ExclusionTransferDocument> answer = controller.exportDuplicateExclusions();

		Assertions.assertThat(answer.getBody()).isEqualTo(document);
		Assertions.assertThat(answer.getHeaders().getContentDisposition().getFilename())
				.isEqualTo("nimbus-duplicate-exclusions.json");
	}

	@Test
	void anImportAnswersWithItsSummaryAndWhatItLeftOut() {
		List<ExclusionImportSkip> skipped = List.of(new ExclusionImportSkip("D:/gone", "A pasta não existe."));

		when(transfer.importFrom("{}")).thenReturn(new ExclusionImportReport(2, 1, 0, skipped));

		ResponseEntity<Object> answer = controller.importDuplicateExclusions("{}");

		Assertions.assertThat(answer.getBody()).isEqualTo(new ExclusionImportResponse(
				"Importação concluída: 2 pasta(s) e 1 arquivo(s) incluídos nas exclusões.", skipped));
	}

	/** What the imported folders replaced is said, so it is no surprise. */
	@Test
	void anImportThatReplacedExclusionsSaysHowMany() {
		when(transfer.importFrom("{}")).thenReturn(new ExclusionImportReport(1, 0, 4, List.of()));

		ResponseEntity<Object> answer = controller.importDuplicateExclusions("{}");

		Assertions.assertThat(answer.getBody()).asInstanceOf(InstanceOfAssertFactories.type(
				ExclusionImportResponse.class)).extracting(ExclusionImportResponse::summary).asString()
				.contains("4 exclusão(ões)");
	}

	/** A file that is not an export is refused whole, with the reason. */
	@Test
	void aFileThatIsNotAnExportIsRefusedWithTheReason() {
		when(transfer.importFrom("x")).thenThrow(new IllegalArgumentException("Não é uma exportação."));

		ResponseEntity<Object> answer = controller.importDuplicateExclusions("x");

		Assertions.assertThat(answer.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		Assertions.assertThat(answer.getBody()).isEqualTo(Map.of("error", "Não é uma exportação."));
	}

	@Test
	void removeDuplicateFileExclusionDeletesIt() {
		RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

		Assertions.assertThat(controller.removeDuplicateFileExclusion(5L, redirect))
				.isEqualTo("redirect:/app/settings");

		verify(duplicateExclusions).removeFileExclusion(5L);
		Assertions.assertThat(redirect.getFlashAttributes()).containsKey("success");
	}

	@Test
	void removeDuplicateFolderExclusionDeletesIt() {
		RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

		Assertions.assertThat(controller.removeDuplicateFolderExclusion(8L, redirect))
				.isEqualTo("redirect:/app/settings");

		verify(duplicateExclusions).removeFolderExclusion(8L);
		Assertions.assertThat(redirect.getFlashAttributes()).containsKey("success");
	}
}