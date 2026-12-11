package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.junit.jupiter.api.Test;

class ConsoleTest {
	@Test
	void errorsAreLogged() {
		final List<String> logged = new ArrayList<>();
		// System.Logger relies on java.util.logging when no other implementation is installed
		final Logger logger = Logger.getLogger(Console.class.getName());
		final Handler handler = new Handler() {
			@Override
			public void publish(LogRecord entry) {
				logged.add(entry.getLevel() + " " + entry.getMessage());
			}

			@Override
			public void flush() {
				// Nothing is buffered
			}

			@Override
			public void close() {
				// Nothing to release
			}
		};
		logger.addHandler(handler);
		logger.setUseParentHandlers(false);
		try {
			Console.err("failure");
		} finally {
			logger.removeHandler(handler);
			logger.setUseParentHandlers(true);
		}
		assertEquals(List.of("SEVERE failure"), logged);
	}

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
