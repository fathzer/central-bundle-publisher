package com.fathzer.centralbundle;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;

/** Files that contain secrets. */
final class PrivateFiles {
	private PrivateFiles() {}

	/** Atomically writes a file that only the user can read. On Windows, this relies on the permissions of the directory. */
	static void write(Path file, String content) throws IOException {
		Files.createDirectories(file.toAbsolutePath().getParent());
		final boolean posix = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
		final FileAttribute<?>[] attributes = posix
				? new FileAttribute<?>[] {PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))}
				: new FileAttribute<?>[0];
		final Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.deleteIfExists(temp);
		Files.createFile(temp, attributes);
		Files.writeString(temp, content);
		Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
	}
}
