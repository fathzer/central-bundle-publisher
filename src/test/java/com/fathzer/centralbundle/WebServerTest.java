package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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

	private static HttpResponse<String> get(WebServer server, String path, String token) throws IOException, InterruptedException {
		final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(server.address() + path));
		if (token != null) {
			request.header("X-Token", token);
		}
		return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
	}
}
