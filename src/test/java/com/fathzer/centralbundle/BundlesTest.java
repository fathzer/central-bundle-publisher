package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BundlesTest {
	@TempDir
	Path dir;

	@Test
	void create() throws IOException {
		final Path a = directory("a", "g/a/1/a-1.pom", "g/a/1/a-1.pom.asc", "g/a/maven-metadata.xml");
		final Path b = directory("b", "g/b/1/b-1.pom", "g/b/1/b-1.pom.asc");
		final Path target = dir.resolve("out/bundle.zip");
		Bundles.create(List.of(project("a"), project("b")), List.of(a, b), target);
		try (ZipFile result = new ZipFile(target.toFile())) {
			assertEquals(List.of("g/a/1/a-1.pom", "g/a/1/a-1.pom.asc", "g/b/1/b-1.pom", "g/b/1/b-1.pom.asc"),
					result.stream().map(ZipEntry::getName).toList());
		}
	}

	@Test
	void rejectsMissingUnsignedOrUnexpectedFiles() throws IOException {
		final Path missing = dir.resolve("missing");
		final Path unsigned = directory("unsigned", "g/a/1/a-1.pom");
		final Path unexpected = directory("unexpected", "g/a/1/a-1.pom", "g/a/1/a-1.pom.asc", "g/a/0/a-0.pom");
		final Path target = dir.resolve("bundle.zip");
		final List<Project> projects = List.of(project("a"));
		for (Path directory : List.of(missing, unsigned, unexpected)) {
			final List<Path> directories = List.of(directory);
			assertThrows(UserException.class, () -> Bundles.create(projects, directories, target));
			assertFalse(Files.exists(target));
		}
	}

	private Path directory(String name, String... files) throws IOException {
		final Path result = dir.resolve(name);
		for (String file : files) {
			final Path path = result.resolve(file);
			Files.createDirectories(path.getParent());
			Files.createFile(path);
		}
		return result;
	}

	private Project project(String artifactId) {
		return new Project(artifactId, dir, "g", artifactId, "1", List.of());
	}
}
