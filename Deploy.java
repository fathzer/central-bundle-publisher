import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.regex.*;
import java.util.zip.*;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Builds several independent Maven projects and publishes them to Maven Central as a single deployment.
 * <br>Run with: <code>java Deploy.java</code> from this directory.
 */
public class Deploy {
	record Dependency(String key, boolean test) {}

	record Project(String id, Path dir, String groupId, String artifactId, String version, List<Dependency> dependencies) {
		String key() {
			return groupId + ":" + artifactId;
		}
		String repositoryPath() {
			return groupId.replace('.', '/') + "/" + artifactId + "/" + version + "/";
		}
	}

	private static final Path ROOT = Path.of("").toAbsolutePath();
	private static final Path MERGED_BUNDLE = ROOT.resolve("target/bundle.zip");
	private static final int MAX_LOG_LINES = 4000;

	private final Properties config;
	private final String token;
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
	private final Deque<String> log = new ArrayDeque<>();
	/** Whether a build or an upload is running. Guarded by this. */
	private boolean busy;
	/** The components of the bundle ready to be uploaded, empty if there's none. Guarded by this. */
	private List<String> ready = List.of();
	/** The id of the last deployment sent to the portal, or null. Guarded by this. */
	private String deploymentId;

	private Deploy(Properties config) {
		this.config = config;
		final byte[] random = new byte[24];
		new SecureRandom().nextBytes(random);
		this.token = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
	}

	public static void main(String[] args) throws Exception {
		final Path file = ROOT.resolve(args.length > 0 ? args[0] : "deploy.properties");
		final Properties config = new Properties();
		try (Reader reader = Files.newBufferedReader(file)) {
			config.load(reader);
		}
		new Deploy(config).start();
	}

