package com.fathzer.centralbundle;

import java.io.IOException;
import java.net.BindException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

/** Starts the local web server, or finds the running one, and opens it in the browser. */
public final class Main {
	private static final int DEFAULT_PORT = 8642;
	private static final String USAGE = """
			Usage: java -jar central-bundle-publisher.jar [options]
			  --port <port>      port of the local server (default: 8642, or a free one if it is busy),
			                     ignored if the application is already running
			  --no-browser       don't open the browser
			  --import <file>    add a properties file to the configurations, under its file name""";

	private Main() {}

	public static void main(String[] args) throws IOException, InterruptedException {
		Integer port = null;
		boolean browser = true;
		Path imported = null;
		for (int i = 0; i < args.length; i++) {
			if ("--no-browser".equals(args[i])) {
				browser = false;
			} else if ("--port".equals(args[i]) && i + 1 < args.length) {
				port = Integer.valueOf(args[++i]);
			} else if ("--import".equals(args[i]) && i + 1 < args.length) {
				imported = Path.of(args[++i]);
			} else {
				System.err.println(USAGE);
				System.exit(2);
			}
		}
		final UserDirectories directories = UserDirectories.ofCurrentUser();
		final ConfigStore store = new ConfigStore(directories.config());
		if (imported != null) {
			try {
				System.out.println("Imported configuration: " + store.importFile(imported));
			} catch (IllegalArgumentException e) {
				System.out.println(e.getMessage());
			}
		}
		final SingleInstance instance = new SingleInstance(directories.cache());
		if (!instance.isFirst()) {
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
		final WebServer server = new WebServer(store, new Publisher(directories.cache()));
		try {
			server.start(port == null ? DEFAULT_PORT : port);
		} catch (BindException e) {
			if (port != null) {
				throw e;
			}
			server.start(0);
		}
		instance.publish(server.url());
		System.out.println("Open " + server.url());
		System.out.println("Press Ctrl+C or use the Quit button to stop.");
		if (browser) {
			open(server.url());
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
			open(url.get());
		}
	}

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
