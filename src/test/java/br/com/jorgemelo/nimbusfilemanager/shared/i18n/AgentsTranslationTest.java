package br.com.jorgemelo.nimbusfilemanager.shared.i18n;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Keeps the rules readable by the agents and the English translation in step
 * with them.
 *
 * <p>
 * The rules are {@code AGENTS.md} plus one file per area under {@code rules/}.
 * The originals are normative and {@code AGENTS.en.md} and {@code rules/en/}
 * are a courtesy translation, which is the arrangement that stops the
 * instruction context from carrying every rule twice. What that arrangement
 * cannot do on its own is stay true: a rule changed in one file and not the
 * other leaves two versions of the same policy, and a reader has no way of
 * telling which one is current.
 *
 * <p>
 * So each translation records the hash of the original it was written from,
 * and this test recomputes it. The same idea the message bundles already use -
 * parity enforced by the build rather than by memory - applied to the documents
 * that describe the rules.
 */
class AgentsTranslationTest {

	private static final Path CORE = Path.of("AGENTS.md");
	private static final Path CORE_TRANSLATION = Path.of("AGENTS.en.md");
	private static final Path AREAS = Path.of("rules");
	private static final Path AREA_TRANSLATIONS = AREAS.resolve("en");

	/**
	 * What Codex reads from an {@code AGENTS.md} by default (its
	 * {@code project_doc_max_bytes}). Past it the file is cut without a warning.
	 */
	private static final long CODEX_READ_LIMIT = 32 * 1024L;

	private static final Pattern MARKER = Pattern.compile("<!-- agents-sha256: ([0-9a-f]{64}) -->");

	/** Every original next to its translation: the core first, then each area. */
	static Stream<List<Path>> pairs() {
		Stream<List<Path>> areas = markdownIn(AREAS).stream()
				.map(area -> List.of(area, AREA_TRANSLATIONS.resolve(area.getFileName())));

		return Stream.concat(Stream.of(List.of(CORE, CORE_TRANSLATION)), areas);
	}

	@ParameterizedTest
	@MethodSource("pairs")
	void theTranslationDeclaresTheRulesItWasWrittenFrom(List<Path> pair) {
		Path rules = pair.get(0);
		Path translation = pair.get(1);

		Assertions.assertThat(translation).withFailMessage("%s has no translation at %s", rules, translation)
				.isRegularFile();

		Matcher marker = MARKER.matcher(read(translation));

		Assertions.assertThat(marker.find())
				.withFailMessage("%s must carry the marker <!-- agents-sha256: … --> naming the %s it translates",
						translation, rules)
				.isTrue();

		Assertions.assertThat(marker.group(1)).withFailMessage("""
				%s changed and %s was not retranslated.

				Translate what changed, then replace the marker with:
				<!-- agents-sha256: %s -->""", rules, translation, sha256(rules)).isEqualTo(sha256(rules));
	}

	/**
	 * Both files are prose, so a heading that exists in one and not in the other is
	 * a section that was added or dropped without its counterpart - the coarse
	 * shape of the drift the hash then pins down precisely.
	 */
	@ParameterizedTest
	@MethodSource("pairs")
	void bothDocumentsAreBuiltFromTheSameSections(List<Path> pair) {
		Path rules = pair.get(0);
		Path translation = pair.get(1);

		Assertions.assertThat(headings(translation))
				.withFailMessage("%s has %d headings and %s has %d: a section was added or dropped on one side only",
						translation, headings(translation), rules, headings(rules))
				.isEqualTo(headings(rules));
	}

	/** A translation left behind by an area that was renamed or removed. */
	@Test
	void everyTranslationHasAnOriginal() {
		for (Path translation : markdownIn(AREA_TRANSLATIONS)) {
			Assertions.assertThat(AREAS.resolve(translation.getFileName()))
					.withFailMessage("%s translates an area file that no longer exists", translation)
					.isRegularFile();
		}
	}

	/**
	 * An agent only reads an area's file when the core tells it to: an area left
	 * out of the index is a set of rules that applies to nobody.
	 */
	@Test
	void theCoreIndexNamesEveryArea() {
		String core = read(CORE);

		for (Path area : markdownIn(AREAS)) {
			Assertions.assertThat(core).withFailMessage("%s is not named in the index of %s", area, CORE)
					.contains("(rules/" + area.getFileName() + ")");
		}
	}

	/**
	 * The core is the one file every agent loads on its own. If it outgrows what
	 * Codex reads, the rules at its end stop applying with no sign of it - which
	 * is why the detail of each area lives in its own file.
	 */
	@Test
	void theCoreFitsWhatCodexReads() throws IOException {
		Assertions.assertThat(Files.size(CORE))
				.withFailMessage("%s has %d bytes and Codex reads %d: move the detail of an area to rules/", CORE,
						Files.size(CORE), CODEX_READ_LIMIT)
				.isLessThan(CODEX_READ_LIMIT);
	}

	private static List<Path> markdownIn(Path folder) {
		try (Stream<Path> files = Files.list(folder)) {
			return files.filter(file -> file.getFileName().toString().endsWith(".md")).sorted().toList();
		} catch (IOException e) {
			throw new UncheckedIOException("Could not list " + folder.toAbsolutePath(), e);
		}
	}

	private long headings(Path file) {
		return read(file).lines().filter(line -> line.startsWith("#")).count();
	}

	/**
	 * Hashed with line endings normalised: {@code .gitattributes} keeps LF in the
	 * repository and hands CRLF to a Windows working tree, so hashing the raw bytes
	 * would pass on one machine and fail on the CI for no reason at all.
	 */
	private String sha256(Path file) {
		try {
			byte[] normalized = read(file).replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8);

			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(normalized));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is required by every JVM", e);
		}
	}

	private static String read(Path file) {
		try {
			return Files.readString(file, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new UncheckedIOException("Could not read " + file.toAbsolutePath(), e);
		}
	}
}