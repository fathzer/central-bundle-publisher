package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpServer;

/** Builds and publishes with a fake Maven, which only creates files, and a fake Central. */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "The fake Maven is a shell script")
class PublisherTest {
	@TempDir
	Path dir;

	private HttpServer central;
	private final List<String> requests = new CopyOnWriteArrayList<>();
	private final Messages messages = Messages.english();

	@BeforeEach
	void startCentral() throws IOException {
		central = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		central.createContext("/", exchange -> {
			try (exchange) {
				final String path = exchange.getRequestURI().getPath();
				requests.add(exchange.getRequestMethod() + " " + path);
				exchange.getRequestBody().readAllBytes();
				final boolean upload = path.endsWith("/upload");
				final byte[] body = (upload ? "deployment-1" : "").getBytes(StandardCharsets.UTF_8);
				final int code = upload ? 201 : 404;
				exchange.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
				exchange.getResponseBody().write(body);
			}
		});
		central.start();
		Files.writeString(Files.createDirectory(dir.resolve("lib")).resolve("pom.xml"),
				"<project><groupId>g</groupId><artifactId>lib</artifactId><version>1</version></project>");
		Files.writeString(dir.resolve("settings.xml"),
				"<settings><servers><server><id>s</id><username>u</username><password>p</password></server></servers></settings>");
	}

	@AfterEach
	void stopCentral() {
		central.stop(0);
	}

	@Test
	void buildThenPublish() throws IOException, InterruptedException {
		final Publisher publisher = new Publisher(dir.resolve("cache"));
		publisher.startBuild(config(maven("""
				for arg in "$@"; do
					case "$arg" in -DaltDeploymentRepository=*) target="${arg#*bundle::file:}/g/lib/1";; esac
				done
				mkdir -p "$target"
				touch "$target/lib-1.pom" "$target/lib-1.pom.asc"
				""")), projects(), messages);
		final Map<String, Object> built = await(publisher);
		assertEquals(List.of("lib 1"), built.get("ready"), built.get("log").toString());
		try (ZipFile bundle = new ZipFile(built.get("bundle").toString())) {
			assertEquals(2, bundle.size());
		}

		publisher.startPublish(false, messages);
		final Map<String, Object> published = await(publisher);
		assertEquals("deployment-1", published.get("deploymentId"), published.get("log").toString());
		assertTrue(requests.contains("POST /api/v1/publisher/upload"), requests.toString());
	}

	@Test
	void failedBuildIsReported() throws IOException, InterruptedException {
		final Publisher publisher = new Publisher(dir.resolve("cache"));
		publisher.startBuild(config(maven("exit 3\n")), projects(), messages);
		final Map<String, Object> state = await(publisher);
		assertEquals(List.of(), state.get("ready"));
		assertTrue(state.get("log").toString().contains(messages.get("error.build", "lib", 3)), state.get("log").toString());
	}

	@Test
	void missingMavenIsReported() throws IOException, InterruptedException {
		final Publisher publisher = new Publisher(dir.resolve("cache"));
		publisher.startBuild(config(dir.resolve("missing").toString()), projects(), messages);
		final Map<String, Object> state = await(publisher);
		assertEquals(List.of(), state.get("ready"));
		assertTrue(state.get("log").toString().contains("ERROR: "), state.get("log").toString());
	}

	private String maven(String script) throws IOException {
		final Path result = Files.writeString(dir.resolve("mvn"), "#!/bin/sh\n" + script);
		Files.setPosixFilePermissions(result, PosixFilePermissions.fromString("rwx------"));
		return result.toString();
	}

	private Config config(String mvn) {
		final String url = "http://127.0.0.1:" + central.getAddress().getPort();
		return new Config("test", Map.of("base.dir", dir.toString(), "projects", "lib", "mvn", mvn, "central.url", url,
				"repository.url", url + "/maven2/", "settings", dir.resolve("settings.xml").toString(), "server.id", "s"));
	}

	private List<String> projects() {
		return new ArrayList<>(List.of(dir.resolve("lib").toString()));
	}

	private static Map<String, Object> await(Publisher publisher) throws InterruptedException {
		final long end = System.nanoTime() + 30_000_000_000L;
		while (publisher.isBusy() && System.nanoTime() < end) {
			Thread.sleep(20);
		}
		return publisher.state();
	}
}