	private void start() throws IOException {
		final int port = Integer.parseInt(config.getProperty("port", "8642"));
		// Only listen on the loopback interface: this server is able to publish artifacts
		final HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0);
		server.createContext("/", this::handle);
		server.setExecutor(Executors.newFixedThreadPool(4));
		server.start();
		System.out.println("Open http://127.0.0.1:" + server.getAddress().getPort() + "/?token=" + token);
		System.out.println("Press Ctrl+C to stop.");
	}

	/* ---------------- HTTP ---------------- */

	private void handle(HttpExchange exchange) throws IOException {
		try (exchange) {
			try {
				final String path = exchange.getRequestURI().getPath();
				final Map<String, String> query = parseForm(exchange.getRequestURI().getRawQuery());
				// Checking the host protects against DNS rebinding, the token against other web pages and local users
				final String host = exchange.getRequestHeaders().getFirst("Host");
				if (host == null || !host.matches("(127\\.0\\.0\\.1|localhost)(:\\d+)?")) {
					send(exchange, 403, "text/plain", "Forbidden");
					return;
				}
				final String received = path.equals("/") ? query.get("token") : exchange.getRequestHeaders().getFirst("X-Token");
				if (!token.equals(received)) {
					send(exchange, 403, "text/plain", "Forbidden: use the URL printed in the console");
					return;
				}
				final boolean post = "POST".equals(exchange.getRequestMethod());
				if (path.equals("/")) {
					send(exchange, 200, "text/html", Files.readString(ROOT.resolve("index.html")));
				} else if (path.equals("/api/projects")) {
					send(exchange, 200, "application/json", json(describeProjects()));
				} else if (path.equals("/api/state")) {
					send(exchange, 200, "application/json", json(state()));
				} else if (post && path.equals("/api/build")) {
					final Map<String, String> form = readForm(exchange);
					startBuild(Arrays.asList(form.getOrDefault("projects", "").split(",")));
					send(exchange, 202, "application/json", "{}");
				} else if (post && path.equals("/api/publish")) {
					startPublish("true".equals(readForm(exchange).get("automatic")));
					send(exchange, 202, "application/json", "{}");
				} else if (post && path.equals("/api/status")) {
					send(exchange, 200, "application/json", json(Map.of("status", deploymentStatus())));
				} else {
					send(exchange, 404, "text/plain", "Not found");
				}
			} catch (IllegalStateException | IllegalArgumentException e) {
				send(exchange, 409, "text/plain", e.getMessage());
			} catch (Exception e) {
				e.printStackTrace();
				send(exchange, 500, "text/plain", e.toString());
			}
		}
	}

	private static void send(HttpExchange exchange, int code, String type, String body) throws IOException {
		final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
		exchange.getResponseHeaders().set("Cache-Control", "no-store");
		exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
		exchange.sendResponseHeaders(code, bytes.length);
		exchange.getResponseBody().write(bytes);
	}

	private static Map<String, String> readForm(HttpExchange exchange) throws IOException {
		return parseForm(new String(exchange.getRequestBody().readNBytes(65536), StandardCharsets.UTF_8));
	}

	private static Map<String, String> parseForm(String form) {
		final Map<String, String> result = new HashMap<>();
		if (form != null) {
			for (String pair : form.split("&")) {
				final int index = pair.indexOf('=');
				if (index > 0) {
					result.put(URLDecoder.decode(pair.substring(0, index), StandardCharsets.UTF_8),
							URLDecoder.decode(pair.substring(index + 1), StandardCharsets.UTF_8));
				}
			}
		}
		return result;
	}

	/* ---------------- Projects ---------------- */

	/** Reads the projects from disk each time, so that version changes are taken into account without restarting. */
	private List<Project> readProjects() throws Exception {
		final List<Project> result = new ArrayList<>();
		for (String name : config.getProperty("projects", "").split(",")) {
			if (!name.isBlank()) {
				result.add(readProject(ROOT.resolve(name.trim()).normalize()));
			}
		}
		return result;
	}

	private static Project readProject(Path dir) throws Exception {
		final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		final Element root = factory.newDocumentBuilder().parse(dir.resolve("pom.xml").toFile()).getDocumentElement();
		final Element parent = child(root, "parent");
		String groupId = text(root, "groupId");
		if (groupId == null && parent != null) {
			groupId = text(parent, "groupId");
		}
		final String artifactId = text(root, "artifactId");
		final String version = text(root, "version");
		if (groupId == null || artifactId == null || version == null || version.contains("$")) {
			throw new IllegalStateException("Can't read the groupId, artifactId and literal version from " + dir.resolve("pom.xml"));
		}
		final List<Dependency> dependencies = new ArrayList<>();
		final Element list = child(root, "dependencies");
		if (list != null) {
			for (Node node = list.getFirstChild(); node != null; node = node.getNextSibling()) {
				if (node instanceof Element e && e.getTagName().equals("dependency")) {
					dependencies.add(new Dependency(text(e, "groupId") + ":" + text(e, "artifactId"), "test".equals(text(e, "scope"))));
				}
			}
		}
		return new Project(dir.getFileName().toString(), dir, groupId, artifactId, version, dependencies);
	}

	private static Element child(Element element, String name) {
		for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
			if (node instanceof Element e && e.getTagName().equals(name)) {
				return e;
			}
		}
		return null;
	}

	private static String text(Element element, String name) {
		final Element result = child(element, name);
		return result == null ? null : result.getTextContent().trim();
	}

	/** Sorts the projects so that each one is built after the ones it depends on. */
	static List<Project> sort(List<Project> projects) {
		final Map<String, Project> byKey = new LinkedHashMap<>();
		projects.forEach(p -> byKey.put(p.key(), p));
		final Map<String, Set<String>> before = new HashMap<>();
		byKey.keySet().forEach(k -> before.put(k, new HashSet<>()));
		// Test dependencies are added last, and ignored if they create a cycle (sync4j <-> sync4j-test-utils)
		for (boolean test : new boolean[] {false, true}) {
			for (Project p : projects) {
				for (Dependency d : p.dependencies()) {
					if (d.test() == test && byKey.containsKey(d.key()) && !dependsOn(before, d.key(), p.key())) {
						before.get(p.key()).add(d.key());
					}
				}
			}
		}
		final Set<String> done = new LinkedHashSet<>();
		byKey.keySet().forEach(k -> visit(before, k, done));
		return done.stream().map(byKey::get).toList();
	}

	private static boolean dependsOn(Map<String, Set<String>> before, String from, String target) {
		return from.equals(target) || before.get(from).stream().anyMatch(k -> dependsOn(before, k, target));
	}

	private static void visit(Map<String, Set<String>> before, String key, Set<String> done) {
		if (!done.contains(key)) {
			before.get(key).forEach(k -> visit(before, k, done));
			done.add(key);
		}
	}

	private List<Object> describeProjects() throws Exception {
		return readProjects().parallelStream().<Object>map(p -> {
			final Map<String, Object> result = new LinkedHashMap<>();
			result.put("id", p.id());
			result.put("artifact", p.key());
			result.put("version", p.version());
			result.put("published", isPublished(p));
			result.put("latest", latestPublished(p));
			result.put("git", gitState(p.dir()));
			return result;
		}).toList();
	}

	private String repositoryUrl() {
		return config.getProperty("repository.url", "https://repo1.maven.org/maven2/");
	}

	/** @return the latest release on the repository, an empty string if there's none, or null if it can't be known */
	private String latestPublished(Project p) {
		final URI uri = URI.create(repositoryUrl() + p.groupId().replace('.', '/') + "/" + p.artifactId() + "/maven-metadata.xml");
		try {
			final HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).build();
			final HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream body = response.body()) {
				if (response.statusCode() != 200) {
					return response.statusCode() == 404 ? "" : null;
				}
				final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
				factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
				final Element versioning = child(factory.newDocumentBuilder().parse(body).getDocumentElement(), "versioning");
				return versioning == null ? null : text(versioning, "release");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} catch (Exception e) {
			return null;
		}
	}

	/** @return true or false, or null if the repository can't be reached */
	private Boolean isPublished(Project p) {
		final URI uri = URI.create(repositoryUrl() + p.repositoryPath() + p.artifactId() + "-" + p.version() + ".pom");
		try {
			final HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20))
					.method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
			final int code = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
			return code == 200 ? Boolean.TRUE : code == 404 ? Boolean.FALSE : null;
		} catch (IOException e) {
			return null;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		}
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

	/* ---------------- Jobs ---------------- */

	private interface Job {
		void run() throws Exception;
	}

	private synchronized Map<String, Object> state() {
		final Map<String, Object> result = new LinkedHashMap<>();
		result.put("busy", busy);
		result.put("ready", ready);
		result.put("deploymentId", deploymentId);
		synchronized (log) {
			result.put("log", String.join("\n", log));
		}
		return result;
	}

	private void log(String line) {
		synchronized (log) {
			log.add(line);
			while (log.size() > MAX_LOG_LINES) {
				log.removeFirst();
			}
		}
	}

	private synchronized void launch(Job job) {
		busy = true;
		synchronized (log) {
			log.clear();
		}
		new Thread(() -> {
			try {
				job.run();
			} catch (Exception e) {
				log("ERREUR : " + (e.getMessage() == null ? e.toString() : e.getMessage()));
			} finally {
				synchronized (this) {
					busy = false;
				}
			}
		}).start();
	}

	private synchronized void checkIdle() {
		if (busy) {
			throw new IllegalStateException("Une opération est déjà en cours");
		}
	}

	private synchronized void startBuild(List<String> ids) throws Exception {
		checkIdle();
		final List<Project> selected = readProjects().stream().filter(p -> ids.contains(p.id())).toList();
		if (selected.isEmpty()) {
			throw new IllegalArgumentException("Aucun projet sélectionné");
		}
		ready = List.of();
		deploymentId = null;
		launch(() -> build(sort(selected)));
	}

	private void build(List<Project> projects) throws Exception {
		Files.deleteIfExists(MERGED_BUNDLE);
		for (Project p : projects) {
			if (p.version().endsWith("-SNAPSHOT")) {
				throw new IllegalStateException(p.id() + " est en version SNAPSHOT");
			}
			if (Boolean.TRUE.equals(isPublished(p))) {
				throw new IllegalStateException(p.id() + " " + p.version() + " est déjà publié sur Central");
			}
		}
		final List<Path> bundles = new ArrayList<>();
		for (Project p : projects) {
			bundles.add(buildProject(p));
		}
		merge(projects, bundles, MERGED_BUNDLE);
		final List<String> components = projects.stream().map(p -> p.artifactId() + " " + p.version()).toList();
		synchronized (this) {
			ready = components;
		}
		log("");
		log("Bundle prêt : " + MERGED_BUNDLE + " (" + String.join(", ", components) + ")");
	}

	private Path buildProject(Project p) throws Exception {
		final List<String> command = new ArrayList<>();
		command.add(config.getProperty("mvn", System.getProperty("os.name").startsWith("Windows") ? "mvn.cmd" : "mvn"));
		// skipPublishing: central-publishing-maven-plugin creates the bundle but doesn't upload it.
		// clean: prevents artifacts of previous versions from staying in the bundle.
		// No -B: in batch mode, maven-gpg-plugin forbids pinentry ("--pinentry-mode error") and signing fails.
		Collections.addAll(command, "-ntp", "-Dstyle.color=never", "clean", "deploy", "-DskipPublishing=true");
		final String settings = config.getProperty("settings");
		if (settings != null) {
			Collections.addAll(command, "-s", settings);
		}
		for (String arg : config.getProperty("mvn.args", "").split("\\s+")) {
			if (!arg.isEmpty()) {
				command.add(arg);
			}
		}
		log("");
		log("=== " + p.id() + " " + p.version() + " : " + String.join(" ", command));
		final Process process = new ProcessBuilder(command).directory(p.dir().toFile()).redirectErrorStream(true).start();
		process.getOutputStream().close();
		boolean skipped = false;
		try (BufferedReader reader = process.inputReader()) {
			for (String line = reader.readLine(); line != null; line = reader.readLine()) {
				skipped |= line.contains("Skipping Central Release Publishing");
				log(line);
			}
		}
		final int code = process.waitFor();
		if (code != 0) {
			throw new IllegalStateException("La construction de " + p.id() + " a échoué (code " + code + ")");
		}
		if (!skipped) {
			throw new IllegalStateException(p.id() + " : le plugin n'a pas confirmé qu'il n'a rien envoyé. Vérifiez le Portal.");
		}
		return p.dir().resolve("target/central-publishing/central-bundle.zip");
	}

	/** Merges the bundles, after checking that each one only contains its signed component. */
	private static void merge(List<Project> projects, List<Path> bundles, Path target) throws IOException {
		Files.createDirectories(target.getParent());
		final Path temp = target.resolveSibling(target.getFileName() + ".tmp");
		try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(temp))) {
			for (int i = 0; i < projects.size(); i++) {
				final Project p = projects.get(i);
				try (ZipFile zip = new ZipFile(bundles.get(i).toFile())) {
					final List<? extends ZipEntry> entries = zip.stream().filter(e -> !e.isDirectory()).toList();
					final Set<String> names = new HashSet<>();
					entries.forEach(e -> names.add(e.getName()));
					final String pom = p.repositoryPath() + p.artifactId() + "-" + p.version() + ".pom";
					if (!names.contains(pom)) {
						throw new IOException(p.id() + " : " + pom + " absent du bundle");
					}
					for (String name : names) {
						if (!name.startsWith(p.repositoryPath())) {
							throw new IOException(p.id() + " : fichier inattendu dans le bundle : " + name);
						}
						if (name.matches(".*\\.(pom|jar)") && !names.contains(name + ".asc")) {
							throw new IOException(p.id() + " : signature GPG absente pour " + name);
						}
					}
					for (ZipEntry entry : entries) {
						out.putNextEntry(new ZipEntry(entry.getName()));
						try (InputStream in = zip.getInputStream(entry)) {
							in.transferTo(out);
						}
						out.closeEntry();
					}
				}
			}
		}
		Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
	}

	/* ---------------- Central Portal ---------------- */

	private synchronized void startPublish(boolean automatic) {
		checkIdle();
		if (ready.isEmpty()) {
			throw new IllegalStateException("Aucun bundle prêt : construisez-le d'abord");
		}
		final List<String> components = ready;
		// A bundle can only be sent once. After a failure, check the portal and build again.
		ready = List.of();
		launch(() -> publish(components, automatic));
	}

	private void publish(List<String> components, boolean automatic) throws Exception {
		final String boundary = "bundle-" + UUID.randomUUID();
		final String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"bundle\"; filename=\"bundle.zip\"\r\n"
				+ "Content-Type: application/octet-stream\r\n\r\n";
		final String tail = "\r\n--" + boundary + "--\r\n";
		final String name = URLEncoder.encode(String.join(", ", components), StandardCharsets.UTF_8);
		final URI uri = URI.create(centralUrl() + "/api/v1/publisher/upload?name=" + name
				+ "&publishingType=" + (automatic ? "AUTOMATIC" : "USER_MANAGED"));
		final HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(5))
				.header("Authorization", authorization())
				.header("Content-Type", "multipart/form-data; boundary=" + boundary)
				.POST(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(head),
						HttpRequest.BodyPublishers.ofFile(MERGED_BUNDLE), HttpRequest.BodyPublishers.ofString(tail)))
				.build();
		log("Envoi de " + String.join(", ", components) + " à " + centralUrl());
		final HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() != 201) {
			throw new IllegalStateException("Envoi refusé (HTTP " + response.statusCode() + ") : " + response.body());
		}
		final String id = response.body().trim();
		synchronized (this) {
			deploymentId = id;
		}
		log("Déploiement créé : " + id);
		log(automatic ? "Il sera publié automatiquement s'il est valide."
				: "Validez la publication sur " + centralUrl() + "/publishing/deployments");
	}

	private String deploymentStatus() throws Exception {
		final String id;
		synchronized (this) {
			id = deploymentId;
		}
		if (id == null) {
			throw new IllegalStateException("Aucun déploiement envoyé");
		}
		final URI uri = URI.create(centralUrl() + "/api/v1/publisher/status?id=" + URLEncoder.encode(id, StandardCharsets.UTF_8));
		final HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
				.header("Authorization", authorization()).POST(HttpRequest.BodyPublishers.noBody()).build();
		final HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode() + " : " + response.body());
		}
		return response.body();
	}

	private String centralUrl() {
		return config.getProperty("central.url", "https://central.sonatype.com");
	}

	/** Reads the portal credentials from the Maven settings. They are never logged nor sent to the browser. */
	private String authorization() throws Exception {
		final String serverId = config.getProperty("server.id", "ReleaseFathzer");
		final String path = config.getProperty("settings");
		final Path settings = path != null ? Path.of(path) : Path.of(System.getProperty("user.home"), ".m2", "settings.xml");
		final var servers = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(settings.toFile())
				.getElementsByTagName("server");
		for (int i = 0; i < servers.getLength(); i++) {
			final Element server = (Element) servers.item(i);
			if (serverId.equals(text(server, "id"))) {
				final String user = text(server, "username");
				final String password = text(server, "password");
				if (user == null || password == null || Pattern.matches("\\{.*\\}|\\$\\{.*\\}", password)) {
					throw new IllegalStateException("Le serveur " + serverId + " doit avoir un username et un password en clair");
				}
				return "Bearer " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
			}
		}
		throw new IllegalStateException("Serveur " + serverId + " introuvable dans " + settings);
	}

	/* ---------------- JSON ---------------- */

	private static String json(Object value) {
		if (value == null || value instanceof Boolean || value instanceof Number) {
			return String.valueOf(value);
		}
		if (value instanceof Map<?, ?> map) {
			return map.entrySet().stream().map(e -> json(e.getKey().toString()) + ":" + json(e.getValue()))
					.collect(java.util.stream.Collectors.joining(",", "{", "}"));
		}
		if (value instanceof List<?> list) {
			return list.stream().map(Deploy::json).collect(java.util.stream.Collectors.joining(",", "[", "]"));
		}
		final StringBuilder result = new StringBuilder("\"");
		for (char c : value.toString().toCharArray()) {
			if (c == '"' || c == '\\') {
				result.append('\\').append(c);
			} else if (c < 0x20) {
				result.append(String.format("\\u%04x", (int) c));
			} else {
				result.append(c);
			}
		}
		return result.append('"').toString();
	}
}
