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

class DetectorTest {
	@TempDir
	Path dir;

	@Test
	void detect() throws IOException {
		pom("listed", "g", "listed", "");
		pom("listed-clone", "g", "listed", "");
		pom("lib", "g", "lib", "");
		pom("sub", "g.sub", "sub", "");
		pom("other", "gg", "other", "");
		pom("twice-1", "g", "twice", "");
		pom("twice-2", "g", "twice", "");
		pom("multi", "g", "multi", "<modules><module>a</module></modules>");
		pom("skipped", "g", "skipped", "<properties><maven.deploy.skip>true</maven.deploy.skip></properties>");
		pom(".hidden", "g", "hidden", "");
		pom("lib/nested", "g", "nested", "");
		Files.createDirectory(dir.resolve("empty"));

		final Detector.Result result = detect(Map.of("projects", "listed", Detector.GROUPS, "g"));
		assertEquals(List.of("lib", "sub"), result.added());
		assertEquals(List.of("g:listed", "g:twice"), result.duplicates().keySet().stream().sorted().toList());
		assertEquals(List.of("twice-1", "twice-2"), result.duplicates().get("g:twice"));
		assertEquals(List.of("multi", "skipped"), result.unsupported());
	}

	@Test
	void patterns() throws IOException {
		pom("my-lib", "g", "first", "");
		pom("b", "g", "My-second", "");
		pom("my-test", "g", "third", "");
		pom("c", "g", "fourth", "");
		final Detector.Result result = detect(Map.of(Detector.INCLUDE, "my-*", Detector.EXCLUDE, "*-tes?"));
		assertEquals(List.of("b", "my-lib"), result.added());
	}

	@Test
	void missingDirectory() {
		final Config config = new Config("c", Map.of("base.dir", dir.resolve("none").toString()));
		assertThrows(UserException.class, () -> Detector.detect(config));
	}

	private Detector.Result detect(Map<String, String> values) throws IOException {
		final var all = new java.util.HashMap<>(values);
		all.put("base.dir", dir.toString());
		return Detector.detect(new Config("c", all));
	}

	private void pom(String directory, String groupId, String artifactId, String more) throws IOException {
		final Path path = Files.createDirectories(dir.resolve(directory));
		Files.writeString(path.resolve("pom.xml"), "<project><groupId>" + groupId + "</groupId><artifactId>" + artifactId
				+ "</artifactId><version>1</version>" + more + "</project>");
	}
}
