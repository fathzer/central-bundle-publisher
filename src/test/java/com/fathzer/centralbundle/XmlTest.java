package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class XmlTest {
	@TempDir
	Path dir;

	@Test
	void doctypeIsAccepted() throws IOException {
		final Path pom = Files.writeString(dir.resolve("pom.xml"),
				"<?xml version=\"1.0\"?>\n<!DOCTYPE xml>\n<project><artifactId>a</artifactId></project>");
		assertEquals("a", Xml.text(Xml.parse(pom), "artifactId"));
	}

	@Test
	void externalEntitiesAreNotRead() throws IOException {
		final Path secret = Files.writeString(dir.resolve("secret"), "secret");
		final Path pom = Files.writeString(dir.resolve("pom.xml"), "<!DOCTYPE project [<!ENTITY e SYSTEM \"" + secret.toUri()
				+ "\">]><project><artifactId>&e;</artifactId></project>");
		try {
			assertNotEquals("secret", Xml.text(Xml.parse(pom), "artifactId"));
		} catch (UserException e) {
			// Rejecting the file is fine too
		}
	}

	@Test
	void errorsAreNotPrinted() {
		final PrintStream previous = System.err;
		final ByteArrayOutputStream console = new ByteArrayOutputStream();
		try (PrintStream captured = new PrintStream(console)) {
			System.setErr(captured);
			final var in = new ByteArrayInputStream("<project>".getBytes(StandardCharsets.UTF_8));
			assertThrows(UserException.class, () -> Xml.parse(in));
		} finally {
			System.setErr(previous);
		}
		assertEquals("", console.toString());
	}
}
