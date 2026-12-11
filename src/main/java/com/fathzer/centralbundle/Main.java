package com.fathzer.centralbundle;

import java.io.IOException;
import java.net.BindException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

/** Starts the local web server, or finds the running one, and shows it in the browser. */
public final class Main {
	private static final int DEFAULT_PORT = 8642;
	private static final String USAGE = """
			Usage: java -jar central-bundle-publisher.jar [options]
			  --port <port>      port of the local server (default: 8642, or a free one if it is busy),
			                     ignored if the application is already running
			  --no-browser       don't open the browser
			  --new-token        replace the access token, ignored if the application is already running
			  --import <file>    add a properties file to the configurations, under its file name""";

	private Main() {}

	/** The command line options. The port and the imported file are null when they are not set. */
	record Options(Integer port, boolean browser, boolean newToken, Path imported) {
		/** @return the options, empty if an argument is unknown or lacks its value */
		static Optional<Options> parse(String... args) {
			Integer port = null;
			boolean browser = true;
			boolean newToken = false;
			Path imported = null;
			final Iterator<String> remaining = List.of(args).iterator();
			while (remaining.hasNext()) {
				final String arg = remaining.next();
				if ("--no-browser".equals(arg)) {
					browser = false;
				} else if ("--new-token".equals(arg)) {
					newToken = true;
				} else if ("--port".equals(arg) && remaining.hasNext()) {
					port = Integer.valueOf(remaining.next());
				} else if ("--import".equals(arg) && remaining.hasNext()) {
					imported = Path.of(remaining.next());
				} else {
					return Optional.empty();
				}
			}
			return Optional.of(new Options(port, browser, newToken, imported));
		}
	}

	public static void main(String[] args) throws IOException, InterruptedException {
		final Optional<Options> parsed = Options.parse(args);
		if (parsed.isEmpty()) {
			System.err.println(USAGE);
			System.exit(2);
		}
		final Options options = parsed.get();
		final Integer port = options.port();
		final boolean browser = options.browser();
		final boolean newToken = options.newToken();
		final Path imported = options.imported();
		final UserDirectories directories = UserDirectories.ofCurrentUser();
		final ConfigStore store = new ConfigStore(directories.config());
		if (imported != null) {
			try {
				System.out.println("Imported configuration: " + store.importFile(imported));
			} catch (UserException e) {
				System.out.println(e.getMessage());
			}
		}
		final SingleInstance instance = new SingleInstance(directories.cache());
		if (!instance.isFirst()) {
			if (newToken) {
				System.out.println("--new-token is ignored: quit the running application first.");
			}
			reopen(instance, browser);
			instance.close();
			return;
		}
		// Runs when the application is quit from the page or interrupted
		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			try {
				instance.close();
			} catch (IOException e) {
				e.printStackTrace();
			}
		}));
		final String token = AccessToken.get(directories.config(), newToken);
		final WebServer server = new WebServer(store, new Publisher(directories.cache()), token);
		try {
			server.start(port == null ? DEFAULT_PORT : port);
		} catch (BindException e) {
			if (port != null) {
				throw e;
			}
			server.start(0);
			System.out.println("The port " + DEFAULT_PORT + " is busy: your bookmarks won't work this time.");
		}
		instance.publish(server.url());
		System.out.println("Open " + server.url());
		System.out.println("Once opened in a browser, " + server.address() + " is enough.");
		System.out.println("Press Ctrl+C or use the Quit button to stop.");
		if (browser) {
			openUnlessAlreadyOpen(server.url(), () -> waitForPage(server));
		}
	}

	private static void reopen(SingleInstance instance, boolean browser) throws IOException, InterruptedException {
		final Optional<String> url = instance.runningUrl(Duration.ofSeconds(5));
		if (url.isEmpty()) {
			System.err.println("The application is already running, but its URL is not available.");
			System.exit(1);
		}
		System.out.println("The application is already running: " + url.get());
		if (browser) {
			openUnlessAlreadyOpen(url.get(), () -> hasActivePage(URI.create(url.get())));
		}
	}

	private interface PageDetector {
		boolean isPageOpen() throws IOException, InterruptedException;
	}

	private static void openUnlessAlreadyOpen(String url, PageDetector detector) throws InterruptedException {
		boolean open;
		try {
			open = detector.isPageOpen();
		} catch (IOException e) {
			open = false;
		}
		if (open) {
			System.out.println("A page is already open in a browser.");
		} else {
			open(url);
		}
	}

	/** Gives an already open page the time to reconnect. */
	private static boolean waitForPage(WebServer server) throws InterruptedException {
		final long end = System.nanoTime() + WebServer.PAGE_TIMEOUT.toNanos();
		while (System.nanoTime() < end) {
			if (server.hasActivePage(WebServer.PAGE_TIMEOUT)) {
				return true;
			}
			Thread.sleep(100);
		}
		return false;
	}

	/** Asks a running instance whether a page is open. */
	private static boolean hasActivePage(URI url) throws IOException, InterruptedException {
		final HttpRequest request = HttpRequest.newBuilder(url.resolve("/api/pages")).timeout(Duration.ofSeconds(5))
				.header("X-Token", url.getQuery().substring("token=".length())).build();
		final HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
		return response.statusCode() == 200 && response.body().contains("true");
	}

	// Choix délibéré : l'ouvreur de navigateur est cherché dans le PATH, un chemin absolu ne serait pas portable.
	@SuppressWarnings("java:S4036")
	private static void open(String url) {
		final String os = System.getProperty("os.name").toLowerCase();
		final ProcessBuilder command;
		if (os.startsWith("windows")) {
			command = new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url);
		} else {
			command = new ProcessBuilder(os.startsWith("mac") ? "open" : "xdg-open", url);
		}
		try {
			command.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		} catch (IOException e) {
			System.out.println("Can't open the browser, please open the URL yourself.");
		}
	}
}
