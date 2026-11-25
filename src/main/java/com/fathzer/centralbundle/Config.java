package com.fathzer.centralbundle;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A named set of properties that describes what to publish. */
record Config(String name, Map<String, String> values) {
	/** The keys that can be modified in the web page. The others can only be modified in the file. */
	static final List<String> EDITABLE = List.of("title", "base.dir", "projects", "server.id", "settings", "bundle.dir", "mvn.args");

	/** The directory relative paths start from when base.dir is not set. */
	static final String DEFAULT_BASE_DIR = "~/git";

	Config {
		final Map<String, String> cleaned = new TreeMap<>();
		values.forEach((k, v) -> {
			if (v != null && !v.isBlank()) {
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

	private Path resolve(String value) {
		Path result = expand(value);
		if (!result.isAbsolute()) {
			final Path base = expand(get("base.dir", DEFAULT_BASE_DIR));
			if (!base.isAbsolute()) {
				throw new IllegalStateException("Le dossier de base doit être un chemin absolu ou commencer par ~ : " + base);
			}
			result = base.resolve(result);
		}
		return result.normalize();
	}

	/** Replaces a leading ~ by the user's home directory. */
	private static Path expand(String value) {
		if (value.equals("~") || value.startsWith("~/")) {
			return Path.of(System.getProperty("user.home") + value.substring(1));
		}
		return Path.of(value);
	}
}
