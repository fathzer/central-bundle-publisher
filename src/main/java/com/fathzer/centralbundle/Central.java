package com.fathzer.centralbundle;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;

import org.w3c.dom.Element;

import jakarta.annotation.Nullable;

/** The Maven Central repository and publisher API, for one configuration. */
class Central {
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

	private final Config config;

	Central(Config config) {
		this.config = config;
	}

	String portalUrl() {
		return config.get("central.url", "https://central.sonatype.com");
	}

	private String repositoryUrl() {
		return config.get("repository.url", "https://repo1.maven.org/maven2/");
	}

	/** @return the latest release on the repository, an empty string if there's none, or null if it can't be known */
	String latestPublished(Project p) {
		final URI uri = URI.create(repositoryUrl() + p.groupId().replace('.', '/') + "/" + p.artifactId() + "/maven-metadata.xml");
		try {
			final HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).build();
			final HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream body = response.body()) {
				if (response.statusCode() != 200) {
					return response.statusCode() == 404 ? "" : null;
				}
				final Element versioning = Xml.child(Xml.parse(body), "versioning");
				return versioning == null ? null : Xml.text(versioning, "release");
			}
		} catch (IOException | UserException e) {
			return null;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		}
	}

	/** @return true or false, or null if the repository can't be reached */
	@Nullable
	Boolean isPublished(Project p) {
		final URI uri = URI.create(repositoryUrl() + p.repositoryPath() + p.artifactId() + "-" + p.version() + ".pom");
		try {
			final HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20))
					.method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
			final int code = HTTP.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
			if (code == 200) {
				return Boolean.TRUE;
			}
			return code == 404 ? Boolean.FALSE : null;
		} catch (IOException e) {
			return null;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		}
	}

	/** Uploads a bundle.
	 * @return the deployment id
	 */
	String upload(Path bundle, String name, boolean automatic) throws IOException, InterruptedException {
		final String boundary = "bundle-" + UUID.randomUUID();
		final String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"bundle\"; filename=\"bundle.zip\"\r\n"
				+ "Content-Type: application/octet-stream\r\n\r\n";
		final String tail = "\r\n--" + boundary + "--\r\n";
		final URI uri = URI.create(portalUrl() + "/api/v1/publisher/upload?name=" + encode(name)
				+ "&publishingType=" + (automatic ? "AUTOMATIC" : "USER_MANAGED"));
		final HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(5))
				.header("Authorization", MavenSettings.authorization(config))
				.header("Content-Type", "multipart/form-data; boundary=" + boundary)
				.POST(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(head),
						HttpRequest.BodyPublishers.ofFile(bundle), HttpRequest.BodyPublishers.ofString(tail)))
				.build();
		final HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() != 201) {
			throw new UserException("error.upload", response.statusCode(), response.body());
		}
		return response.body().trim();
	}

	String status(String deploymentId) throws IOException, InterruptedException {
		final URI uri = URI.create(portalUrl() + "/api/v1/publisher/status?id=" + encode(deploymentId));
		final HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
				.header("Authorization", MavenSettings.authorization(config)).POST(HttpRequest.BodyPublishers.noBody()).build();
		final HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() != 200) {
			throw new UserException("error.status", response.statusCode(), response.body());
		}
		return response.body();
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}
}
