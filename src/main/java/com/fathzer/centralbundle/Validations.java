package com.fathzer.centralbundle;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Properties;

/**
 * The projects the user declared as validated.
 * <br>A validation applies to the content of the project directory, as git knows it: any change in it makes the
 * validation stale, while a squash or a merge that keeps the same content doesn't.
 */
class Validations {
	enum Status {
		NONE, VALID, STALE
	}

	private final Path file;

	Validations(Path file) {
		this.file = file;
	}

	/** @return what identifies the content of a project, or null if it can't be validated: not committed, or not under git */
	static String fingerprint(Path dir) {
		try {
			// Only the project directory matters: its repository may contain other things
			final Optional<List<String>> changes = GitState.git(dir, "status", "--porcelain", "--", ".");
			if (changes.isEmpty() || !changes.get().isEmpty()) {
				return null;
			}
			// The id of the git tree of the directory only depends on its content
			return GitState.git(dir, "rev-parse", "HEAD:./").filter(lines -> !lines.isEmpty()).map(lines -> lines.get(0))
					.orElse(null);
		} catch (IOException e) {
			return null;
		}
	}

	/**
	 * @param dir A project directory
	 * @param fingerprint Its current fingerprint
	 */
	synchronized Status status(Path dir, String fingerprint) throws IOException {
		final String validated = read().getProperty(dir.toString());
		if (validated == null) {
			return Status.NONE;
		}
		return validated.equals(fingerprint) ? Status.VALID : Status.STALE;
	}

	/** Declares the current content of a project as validated.
	 * @param dir The project directory
	 * @param seen The fingerprint the user was shown, to not validate a content that changed since then
	 */
	synchronized void validate(Path dir, String seen) throws IOException {
		final String current = fingerprint(dir);
		if (current == null || !current.equals(seen)) {
			throw new UserException("error.validation.changed");
		}
		final Properties validations = read();
		validations.setProperty(dir.toString(), current);
		write(validations);
	}

	synchronized void remove(Path dir) throws IOException {
		final Properties validations = read();
		if (validations.remove(dir.toString()) != null) {
			write(validations);
		}
	}

	private Properties read() throws IOException {
		final Properties result = new Properties();
		try (Reader reader = Files.newBufferedReader(file)) {
			result.load(reader);
		} catch (NoSuchFileException e) {
			// Nothing was validated yet
		}
		return result;
	}

	private void write(Properties validations) throws IOException {
		final StringWriter content = new StringWriter();
		validations.store(content, "central-bundle-publisher validated projects");
		PrivateFiles.write(file, content.toString());
	}
}
