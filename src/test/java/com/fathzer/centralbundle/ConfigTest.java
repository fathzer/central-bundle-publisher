package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigTest {
	@TempDir
	Path dir;

	@Test
	void paths() {
		final Config config = new Config("c", Map.of("base.dir", dir.toString(), "projects", "a, b\n" + dir.resolve("c")));
		assertEquals(List.of(dir.resolve("a"), dir.resolve("b"), dir.resolve("c")), config.projects());
		final Config noBase = new Config("c", Map.of("projects", "a"));
		assertEquals(List.of(Path.of(System.getProperty("user.home"), "git", "a")), noBase.projects());
		final Config relativeBase = new Config("c", Map.of("base.dir", "x", "projects", "a"));
		assertThrows(UserException.class, relativeBase::projects);
	}

	@Test
	void saveRenameAndDelete() throws IOException {
		final ConfigStore store = new ConfigStore(dir.resolve("store"));
		store.save(new Config("first", Map.of("title", "Été", "settings", " ", "select.branches", "")), null);
		// Blank values are removed, except the list of branches
		assertEquals(Map.of("title", "Été", "select.branches", ""), store.load("first").values());
		store.save(new Config("other", Map.of()), null);
		final Config other = new Config("other", Map.of());
		assertThrows(UserException.class, () -> store.save(other, "first"));
		store.save(new Config("second", store.load("first").values()), "first");
		assertEquals(List.of("other", "second"), store.names());
		store.delete("other");
		assertEquals(List.of("second"), store.names());
	}

	@Test
	void namesCantLeaveTheStore() {
		final ConfigStore store = new ConfigStore(dir);
		for (String name : List.of("../x", "a/b", ".hidden", "")) {
			assertThrows(UserException.class, () -> store.load(name));
		}
	}

	@Test
	void importResolvesAgainstTheFileDirectory() throws IOException {
		final Path file = Files.writeString(dir.resolve("my.properties"), "projects=a\n");
		final ConfigStore store = new ConfigStore(dir.resolve("store"));
		assertEquals("my", store.importFile(file));
		assertEquals(List.of(dir.resolve("a")), store.load("my").projects());
	}

	@Test
	void onlyServerIsTheDefault() throws IOException {
		final Path settings = Files.writeString(dir.resolve("settings.xml"),
				"<settings><servers><server><id>one</id><username>u</username><password>p</password></server></servers></settings>");
		final Config config = new Config("c", Map.of("settings", settings.toString()));
		assertEquals("one", MavenSettings.serverId(config));
		assertEquals("Bearer dTpw", MavenSettings.authorization(config));
	}
}
