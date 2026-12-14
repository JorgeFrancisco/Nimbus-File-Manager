package br.com.jorgemelo.nimbusfilemanager.shared.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * A template carries no copy of a text Thymeleaf replaces at render time. The
 * copy is never shown, but it ages on its own: the bundle changes and the
 * template keeps telling whoever reads it what the screen used to say.
 */
class TemplateFallbackTextTest {

	private static final Path TEMPLATES = Path.of("src/main/resources/templates");

	/**
	 * An opening tag, read attribute by attribute so a quoted {@code >} stays
	 * inside.
	 */
	private static final Pattern OPEN_TAG = Pattern.compile("<([A-Za-z][\\w:-]*)((?:\\s+[^\\s=>/\"']+"
			+ "(?:\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|[^\\s>]+))?)*)\\s*(/?)>");

	private static final Pattern TEXT_ATTRIBUTE = Pattern.compile("(?<![\\w:-])th:u?text\\s*=");

	private static final List<String> REPLACED_ATTRIBUTES = List.of("title", "placeholder", "alt", "aria-label",
			"value", "label");

	private static final Pattern CATALOG_LITERAL = Pattern.compile("\\]\\]\\*/\\s*\"[^\"]");

	@Test
	void anElementWhoseTextIsReplacedIsLeftEmpty() {
		List<String> found = new ArrayList<>();

		templates().forEach(template -> {
			String html = read(template);
			Matcher tag = OPEN_TAG.matcher(html);

			while (tag.find()) {
				if (TEXT_ATTRIBUTE.matcher(tag.group(2)).find() && tag.group(3).isEmpty()
						&& !html.startsWith("</", tag.end())) {
					found.add(template.getFileName() + ": " + tag.group());
				}
			}
		});

		assertThat(found).as("th:text elements with a body in the template").isEmpty();
	}

	@Test
	void anAttributeThatIsReplacedHasNoPlainTwin() {
		List<String> found = new ArrayList<>();

		templates().forEach(template -> {
			Matcher tag = OPEN_TAG.matcher(read(template));

			while (tag.find()) {
				String attributes = tag.group(2);

				REPLACED_ATTRIBUTES.stream()
						.filter(name -> Pattern.compile("(?<![\\w:-])th:" + name + "\\s*=").matcher(attributes).find()
								&& Pattern.compile("\\s" + name + "\\s*=").matcher(attributes).find())
						.forEach(name -> found.add(template.getFileName() + ": " + name + " in " + tag.group()));
			}
		});

		assertThat(found).isEmpty();
	}

	@Test
	void theJavaScriptCatalogCarriesNoTextOfItsOwn() {
		String catalog = read(TEMPLATES.resolve("fragments/i18n-messages.html"));

		assertThat(CATALOG_LITERAL.matcher(catalog).find()).as("a literal after a /*[[#{key}]]*/ entry").isFalse();
	}

	private List<Path> templates() {
		try (Stream<Path> files = Files.walk(TEMPLATES)) {
			return files.filter(file -> file.toString().endsWith(".html")).toList();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private String read(Path file) {
		try {
			return Files.readString(file);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}