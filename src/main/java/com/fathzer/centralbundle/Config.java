package com.fathzer.centralbundle;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A named set of properties that describes what to publish. */
record Config(String name, Map<String, String> values) {
	/** The keys that can be modified in the web page. The others can only be modified in the file. */
	static final List<String> EDITABLE = List.of("title", "base.dir", "projects", "server.id", "settings", "bundle.dir", "mvn.args",
			SelectionCriteria.BRANCHES_KEY, SelectionCriteria.COMMITTED_KEY, SelectionCriteria.PUSHED_KEY,
			SelectionCriteria.VALIDATED_KEY,
			Detector.GROUPS, Detector.INCLUDE, Detector.EXCLUDE);

	/** The directory relative paths start from when base.dir is not set. */
	static final String DEFAULT_BASE_DIR = "~/git";

	Config {
		final Map<String, String> cleaned = new TreeMap<>();
		values.forEach((k, v) -> {
			// An empty list of branches means "any branch": it differs from an absent one, which means the default branches
			if (v != null && (!v.isBlank() || SelectionCriteria.BRANCHES_KEY.equals(k))) {
				cleaned.put(k, v.trim());
			}
		});
		values = java.util.Collections.unmodifiableMap(cleaned);
	}

	String get(String key) {
		return values.get(key);
	}

	String get(String key, String defaultValue) {
		return values.getOrDefault(key, defaultValue);
	}

	String title() {
		return get("title", name);
	}

	/** The project directories. In the properties, they are separated by commas or new lines. */
	List<Path> projects() {
		final List<Path> result = new ArrayList<>();
		for (String project : get("projects", "").split("[,\\r\\n]+")) {
			if (!project.isBlank()) {
				result.add(resolve(project.trim()));
			}
		}
		return result;
	}

	/** @return the path of a property, or null if it is not set */
	Path path(String key) {
		final String value = get(key);
		return value == null ? null : resolve(value);
	}

	/** The absolute directory relative paths start from. */
	Path baseDirectory() {
		final Path result = expand(get("base.dir", DEFAULT_BASE_DIR));
		if (!result.isAbsolute()) {
			throw new UserException("error.config.relativeBase", result);
		}
		return result.normalize();
	}

	private Path resolve(String value) {
		final Path result = expand(value);
		return (result.isAbsolute() ? result : baseDirectory().resolve(result)).normalize();
	}

	/** Replaces a leading ~ by the user's home directory. */
	private static Path expand(String value) {
		if (value.equals("~") || value.startsWith("~/")) {
			return Path.of(System.getProperty("user.home") + value.substring(1));
		}
		return Path.of(value);
	}
}
