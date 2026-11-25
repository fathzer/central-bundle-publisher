package com.fathzer.centralbundle;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Runs the builds and the uploads, one at a time. */
class Publisher {
	private static final int MAX_LOG_LINES = 4000;
	private static final String DEPLOY_GOAL = "org.apache.maven.plugins:maven-deploy-plugin:3.1.4:deploy";

	/** A bundle and the configuration it was built with. */
	private record Bundle(Config config, Path file, List<String> components) {}

	private interface Job {
		void run() throws IOException, InterruptedException;
	}

	private final Path cache;
	private final Deque<String> log = new ArrayDeque<>();
	private boolean busy;
	/** The bundle ready to be uploaded, or null. */
	private Bundle ready;
	/** The configuration and id of the last deployment sent to the portal, or null. */
	private Config deploymentConfig;
	private String deploymentId;

	Publisher(Path cache) {
		this.cache = cache;
	}

	/** Describes the projects of a configuration. A project that can't be read is reported with an error. */
	List<Object> describe(Config config) {
		final Central central = new Central(config);
		return config.projects().parallelStream().<Object>map(dir -> {
			final Map<String, Object> result = new LinkedHashMap<>();
			result.put("id", dir.toString());
			try {
				final Project p = Project.read(dir);
				result.put("artifact", p.key());
				result.put("version", p.version());
				result.put("published", central.isPublished(p));
				result.put("latest", central.latestPublished(p));
				result.put("git", gitState(dir));
			} catch (IOException e) {
				result.put("error", e.toString());
			}
			return result;
		}).toList();
	}

	synchronized Map<String, Object> state() {
		final Map<String, Object> result = new LinkedHashMap<>();
		result.put("busy", busy);
		result.put("ready", ready == null ? List.of() : ready.components());
		result.put("readyConfig", ready == null ? null : ready.config().name());
		result.put("bundle", ready == null ? null : ready.file().toString());
		result.put("deploymentId", deploymentId);
		synchronized (log) {
			result.put("log", String.join("\n", log));
		}
		return result;
	}

	synchronized boolean isBusy() {
		return busy;
	}

	/** Builds the bundle of some projects of a configuration.
	 * @param config The configuration
	 * @param ids The ids (directories) of the projects to publish
	 */
	synchronized void startBuild(Config config, List<String> ids) throws IOException {
		checkIdle();
		final List<Project> selected = new ArrayList<>();
		for (Path dir : config.projects()) {
			if (ids.contains(dir.toString())) {
				selected.add(Project.read(dir));
			}
		}
		if (selected.isEmpty()) {
			throw new IllegalArgumentException("Aucun projet sélectionné");
		}
		final Path directory = config.path("bundle.dir");
		final Path target = (directory != null ? directory : cache.resolve(config.name())).resolve("bundle.zip");
		ready = null;
		deploymentId = null;
		launch(() -> build(config, Project.sort(selected), target));
	}

	synchronized void startPublish(boolean automatic) {
		checkIdle();
		if (ready == null) {
			throw new IllegalStateException("Aucun bundle prêt : construisez-le d'abord");
		}
		final Bundle bundle = ready;
		// A bundle can only be sent once. After a failure, check the portal and build again.
		ready = null;
		launch(() -> publish(bundle, automatic));
	}

	String deploymentStatus() throws IOException, InterruptedException {
		final Config config;
		final String id;
		synchronized (this) {
			config = deploymentConfig;
			id = deploymentId;
		}
		if (id == null) {
			throw new IllegalStateException("Aucun déploiement envoyé");
		}
		return new Central(config).status(id);
	}

	private void build(Config config, List<Project> projects, Path target) throws IOException, InterruptedException {
		final Central central = new Central(config);
		Files.deleteIfExists(target);
		for (Project p : projects) {
			if (p.isSnapshot()) {
				throw new IllegalStateException(p.id() + " est en version SNAPSHOT : elle ne peut pas être publiée dans un bundle");
			}
			if (Boolean.TRUE.equals(central.isPublished(p))) {
				throw new IllegalStateException(p.id() + " " + p.version() + " est déjà publié sur Central");
			}
		}
		final List<Path> directories = new ArrayList<>();
		for (Project p : projects) {
			directories.add(buildProject(config, p));
		}
		Bundles.create(projects, directories, target);
		final List<String> components = projects.stream().map(p -> p.artifactId() + " " + p.version()).toList();
		synchronized (this) {
			ready = new Bundle(config, target, components);
		}
		log("");
		log("Bundle prêt : " + target + " (" + String.join(", ", components) + ")");
	}

