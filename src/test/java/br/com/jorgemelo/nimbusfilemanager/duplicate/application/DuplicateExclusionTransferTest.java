package br.com.jorgemelo.nimbusfilemanager.duplicate.application;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionImportReport;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionImportSkip;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.ExclusionTransferDocument;
import br.com.jorgemelo.nimbusfilemanager.duplicate.application.dto.FolderExclusionOutcome;
import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection.DuplicateExclusionFileView;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.CatalogFile;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.CatalogFileLocationRepository;

class DuplicateExclusionTransferTest {

	private final DuplicateExclusionService exclusions = mock(DuplicateExclusionService.class);
	private final CatalogFileLocationRepository locations = mock(CatalogFileLocationRepository.class);
	private final ObjectMapper objectMapper = new ObjectMapper();
	private final DuplicateExclusionTransfer transfer = new DuplicateExclusionTransfer(exclusions, locations,
			objectMapper);

	@TempDir
	Path tempDir;

	/** Files go by path, in order; one with no place in the catalog is left out. */
	@Test
	void theExportListsEveryFolderAndTheFilesByPath() {
		when(exclusions.excludedFolders()).thenReturn(List.of("D:/b", "D:/a"));
		when(exclusions.fileExclusions()).thenReturn(List.of(view("D:/z.jpg"), view(null), view("D:/y.jpg")));

		Assertions.assertThat(transfer.export())
				.isEqualTo(new ExclusionTransferDocument(1, List.of("D:/a", "D:/b"), List.of("D:/y.jpg", "D:/z.jpg")));
	}

	/** What was exported reads back as the same document. */
	@Test
	void anExportReadsBackAsItWasWritten() throws IOException {
		when(exclusions.excludedFolders()).thenReturn(List.of());
		when(exclusions.fileExclusions()).thenReturn(List.of());

		String json = objectMapper.writeValueAsString(transfer.export());

		Assertions.assertThat(transfer.importFrom(json)).isEqualTo(new ExclusionImportReport(0, 0, 0, List.of()));
	}

	@ParameterizedTest
	@ValueSource(strings = { "not json", "null", "[]" })
	void aTextThatIsNotAnExportIsRefusedWhole(String json) {
		Assertions.assertThatThrownBy(() -> transfer.importFrom(json)).isInstanceOf(IllegalArgumentException.class)
				.hasMessage("O arquivo escolhido não é uma exportação de exclusões do Nimbus File Manager.");
	}

	@Test
	void noTextAtAllIsRefusedWhole() {
		Assertions.assertThatThrownBy(() -> transfer.importFrom(null)).isInstanceOf(IllegalArgumentException.class);
	}

	/** A format this version does not know is refused rather than half-read. */
	@Test
	void aFormatThisVersionCannotReadIsRefused() {
		Assertions.assertThatThrownBy(() -> transfer.importFrom("{\"version\":2,\"folders\":[],\"files\":[]}"))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("formato 2");

		verify(exclusions, never()).excludeFolder(anyString());
	}

	/**
	 * Every folder is checked here before it is added: one that exists is added,
	 * and what it replaced is counted; one that does not, or that an exclusion
	 * already hides, is left out with the reason.
	 */
	@Test
	void foldersAreCheckedOnThisComputerBeforeTheyAreAdded() throws IOException {
		Path present = Files.createDirectory(tempDir.resolve("present"));
		Path covered = Files.createDirectory(tempDir.resolve("covered"));
		String missing = tempDir.resolve("missing").toString();

		when(exclusions.excludeFolder(present.toString())).thenReturn(new FolderExclusionOutcome(true, null, 2));
		when(exclusions.excludeFolder(covered.toString())).thenReturn(new FolderExclusionOutcome(false, "D:/x", 0));

		ExclusionImportReport report = transfer.importFrom(document(List.of(present.toString(), missing,
				covered.toString(), " "), List.of()));

		Assertions.assertThat(report.folders()).isEqualTo(1);
		Assertions.assertThat(report.replaced()).isEqualTo(2);
		Assertions.assertThat(report.skipped()).containsExactly(
				new ExclusionImportSkip(missing, "A pasta não existe neste computador."),
				new ExclusionImportSkip(covered.toString(), "Já está oculto pela exclusão de D:/x."));

		verify(exclusions, never()).excludeFolder(missing);
	}

	/**
	 * A file is added only when it is here, no folder already hides it, and the
	 * catalog holds it - its exclusion is kept against the catalogued file.
	 */
	@Test
	void filesAreCheckedOnThisComputerAndInTheCatalogBeforeTheyAreAdded() throws IOException {
		Path added = Files.writeString(tempDir.resolve("added.jpg"), "x");
		Path already = Files.writeString(tempDir.resolve("already.jpg"), "x");
		Path hidden = Files.writeString(tempDir.resolve("hidden.jpg"), "x");
		Path uncatalogued = Files.writeString(tempDir.resolve("uncatalogued.jpg"), "x");
		String missing = tempDir.resolve("missing.jpg").toString();
		CatalogFile addedFile = CatalogFile.builder().catalogFilePublicId(UUID.randomUUID()).build();
		CatalogFile alreadyFile = CatalogFile.builder().catalogFilePublicId(UUID.randomUUID()).build();

		when(exclusions.excludedFolders()).thenReturn(List.of("D:/x"));
		when(exclusions.coveringFolder(any(), any())).thenReturn(Optional.empty());
		when(exclusions.coveringFolder(hidden.toString(), List.of("D:/x"))).thenReturn(Optional.of("D:/x"));
		when(locations.findPresentByPath(any(), any())).thenReturn(Optional.empty());
		when(locations.findPresentByPath(endsWith("added.jpg"), any())).thenReturn(Optional.of(addedFile));
		when(locations.findPresentByPath(endsWith("already.jpg"), any())).thenReturn(Optional.of(alreadyFile));
		when(exclusions.excludeFile(addedFile.getCatalogFilePublicId())).thenReturn(true);

		ExclusionImportReport report = transfer.importFrom(document(List.of(), List.of(added.toString(),
				already.toString(), hidden.toString(), uncatalogued.toString(), missing, "bad\u0000path")));

		Assertions.assertThat(report.files()).isEqualTo(1);
		Assertions.assertThat(report.skipped()).extracting(ExclusionImportSkip::reason).containsExactly(
				"O arquivo já está nas exclusões.", "Já está oculto pela exclusão de D:/x.",
				"O arquivo ainda não está no catálogo. Rode o inventário da pasta dele e importe de novo.",
				"O arquivo não existe neste computador.", "O arquivo não existe neste computador.");
	}

	private String document(List<String> folders, List<String> files) throws IOException {
		return objectMapper.writeValueAsString(new ExclusionTransferDocument(1, folders, files));
	}

	private static DuplicateExclusionFileView view(String path) {
		return new DuplicateExclusionFileView(1L, UUID.randomUUID(), path, Instant.now(), true);
	}
}