package com.fathzer.centralbundle;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

import org.w3c.dom.Element;

/** The servers of a Maven settings file. Credentials are never logged nor sent to the browser. */
final class MavenSettings {
	private MavenSettings() {}

	/** @return the settings file of a configuration, the user's one by default */
	static Path file(Config config) {
		final Path result = config.path("settings");
		return result != null ? result : defaultFile();
	}

	static Path defaultFile() {
		return Path.of(System.getProperty("user.home"), ".m2", "settings.xml");
	}

	/** @return the server ids, an empty list if the file doesn't exist */
	static List<String> serverIds(Path file) throws IOException {
		return Files.exists(file) ? servers(file).stream().map(s -> Xml.text(s, "id")).filter(Objects::nonNull).toList() : List.of();
	}

	/** @return the server to use: the configured one, or the only one of the settings */
	static String serverId(Config config) throws IOException {
		final String result = config.get("server.id");
		if (result != null) {
			return result;
		}
		final List<String> ids = serverIds(file(config));
		if (ids.size() != 1) {
			throw new IllegalStateException("Choisissez le serveur dans la configuration");
		}
		return ids.get(0);
	}

	/** @return the value of the Authorization header expected by the Central Portal */
	static String authorization(Config config) throws IOException {
		final String id = serverId(config);
		final Path file = file(config);
		for (Element server : servers(file)) {
			if (id.equals(Xml.text(server, "id"))) {
				final String user = Xml.text(server, "username");
				final String password = Xml.text(server, "password");
				if (user == null || password == null || password.matches("\\{.*\\}|\\$\\{.*\\}")) {
					throw new IllegalStateException("Le serveur " + id + " doit avoir un username et un password en clair");
				}
				return "Bearer " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
			}
		}
		throw new IllegalStateException("Serveur " + id + " introuvable dans " + file);
	}

	private static List<Element> servers(Path file) throws IOException {
		return Xml.children(Xml.child(Xml.parse(file), "servers"), "server");
	}
}