	/** Builds a project.
	 * @return the directory, with the layout of a Maven repository, that contains its artifacts
	 */
	private Path buildProject(Config config, Project p) throws IOException, InterruptedException {
		// Inside target, so that "clean" removes the files of a previous build
		final Path staging = p.dir().resolve("target/central-bundle-staging").toAbsolutePath();
		final List<String> command = new ArrayList<>();
		command.add(config.get("mvn", System.getProperty("os.name").startsWith("Windows") ? "mvn.cmd" : "mvn"));
		// The "deploy" phase is never run, so no publishing plugin can upload anything. The artifacts are copied to a local
		// directory by calling maven-deploy-plugin directly. "install" lets the next projects depend on this one.
		// No -B: in batch mode, maven-gpg-plugin forbids pinentry ("--pinentry-mode error") and signing fails.
		Collections.addAll(command, "-ntp", "-Dstyle.color=never", "clean", "install", DEPLOY_GOAL,
				"-DaltDeploymentRepository=bundle::" + staging.toUri());
		final Path settings = config.path("settings");
		if (settings != null) {
			Collections.addAll(command, "-s", settings.toString());
		}
		for (String arg : config.get("mvn.args", "").split("\\s+")) {
			if (!arg.isEmpty()) {
				command.add(arg);
			}
		}
		log("");
		log("=== " + p.id() + " " + p.version() + " : " + String.join(" ", command));
		final Process process = new ProcessBuilder(command).directory(p.dir().toFile()).redirectErrorStream(true).start();
		process.getOutputStream().close();
		try (BufferedReader reader = process.inputReader()) {
			for (String line = reader.readLine(); line != null; line = reader.readLine()) {
				log(line);
			}
		}
		final int code = process.waitFor();
		if (code != 0) {
			throw new IllegalStateException("La construction de " + p.id() + " a échoué (code " + code + ")");
		}
		return staging;
	}

	private void publish(Bundle bundle, boolean automatic) throws IOException, InterruptedException {
		final Central central = new Central(bundle.config());
		final String name = String.join(", ", bundle.components());
		log("Envoi de " + name + " à " + central.portalUrl());
		final String id = central.upload(bundle.file(), name, automatic);
		synchronized (this) {
			deploymentConfig = bundle.config();
			deploymentId = id;
		}
		log("Déploiement créé : " + id);
		log(automatic ? "Il sera publié automatiquement s'il est valide."
				: "Validez la publication sur " + central.portalUrl() + "/publishing/deployments");
	}

	private static String gitState(Path dir) {
		try {
			final Process process = new ProcessBuilder("git", "status", "--porcelain", "--branch").directory(dir.toFile()).start();
			final List<String> lines = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).lines().toList();
			if (process.waitFor() != 0 || lines.isEmpty()) {
				return "pas un dépôt git";
			}
			final String branch = lines.get(0).substring(3).split("\\.\\.\\.")[0];
			return lines.size() == 1 ? branch : branch + " (modifications non commitées)";
		} catch (IOException e) {
			return "git indisponible";
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return "git indisponible";
		}
	}

	private void log(String line) {
		synchronized (log) {
			log.add(line);
			while (log.size() > MAX_LOG_LINES) {
				log.removeFirst();
			}
		}
	}

	private void launch(Job job) {
		busy = true;
		synchronized (log) {
			log.clear();
		}
		new Thread(() -> {
			try {
				job.run();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				log("ERREUR : interrompu");
			} catch (IOException | RuntimeException e) {
				log("ERREUR : " + (e.getMessage() == null ? e.toString() : e.getMessage()));
			} finally {
				synchronized (this) {
					busy = false;
				}
			}
		}).start();
	}

	private void checkIdle() {
		if (busy) {
			throw new IllegalStateException("Une opération est déjà en cours");
		}
	}
}
