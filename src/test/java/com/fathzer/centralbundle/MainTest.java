package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class MainTest {
	@Test
	void defaults() {
		assertEquals(Optional.of(new Main.Options(null, true, false, null)), Main.Options.parse());
	}

	@Test
	void allOptions() {
		assertEquals(Optional.of(new Main.Options(1234, false, true, Path.of("file"))),
				Main.Options.parse("--port", "1234", "--no-browser", "--new-token", "--import", "file"));
	}

	@Test
	void unknownOrIncompleteArguments() {
		assertTrue(Main.Options.parse("--unknown").isEmpty());
		assertTrue(Main.Options.parse("--port").isEmpty());
		assertTrue(Main.Options.parse("--no-browser", "--import").isEmpty());
	}
}
