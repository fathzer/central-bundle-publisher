package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SingleInstanceTest {
	@TempDir
	Path dir;

	@Test
	void secondInstanceGetsTheUrlOfTheFirst() throws IOException, InterruptedException {
		// A URL left by a killed instance is ignored
		Files.writeString(dir.resolve("instance.url"), "stale");
		try (SingleInstance first = new SingleInstance(dir)) {
			assertTrue(first.isFirst());
			try (SingleInstance second = new SingleInstance(dir)) {
				assertFalse(second.isFirst());
				assertEquals(Optional.empty(), second.runningUrl(Duration.ofMillis(10)));
				assertThrows(IllegalStateException.class, () -> second.publish("other"));
				first.publish("url");
				assertEquals(Optional.of("url"), second.runningUrl(Duration.ZERO));
			}
			// Closing the second one doesn't remove the URL of the first one
			assertTrue(Files.exists(dir.resolve("instance.url")));
		}
		assertFalse(Files.exists(dir.resolve("instance.url")));
		try (SingleInstance next = new SingleInstance(dir)) {
			assertTrue(next.isFirst());
		}
	}
}
