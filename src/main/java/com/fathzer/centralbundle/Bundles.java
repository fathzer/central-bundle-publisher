package com.fathzer.centralbundle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Creation of Central Portal bundles. */
final class Bundles {
	private Bundles() {}

	/** Zips the artifacts of several projects, after checking that each directory only contains the signed component of its project.
	 * @param projects The projects
	 * @param directories The directory, with the layout of a Maven repository, of each project, in the same order
	 * @param target The bundle
	 */
	static void create(List<Project> projects, List<Path> directories, Path target) throws IOException {
		Files.createDirectories(target.getParent());
		final Path temp = target.resolveSibling(target.getFileName() + ".tmp");
		try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(temp))) {
			for (int i = 0; i < projects.size(); i++) {
				append(projects.get(i), directories.get(i), out);
			}
		}
		Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
	}

	private static void append(Project p, Path directory, ZipOutputStream out) throws IOException {
		final Map<String, Path> files = new TreeMap<>();
		if (Files.isDirectory(directory)) {
			try (Stream<Path> stream = Files.walk(directory)) {
				stream.filter(Files::isRegularFile)
						// The repository metadata are not part of a component
						.filter(f -> !f.getFileName().toString().startsWith("maven-metadata"))
						.forEach(f -> files.put(directory.relativize(f).toString().replace('\\', '/'), f));
			}
		}
		final String pom = p.repositoryPath() + p.artifactId() + "-" + p.version() + ".pom";
		if (!files.containsKey(pom)) {
			throw new IOException(p.id() + " : " + pom + " n'a pas été produit");
		}
		for (String name : files.keySet()) {
			if (!name.startsWith(p.repositoryPath())) {
				throw new IOException(p.id() + " : fichier inattendu : " + name);
			}
			if (name.matches(".*\\.(pom|jar)") && !files.containsKey(name + ".asc")) {
				throw new IOException(p.id() + " : signature GPG absente pour " + name);
			}
		}
		for (Map.Entry<String, Path> file : files.entrySet()) {
			out.putNextEntry(new ZipEntry(file.getKey()));
			Files.copy(file.getValue(), out);
			out.closeEntry();
		}
	}
}
