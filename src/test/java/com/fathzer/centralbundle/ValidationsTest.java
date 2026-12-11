package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fathzer.centralbundle.Validations.Status;

class ValidationsTest {
	@TempDir
	Path dir;

	private Path project;
	private Validations validations;

	@BeforeEach
	void createRepository() throws IOException {
		project = Files.createDirectory(dir.resolve("project"));
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		git("init", "-q");
		commit();
		validations = new Validations(dir.resolve("store/validated.list"));
	}

	@Test
	void validationFollowsTheContent() throws IOException {
		final String first = Validations.fingerprint(project);
		assertNotNull(first);
		assertEquals(Status.NONE, validations.status(project, first));
		validations.validate(project, first);
		assertEquals(Status.VALID, validations.status(project, first));

		// Neither a commit outside the project, nor a new commit with the same content, changes anything
		Files.writeString(dir.resolve("other"), "other");
		commit();
		git("commit", "-q", "--amend", "-m", "squashed");
		assertEquals(first, Validations.fingerprint(project));

		// Uncommitted changes make it stale, and can't be validated
		Files.writeString(project.resolve("new"), "new");
		assertNull(Validations.fingerprint(project));
		assertEquals(Status.STALE, validations.status(project, null));
		assertThrows(UserException.class, () -> validations.validate(project, first));

		// The user can't validate a content that changed since it was shown
		commit();
		assertThrows(UserException.class, () -> validations.validate(project, first));
		final String second = Validations.fingerprint(project);
		assertEquals(Status.STALE, validations.status(project, second));
		validations.validate(project, second);
		assertEquals(Status.VALID, validations.status(project, second));

		validations.remove(project);
		assertEquals(Status.NONE, validations.status(project, second));
	}

	@Test
	void notUnderGit(@TempDir Path other) {
		assertNull(Validations.fingerprint(other));
		assertThrows(UserException.class, () -> validations.validate(other, null));
	}

	private void commit() throws IOException {
		git("add", "project");
		if (Files.exists(dir.resolve("other"))) {
			git("add", "other");
		}
		git("commit", "-q", "--allow-empty", "-m", "commit");
	}

	private void git(String... arguments) throws IOException {
		final String[] command = new String[arguments.length + 6];
		final String[] options = {"-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgsign=false"};
		System.arraycopy(options, 0, command, 0, options.length);
		System.arraycopy(arguments, 0, command, options.length, arguments.length);
		GitState.git(dir, command).orElseThrow();
	}
}
