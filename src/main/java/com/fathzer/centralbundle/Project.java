package com.fathzer.centralbundle;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.w3c.dom.Element;

/** A single module Maven project. */
record Project(String id, Path dir, String groupId, String artifactId, String version, List<Dependency> dependencies) {
	record Dependency(String key, boolean test) {}

	private static final String GROUP_ID = "groupId";
	private static final String ARTIFACT_ID = "artifactId";

	String key() {
		return groupId + ":" + artifactId;
	}

	/** The directory of this version in a Maven repository. */
	String repositoryPath() {
		return groupId.replace('.', '/') + "/" + artifactId + "/" + version + "/";
	}

	boolean isSnapshot() {
		return version.endsWith("-SNAPSHOT");
	}

	static Project read(Path dir) throws IOException {
		final Element root = Xml.parse(dir.resolve("pom.xml"));
		final Element parent = Xml.child(root, "parent");
		String groupId = Xml.text(root, GROUP_ID);
		if (groupId == null && parent != null) {
			groupId = Xml.text(parent, GROUP_ID);
		}
		final String artifactId = Xml.text(root, ARTIFACT_ID);
		final String version = Xml.text(root, "version");
		if (groupId == null || artifactId == null || version == null || version.contains("$")) {
			throw new UserException("error.pom", dir.resolve("pom.xml"));
		}
		final List<Dependency> dependencies = new ArrayList<>();
		if (parent != null) {
			dependencies.add(new Dependency(Xml.text(parent, GROUP_ID) + ":" + Xml.text(parent, ARTIFACT_ID), false));
		}
		for (Element d : Xml.children(Xml.child(root, "dependencies"), "dependency")) {
			String group = Xml.text(d, GROUP_ID);
			if ("${project.groupId}".equals(group)) {
				group = groupId;
			}
			dependencies.add(new Dependency(group + ":" + Xml.text(d, ARTIFACT_ID), "test".equals(Xml.text(d, "scope"))));
		}
		return new Project(dir.getFileName().toString(), dir, groupId, artifactId, version, dependencies);
	}

	/** Sorts projects so that each one is built after the ones it depends on. */
	static List<Project> sort(List<Project> projects) {
		final Map<String, Project> byKey = new LinkedHashMap<>();
		projects.forEach(p -> byKey.put(p.key(), p));
		final Map<String, Set<String>> before = new HashMap<>();
		byKey.keySet().forEach(k -> before.put(k, new HashSet<>()));
		// Test dependencies are added last, and ignored if they create a cycle
		// (a library whose tests use a test utility library that depends on it)
		for (boolean test : new boolean[] {false, true}) {
			for (Project p : projects) {
				for (Dependency d : p.dependencies()) {
					if (d.test() == test && byKey.containsKey(d.key()) && !dependsOn(before, d.key(), p.key())) {
						before.get(p.key()).add(d.key());
					}
				}
			}
		}
		final Set<String> done = new LinkedHashSet<>();
		byKey.keySet().forEach(k -> visit(before, k, done));
		return done.stream().map(byKey::get).toList();
	}

	private static boolean dependsOn(Map<String, Set<String>> before, String from, String target) {
		return from.equals(target) || before.get(from).stream().anyMatch(k -> dependsOn(before, k, target));
	}

	private static void visit(Map<String, Set<String>> before, String key, Set<String> done) {
		if (!done.contains(key)) {
			before.get(key).forEach(k -> visit(before, k, done));
			done.add(key);
		}
	}
}
