package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

class MessagesTest {
	@Test
	void englishIsTheDefaultWhateverTheSystemLocale() {
		final Locale previous = Locale.getDefault();
		try {
			Locale.setDefault(Locale.FRANCE);
			for (String tag : new String[] {null, "en-US", "de"}) {
				assertEquals("Unknown configuration: x", Messages.of(tag).get("error.config.unknown", "x"));
			}
			assertEquals("Configuration inconnue : x", Messages.of("fr-FR").get("error.config.unknown", "x"));
		} finally {
			Locale.setDefault(previous);
		}
	}

	@Test
	void languagesHaveTheSameKeysAndArguments() {
		final var english = Messages.english().all();
		final var french = Messages.of("fr").all();
		assertEquals(english.keySet(), french.keySet());
		english.forEach((key, value) -> assertEquals(arguments(value), arguments(french.get(key)), key));
	}

	@Test
	void usedKeysExist() throws IOException {
		final Pattern pattern = Pattern.compile("[\"']((?:error|log|git|ui)\\.[\\w.]*\\w)[\"']");
		final List<Path> sources = new ArrayList<>();
		try (Stream<Path> files = Files.walk(Path.of("src/main"))) {
			files.filter(f -> f.toString().endsWith(".java") || f.toString().endsWith(".html")).forEach(sources::add);
		}
		final var keys = Messages.english().all().keySet();
		for (Path source : sources) {
			final Matcher matcher = pattern.matcher(Files.readString(source));
			while (matcher.find()) {
				assertTrue(keys.contains(matcher.group(1)), source + ": " + matcher.group(1));
			}
		}
	}

	private static List<String> arguments(String message) {
		return Pattern.compile("\\{\\d+}").matcher(message).results().map(r -> r.group()).sorted().toList();
	}
}
