package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectTest {
	@TempDir
	Path dir;

	@Test
	void readInheritsGroupAndSeesParent() throws IOException {
		Files.writeString(dir.resolve("pom.xml"), """
				<project><parent><groupId>g</groupId><artifactId>parent</artifactId><version>1</version></parent>
				<artifactId>a</artifactId><version>2</version>
				<dependencies><dependency><groupId>${project.groupId}</groupId><artifactId>b</artifactId></dependency></dependencies>
				</project>""");
		final Project p = Project.read(dir);
		assertEquals("g:a", p.key());
		assertEquals("g/a/2/", p.repositoryPath());
		assertEquals(List.of(new Project.Dependency("g:parent", false), new Project.Dependency("g:b", false)), p.dependencies());
	}

	@Test
	void sortIgnoresTestDependencyThatCreatesACycle() {
		final Project lib = project("lib", new Project.Dependency("g:utils", true));
		final Project utils = project("utils", new Project.Dependency("g:lib", false));
		final Project app = project("app", new Project.Dependency("g:utils", false));
		assertEquals(List.of(lib, utils, app), Project.sort(List.of(app, utils, lib)));
	}

	private Project project(String artifactId, Project.Dependency... dependencies) {
		return new Project(artifactId, dir, "g", artifactId, "1", List.of(dependencies));
	}
}
