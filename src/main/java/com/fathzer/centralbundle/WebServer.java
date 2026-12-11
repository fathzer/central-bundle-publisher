package com.fathzer.centralbundle;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** The local web interface. */
class WebServer {
	private static final String JSON = "application/json";
	private static final String TEXT = "text/plain";
	/** The parameter that names a configuration. */
	private static final String CONFIG = "config";
	private static final System.Logger LOGGER = System.getLogger(WebServer.class.getName());
	/** A page that was silent longer than this is considered closed. */
	static final Duration PAGE_TIMEOUT = Duration.ofMillis(2500);

	private final ConfigStore store;
	private final Publisher publisher;
	private final String token;
	private HttpServer server;
	/** When an open page was last heard of (see System.nanoTime), null if never. */
	private volatile Long lastPageRequest;

	WebServer(ConfigStore store, Publisher publisher, String token) {
		this.store = store;
		this.publisher = publisher;
		this.token = token;
	}

	void start(int port) throws IOException {
		// Only listen on the loopback interface: this server is able to publish artifacts
		server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0);
		server.createContext("/", this::handle);
		server.setExecutor(Executors.newFixedThreadPool(4));
		server.start();
	}

	/** @return the address of the page, without the token: it works once a browser knows it */
	String address() {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/";
	}

	/** @return the address that gives the token to the browser */
	String url() {
		return address() + "?token=" + token;
	}

	void stop() {
		server.stop(0);
	}

	/** @return true if an open page was heard of during the last given duration. Pages ask for the state every second. */
	boolean hasActivePage(Duration within) {
		final Long last = lastPageRequest;
		return last != null && System.nanoTime() - last <= within.toNanos();
	}

	private void handle(HttpExchange exchange) throws IOException {
		try (exchange) {
			// The language of the page
			final Messages messages = Messages.of(exchange.getRequestHeaders().getFirst("X-Lang"));
			try {
				route(exchange, messages);
			} catch (UserException e) {
				send(exchange, 409, TEXT, e.getMessage(messages));
			} catch (IllegalStateException | IllegalArgumentException e) {
				send(exchange, 409, TEXT, e.getMessage());
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				send(exchange, 500, TEXT, "Interrupted");
			} catch (IOException | RuntimeException e) {
				LOGGER.log(System.Logger.Level.ERROR, "A request failed", e);
				send(exchange, 500, TEXT, e.getMessage() == null ? e.toString() : e.getMessage());
			}
		}
	}

	private void route(HttpExchange exchange, Messages messages) throws IOException, InterruptedException {
		final String path = exchange.getRequestURI().getPath();
		final Map<String, String> query = parseForm(exchange.getRequestURI().getRawQuery());
		// Checking the host protects against DNS rebinding, the token against other web pages
		final String host = exchange.getRequestHeaders().getFirst("Host");
		if (host == null || !host.matches("(127\\.0\\.0\\.1|localhost)(:\\d+)?")) {
			send(exchange, 403, TEXT, "Forbidden");
			return;
		}
		final boolean get = "GET".equals(exchange.getRequestMethod());
		// The page and its texts contain nothing private, they are needed to explain that the token is missing
		if (get && path.equals("/")) {
			send(exchange, 200, "text/html", page());
		} else if (get && path.equals("/api/messages")) {
			sendJson(exchange, messages.all());
		} else if (!token.equals(exchange.getRequestHeaders().getFirst("X-Token"))) {
			send(exchange, 403, TEXT, messages.get("ui.forbidden"));
		} else if (get) {
			get(exchange, path, query, messages);
		} else if ("POST".equals(exchange.getRequestMethod())) {
			post(exchange, path, parseForm(new String(exchange.getRequestBody().readNBytes(65536), StandardCharsets.UTF_8)),
					messages);
		} else {
			send(exchange, 405, TEXT, "Method not allowed");
		}
	}

	private void get(HttpExchange exchange, String path, Map<String, String> query, Messages messages) throws IOException {
		switch (path) {
			case "/api/pages" -> sendJson(exchange, Map.of("active", hasActivePage(PAGE_TIMEOUT)));
			case "/api/configs" -> sendJson(exchange, store.names());
			case "/api/config" -> sendJson(exchange, describe(store.load(query.get("name"))));
			case "/api/servers" -> {
				final String settings = query.getOrDefault("settings", "");
				final Config config = new Config("servers",
						Map.of("settings", settings, "base.dir", query.getOrDefault("baseDir", "")));
				sendJson(exchange, MavenSettings.serverIds(MavenSettings.file(config)));
			}
			case "/api/projects" -> sendJson(exchange, publisher.describe(store.load(query.get(CONFIG)),
					store.validations(), messages));
			case "/api/state" -> {
				lastPageRequest = System.nanoTime();
				final Map<String, Object> state = new LinkedHashMap<>(publisher.state());
				// Lets a page know that it has to be reloaded after an update of the application
				state.put("page", Integer.toHexString(page().hashCode()));
				sendJson(exchange, state);
			}
			default -> send(exchange, 404, TEXT, "Not found");
		}
	}

	private void post(HttpExchange exchange, String path, Map<String, String> form, Messages messages)
			throws IOException, InterruptedException {
		switch (path) {
			case "/api/config/save" -> save(form);
			case "/api/config/delete" -> store.delete(form.get("name"));
			case "/api/detect" -> {
				final Detector.Result result = Detector.detect(new Config("detect", form));
				sendJson(exchange, Map.of("added", result.added(), "duplicates", result.duplicates(),
						"unsupported", result.unsupported()));
				return;
			}
			case "/api/validate" -> validate(form);
			case "/api/build" -> publisher.startBuild(store.load(form.get(CONFIG)),
					// Directory names may contain commas, but not new lines
					Arrays.asList(form.getOrDefault("projects", "").split("\n")), messages);
			case "/api/publish" -> publisher.startPublish("true".equals(form.get("automatic")), messages);
			case "/api/status" -> {
				sendJson(exchange, Map.of("status", publisher.deploymentStatus()));
				return;
			}
			case "/api/quit" -> {
				if (publisher.isBusy()) {
					throw new UserException("error.busy");
				}
				sendJson(exchange, Map.of());
				exchange.close();
				System.exit(0);
			}
			default -> {
				send(exchange, 404, TEXT, "Not found");
				return;
			}
		}
		sendJson(exchange, Map.of());
	}

	private void validate(Map<String, String> form) throws IOException {
		// Only the projects of a configuration can be validated
		final Path dir = store.load(form.get(CONFIG)).projects().stream().filter(p -> p.toString().equals(form.get("id")))
				.findAny().orElseThrow(() -> new UserException("error.noProject"));
		if ("true".equals(form.get("validated"))) {
			store.validations().validate(dir, form.get("fingerprint"));
		} else {
			store.validations().remove(dir);
		}
	}

	private void save(Map<String, String> form) throws IOException {
		final String previous = form.get("previousName");
		// Keys that are not editable in the page are kept
		final Map<String, String> values = new TreeMap<>();
		if (previous != null) {
			values.putAll(store.load(previous).values());
		}
		// A key that is not sent keeps its value
		Config.EDITABLE.stream().filter(form::containsKey).forEach(key -> values.put(key, form.get(key)));
		store.save(new Config(form.getOrDefault("name", "").trim(), values), previous);
	}

	private static Map<String, Object> describe(Config config) {
		final Map<String, Object> values = new LinkedHashMap<>();
		Config.EDITABLE.forEach(key -> values.put(key, config.get(key, "")));
		// The effective criteria, including the default ones
		final SelectionCriteria criteria = SelectionCriteria.of(config);
		values.put(SelectionCriteria.BRANCHES_KEY, String.join(",", criteria.branches()));
		values.put(SelectionCriteria.COMMITTED_KEY, String.valueOf(criteria.committed()));
		values.put(SelectionCriteria.PUSHED_KEY, String.valueOf(criteria.pushed()));
		values.put(SelectionCriteria.VALIDATED_KEY, String.valueOf(criteria.validated()));
		return Map.of("name", config.name(), "title", config.title(), "values", values);
	}

	/** The page, with the icon embedded: a separate request for it couldn't send the token. */
	static String page() throws IOException {
		final String icon = Base64.getEncoder().encodeToString(resource("icon.svg"));
		return new String(resource("index.html"), StandardCharsets.UTF_8).replace("{icon}", "data:image/svg+xml;base64," + icon);
	}

	private static byte[] resource(String name) throws IOException {
		try (InputStream in = WebServer.class.getResourceAsStream(name)) {
			return in.readAllBytes();
		}
	}

	private static void sendJson(HttpExchange exchange, Object value) throws IOException {
		send(exchange, 200, JSON, Json.write(value));
	}

	private static void send(HttpExchange exchange, int code, String type, String body) throws IOException {
		final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
		exchange.getResponseHeaders().set("Cache-Control", "no-store");
		exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
		exchange.sendResponseHeaders(code, bytes.length);
		exchange.getResponseBody().write(bytes);
	}

	static Map<String, String> parseForm(String form) {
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
}
