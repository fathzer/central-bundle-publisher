package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;

import org.junit.jupiter.api.Test;

class ConsoleTest {
	@Test
	void messagesGoToTheStandardStreams() {
		final PrintStream out = System.out;
		final PrintStream err = System.err;
		final ByteArrayOutputStream written = new ByteArrayOutputStream();
		try (PrintStream captured = new PrintStream(written)) {
			System.setOut(captured);
			System.setErr(captured);
			Console.out("message");
			Console.errOnShutdown(new IOException("failure"));
		} finally {
			System.setOut(out);
			System.setErr(err);
		}
		assertTrue(written.toString().contains("message"));
		assertTrue(written.toString().contains("failure"));
	}
}
