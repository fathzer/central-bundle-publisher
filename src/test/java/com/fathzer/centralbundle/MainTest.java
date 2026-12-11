package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MainTest {
	@TempDir
	Path dir;

	@Test
	void noBrowserIsOpenedWhenAPageIsAlreadyOpen() throws InterruptedException {
		final String written = capture(() -> Main.openUnlessAlreadyOpen("http://127.0.0.1:1/", () -> true));
		assertTrue(written.contains("already open"), written);
	}

	@Test
	void secondLaunchShowsTheRunningUrl() throws IOException, InterruptedException {
		try (SingleInstance first = new SingleInstance(dir); SingleInstance second = new SingleInstance(dir)) {
			first.publish("http://127.0.0.1:1/?token=x");
			final String written = capture(() -> Main.reopen(second, false));
			assertTrue(written.contains("http://127.0.0.1:1/?token=x"), written);
		}
	}

	private interface Action<E extends Exception> {
		void run() throws E, InterruptedException;
	}

	private static <E extends Exception> String capture(Action<E> action) throws E, InterruptedException {
		final PrintStream previous = System.out;
		final ByteArrayOutputStream written = new ByteArrayOutputStream();
		try (PrintStream captured = new PrintStream(written)) {
			System.setOut(captured);
			action.run();
		} finally {
			System.setOut(previous);
		}
		return written.toString();
	}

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
