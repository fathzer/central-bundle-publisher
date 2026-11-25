package com.fathzer.centralbundle;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The configurations of the user, one properties file each. */
class ConfigStore {
	private static final String EXTENSION = ".properties";
	/** Names are used as file and directory names: this prevents going out of the store. */
	private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_-][\\p{L}\\p{N} ._-]{0,60}");

	private final Path directory;

	ConfigStore(Path directory) {
		this.directory = directory;
	}

	List<String> names() throws IOException {
		if (!Files.isDirectory(directory)) {
			return List.of();
		}
		try (Stream<Path> files = Files.list(directory)) {
			return files.map(f -> f.getFileName().toString()).filter(f -> f.endsWith(EXTENSION))
					.map(f -> f.substring(0, f.length() - EXTENSION.length())).filter(f -> NAME.matcher(f).matches())
					.sorted(String.CASE_INSENSITIVE_ORDER).toList();
		}
	}

	Config load(String name) throws IOException {
		try {
			return new Config(name, read(file(name)));
		} catch (NoSuchFileException e) {
			throw new IllegalArgumentException("Configuration inconnue : " + name);
		}
	}

	/** Saves a configuration.
	 * @param config The configuration to save
	 * @param previousName The name it had before being edited, or null if it is a new one
	 */
	void save(Config config, String previousName) throws IOException {
		final Path target = file(config.name());
		if (!config.name().equals(previousName) && Files.exists(target)) {
			throw new IllegalArgumentException("La configuration " + config.name() + " existe déjà");
		}
		Files.createDirectories(directory);
		final Properties properties = new Properties();
		properties.putAll(config.values());
		final Path temp = Files.createTempFile(directory, "config", ".tmp");
		try (Writer writer = Files.newBufferedWriter(temp)) {
			properties.store(writer, "central-bundle-publisher configuration");
		}
		Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
		if (previousName != null && !previousName.equals(config.name())) {
			Files.deleteIfExists(file(previousName));
		}
	}

	void delete(String name) throws IOException {
		Files.deleteIfExists(file(name));
	}

	/** Adds an external properties file. Without a base.dir, its relative paths are resolved against its directory.
	 * @return the name of the new configuration
	 */
	String importFile(Path file) throws IOException {
		final String fileName = file.getFileName().toString();
		final String name = fileName.endsWith(EXTENSION) ? fileName.substring(0, fileName.length() - EXTENSION.length()) : fileName;
		final Map<String, String> values = read(file);
		final Path parent = file.toAbsolutePath().getParent();
		final String base = values.get("base.dir");
		if (base == null || base.isBlank()) {
			values.put("base.dir", parent.toString());
		}
		save(new Config(name, values), null);
		return name;
	}

	private Path file(String name) {
		if (name == null || !NAME.matcher(name).matches()) {
			throw new IllegalArgumentException("Nom de configuration invalide (lettres, chiffres, espaces, points, - et _) : " + name);
		}
		return directory.resolve(name + EXTENSION);
	}

	private static Map<String, String> read(Path file) throws IOException {
		final Properties properties = new Properties();
		try (Reader reader = Files.newBufferedReader(file)) {
			properties.load(reader);
		}
		final Map<String, String> result = new TreeMap<>();
		properties.stringPropertyNames().forEach(k -> result.put(k, properties.getProperty(k)));
		return result;
	}
}
