package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class WebServerTest {
	@TempDir
	Path dir;

	@Test
	void pageEmbedsTheIcon() throws IOException {
		assertTrue(WebServer.page().contains("href=\"data:image/svg+xml;base64,PHN2Zy"));
	}

	@Test
	void onlyThePageAndItsTextsAreAccessibleWithoutToken() throws IOException, InterruptedException {
		final WebServer server = new WebServer(new ConfigStore(dir), new Publisher(dir), "secret");
		server.start(0);
		try {
			assertEquals(200, get(server, "", null).statusCode());
			assertEquals(200, get(server, "api/messages", null).statusCode());
			for (String path : new String[] {"api/configs", "api/state", "api/pages"}) {
				assertEquals(403, get(server, path, null).statusCode(), path);
				assertEquals(403, get(server, path, "wrong").statusCode(), path);
			}
			assertEquals("{\"active\":false}", get(server, "api/pages", "secret").body());
			assertFalse(server.hasActivePage(Duration.ofMinutes(1)));
			assertTrue(get(server, "api/state", "secret").body().contains("\"page\":"));
			assertEquals("{\"active\":true}", get(server, "api/pages", "secret").body());
		} finally {
			server.stop();
		}
	}

	@Test
	void foreignHostsAndOtherMethodsAreRejected() throws IOException, InterruptedException {
		final WebServer server = new WebServer(new ConfigStore(dir), new Publisher(dir), "secret");
		server.start(0);
		try {
			// HttpClient doesn't let the Host header be changed: this protects against DNS rebinding
			final URI address = URI.create(server.address());
			try (Socket socket = new Socket(address.getHost(), address.getPort())) {
				socket.getOutputStream().write("GET / HTTP/1.1\r\nHost: evil.example\r\nConnection: close\r\n\r\n"
						.getBytes(StandardCharsets.US_ASCII));
				final String answer = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
				assertTrue(answer.startsWith("HTTP/1.1 403"), answer);
			}
			assertEquals(405, send(server, "api/configs", "secret", "PUT", "").statusCode());
			assertEquals(403, send(server, "api/quit", null, "POST", "").statusCode());
			assertEquals(404, get(server, "api/unknown", "secret").statusCode());
			assertEquals(404, send(server, "api/unknown", "secret", "POST", "").statusCode());
		} finally {
			server.stop();
		}
	}

	@Test
	void configurationsAreManaged() throws IOException, InterruptedException {
		final ConfigStore store = new ConfigStore(dir.resolve("store"));
		final WebServer server = new WebServer(store, new Publisher(dir), "secret");
		server.start(0);
		try {
			assertEquals(200, post(server, "api/config/save", "name=a&title=First&mvn.args=-X").statusCode());
			// Renaming keeps the values that are not sent
			assertEquals(200, post(server, "api/config/save", "previousName=a&name=b&title=Second").statusCode());
			assertEquals("[\"b\"]", get(server, "api/configs", "secret").body());
			assertEquals("-X", store.load("b").get("mvn.args"));
			assertTrue(get(server, "api/config?name=b", "secret").body().contains("\"title\":\"Second\""));
			assertEquals("[]", get(server, "api/projects?config=b", "secret").body());
			assertEquals(409, get(server, "api/config?name=a", "secret").statusCode());
			assertEquals(200, post(server, "api/config/delete", "name=b").statusCode());
			assertEquals("[]", get(server, "api/configs", "secret").body());
		} finally {
			server.stop();
		}
	}

	@Test
	void serversProjectsAndErrors() throws IOException, InterruptedException {
		final Path settings = Files.writeString(dir.resolve("settings.xml"),
				"<settings><servers><server><id>central</id></server></servers></settings>");
		Files.writeString(Files.createDirectory(dir.resolve("lib")).resolve("pom.xml"),
				"<project><groupId>g</groupId><artifactId>lib</artifactId><version>1</version></project>");
		final WebServer server = new WebServer(new ConfigStore(dir.resolve("store")), new Publisher(dir), "secret");
		server.start(0);
		try {
			assertEquals("[\"central\"]", get(server, "api/servers?settings=" + encode(settings), "secret").body());
			assertTrue(post(server, "api/detect", "base.dir=" + encode(dir)).body().contains("\"added\":[\"lib\"]"));
			post(server, "api/config/save", "name=a");
			assertEquals(409, post(server, "api/build", "config=a&projects=").statusCode());
			assertEquals(409, post(server, "api/publish", "automatic=false").statusCode());
			assertEquals(200, post(server, "api/config/save", "previousName=a&name=a&base.dir=" + encode(dir) + "&projects=lib").statusCode());
			final String id = "config=a&id=" + encode(dir.resolve("lib"));
			// Not under git: nothing to validate, but a validation can always be removed
			assertEquals(409, post(server, "api/validate", id + "&validated=true").statusCode());
			assertEquals(200, post(server, "api/validate", id + "&validated=false").statusCode());
			assertEquals(409, post(server, "api/validate", "config=a&id=elsewhere&validated=false").statusCode());
			assertEquals(409, post(server, "api/status", "").statusCode());
		} finally {
			server.stop();
		}
	}

	@Test
	void failuresAreReported() throws IOException, InterruptedException {
		final WebServer server = new WebServer(new ConfigStore(dir), new Publisher(dir), "secret");
		server.start(0);
		try {
			// An argument that can't be decoded
			assertEquals(409, post(server, "api/config/save", "name=%zz").statusCode());
			// A settings file that can't be read: it is a directory
			assertEquals(500, get(server, "api/servers?settings=" + encode(dir), "secret").statusCode());
		} finally {
			server.stop();
		}
	}

	@Test
	void tokenIsKeptUntilRenewed() throws IOException {
		final String token = AccessToken.get(dir, false);
		assertEquals(token, AccessToken.get(dir, false));
		final String renewed = AccessToken.get(dir, true);
		assertNotEquals(token, renewed);
		assertEquals(renewed, AccessToken.get(dir, false));
	}

	@Test
	@DisabledOnOs(OS.WINDOWS)
	void tokenFileIsPrivate() throws IOException {
		AccessToken.get(dir, false);
		assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve("token"))));
	}

	private static String encode(Path path) {
		return URLEncoder.encode(path.toString(), StandardCharsets.UTF_8);
	}

	private static HttpResponse<String> get(WebServer server, String path, String token) throws IOException, InterruptedException {
		return send(server, path, token, "GET", "");
	}

	private static HttpResponse<String> post(WebServer server, String path, String form) throws IOException, InterruptedException {
		return send(server, path, "secret", "POST", form);
	}

	private static HttpResponse<String> send(WebServer server, String path, String token, String method, String body)
			throws IOException, InterruptedException {
		final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(server.address() + path))
				.method(method, HttpRequest.BodyPublishers.ofString(body));
		if (token != null) {
			request.header("X-Token", token);
		}
		return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
	}
}
