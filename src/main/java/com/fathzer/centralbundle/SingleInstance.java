package com.fathzer.centralbundle;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Optional;

/**
 * Ensures that only one instance of the application runs for a user, and lets the others know its URL.
 * <br>The first instance holds a lock until it stops. The operating system releases it even if the process is killed,
 * so a remaining URL file is never mistaken for a running instance.
 */
class SingleInstance implements AutoCloseable {
	private final Path urlFile;
	private final FileChannel channel;
	private final boolean first;

	SingleInstance(Path directory) throws IOException {
		Files.createDirectories(directory);
		this.urlFile = directory.resolve("instance.url");
		this.channel = FileChannel.open(directory.resolve("instance.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
		this.first = tryLock(channel);
		if (first) {
			// Forget the URL of a previous instance
			Files.deleteIfExists(urlFile);
		}
	}

	private static boolean tryLock(FileChannel channel) throws IOException {
		try {
			final FileLock lock = channel.tryLock();
			return lock != null;
		} catch (java.nio.channels.OverlappingFileLockException e) {
			// Already locked by this virtual machine
			return false;
		}
	}

	/** @return true if no other instance is running */
	boolean isFirst() {
		return first;
	}

	/** Makes the URL of this instance available to the next ones. It contains the access token: only the user can read it. */
	void publish(String url) throws IOException {
		if (!first) {
			throw new IllegalStateException("Another instance is running");
		}
		final boolean posix = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
		final FileAttribute<?>[] attributes = posix
				? new FileAttribute<?>[] {PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))}
				: new FileAttribute<?>[0];
		final Path temp = urlFile.resolveSibling("instance.url.tmp");
		Files.deleteIfExists(temp);
		Files.createFile(temp, attributes);
		Files.writeString(temp, url);
		Files.move(temp, urlFile, StandardCopyOption.ATOMIC_MOVE);
	}

	/** @return the URL of the running instance, empty if it didn't publish it before the timeout */
	Optional<String> runningUrl(Duration timeout) throws IOException, InterruptedException {
		final long end = System.nanoTime() + timeout.toNanos();
		do {
			try {
				return Optional.of(Files.readString(urlFile));
			} catch (NoSuchFileException e) {
				// The other instance is probably starting
				Thread.sleep(100);
			}
		} while (System.nanoTime() < end);
		return Optional.empty();
	}

	@Override
	public void close() throws IOException {
		try (channel) {
			if (first) {
				Files.deleteIfExists(urlFile);
			}
		}
	}
}
