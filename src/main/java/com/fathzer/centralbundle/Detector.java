package com.fathzer.centralbundle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Finds, in the direct subdirectories of the base directory, the projects that could be added to a configuration.
 * <br>Only the poms are read: nothing tells whether a project is actually ready to be published.
 */
final class Detector {
	static final String GROUPS = "detect.groups";
	static final String INCLUDE = "detect.include";
	static final String EXCLUDE = "detect.exclude";

	/**
	 * The result of a detection.
	 * @param added The names of the directories to add to the projects
	 * @param duplicates The artifacts found in several directories, none of them being added, with these directories
	 * @param unsupported The directories that contain a pom the application can't publish
	 */
	record Result(List<String> added, Map<String, List<String>> duplicates, List<String> unsupported) {}

	private Detector() {}

	static Result detect(Config config) throws IOException {
		final Path base = config.baseDirectory();
		if (!Files.isDirectory(base)) {
			throw new UserException("error.detect.noDirectory", base);
		}
		final List<String> groups = split(config.get(GROUPS, ""));
		final List<Pattern> include = patterns(config.get(INCLUDE, ""));
		final List<Pattern> exclude = patterns(config.get(EXCLUDE, ""));
		final Filters filters = new Filters(groups, include, exclude);
		// The directories and artifacts already listed
		final Set<Path> listed = new HashSet<>(config.projects());
		final Map<String, List<String>> found = readListed(listed);
		final Set<String> listedKeys = new HashSet<>(found.keySet());
		final List<String> unsupported = new ArrayList<>();
		for (Path dir : projectDirectories(base)) {
			final String name = dir.getFileName().toString();
			if (!listed.contains(dir.normalize()) && !filters.excludes(name)) {
				examine(dir, name, filters, found, unsupported);
			}
		}
		return toResult(found, listedKeys, unsupported);
	}

	private record Filters(List<String> groups, List<Pattern> include, List<Pattern> exclude) {
		boolean excludes(String name) {
			// Commas separate the projects in the configuration
			return name.startsWith(".") || name.contains(",") || matches(exclude, name);
		}

		boolean includes(String name) {
			return include.isEmpty() || matches(include, name);
		}

		boolean accepts(Project p, String name) {
			return inGroups(p, groups) && !matches(exclude, p.artifactId()) && (includes(name) || matches(include, p.artifactId()));
		}
	}

	/** @return the directories of the listed projects, by artifact */
	private static Map<String, List<String>> readListed(Set<Path> listed) {
		final Map<String, List<String>> result = new LinkedHashMap<>();
		for (Path dir : listed) {
			final Project p = read(dir);
			if (p != null) {
				result.computeIfAbsent(p.key(), k -> new ArrayList<>()).add(dir.toString());
			}
		}
		return result;
	}

	private static List<Path> projectDirectories(Path base) throws IOException {
		try (Stream<Path> stream = Files.list(base)) {
			return stream.filter(dir -> Files.isRegularFile(dir.resolve("pom.xml"))).sorted().toList();
		}
	}

	private static void examine(Path dir, String name, Filters filters, Map<String, List<String>> found, List<String> unsupported) {
		final Project p = read(dir);
		if (p == null) {
			if (filters.includes(name)) {
				unsupported.add(name);
			}
		} else if (filters.accepts(p, name)) {
			found.computeIfAbsent(p.key(), k -> new ArrayList<>()).add(name);
		}
	}

	private static Result toResult(Map<String, List<String>> found, Set<String> listedKeys, List<String> unsupported) {
		final List<String> added = new ArrayList<>();
		final Map<String, List<String>> duplicates = new LinkedHashMap<>();
		found.forEach((key, dirs) -> {
			if (dirs.size() > 1) {
				duplicates.put(key, dirs);
			} else if (!listedKeys.contains(key)) {
				added.add(dirs.get(0));
			}
		});
		added.sort(String.CASE_INSENSITIVE_ORDER);
		return new Result(added, duplicates, unsupported);
	}

	/** @return the project, or null if it can't be published: unreadable, several modules or deployment skipped */
	private static Project read(Path dir) {
		try {
			final var root = Xml.parse(dir.resolve("pom.xml"));
			final boolean skipped = "true".equals(Xml.text(Xml.child(root, "properties"), "maven.deploy.skip"));
			return skipped || Xml.child(root, "modules") != null ? null : Project.read(dir);
		} catch (IOException | UserException e) {
			return null;
		}
	}

	private static boolean inGroups(Project p, List<String> groups) {
		return groups.isEmpty() || groups.stream().anyMatch(g -> p.groupId().equals(g) || p.groupId().startsWith(g + "."));
	}

	private static List<String> split(String list) {
		return Arrays.stream(list.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
	}

	/** Converts patterns where * stands for any characters and ? for one. The case is ignored. */
	private static List<Pattern> patterns(String list) {
		return split(list).stream().map(glob -> Pattern.compile(glob.chars().mapToObj(c -> {
			if (c == '*') {
				return ".*";
			}
			return c == '?' ? "." : Pattern.quote(Character.toString(c));
		}).collect(Collectors.joining()), Pattern.CASE_INSENSITIVE)).toList();
	}

	private static boolean matches(List<Pattern> patterns, String value) {
		return patterns.stream().anyMatch(p -> p.matcher(value).matches());
	}
}
