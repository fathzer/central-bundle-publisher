package com.fathzer.centralbundle;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * The git state of a directory.
 * @param branch The current branch, null if it is unknown
 * @param committed true if there's no uncommitted change
 * @param pushed true if the upstream branch contains all the commits, as far as the last exchange with the remote tells
 * @param upstream true if the branch has an upstream branch
 * @param error The key of the message that explains why the state is unknown, null if it is known
 */
record GitState(String branch, boolean committed, boolean pushed, boolean upstream, String error) {

	static GitState read(Path dir) {
		try {
			final Optional<List<String>> lines = git(dir, "status", "--porcelain", "--branch");
			return lines.isEmpty() || lines.get().isEmpty() ? unknown("git.none") : parse(lines.get());
		} catch (IOException e) {
			return unknown("git.unavailable");
		}
	}

	/** Runs git in a directory.
	 * @return the lines of its output, or empty if it failed
	 * @throws IOException if git can't be run
	 */
	static Optional<List<String>> git(Path dir, String... arguments) throws IOException {
		final List<String> command = new ArrayList<>();
		command.add("git");
		Collections.addAll(command, arguments);
		// Choix délibéré : on utilise le git du PATH de l'utilisateur, un chemin absolu ne serait pas portable.
		@SuppressWarnings("java:S4036")
		final ProcessBuilder builder = new ProcessBuilder(command).directory(dir.toFile());
		builder.environment().put("LC_ALL", "C");
		final Process process = builder.redirectError(ProcessBuilder.Redirect.DISCARD).start();
		final List<String> lines = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		try {
			return process.waitFor() == 0 ? Optional.of(lines) : Optional.empty();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new InterruptedIOException();
		}
	}

	private static GitState unknown(String error) {
		return new GitState(null, false, false, false, error);
	}

	/** Parses the output of "git status --porcelain --branch". */
	static GitState parse(List<String> lines) {
		// Examples: "## main", "## main...origin/main [ahead 1, behind 2]", "## main...origin/main [gone]"
		final String header = lines.get(0).substring(3).replaceFirst("^No commits yet on ", "");
		final int separator = header.indexOf("...");
		final String branch = separator < 0 ? header : header.substring(0, separator);
		final String tracking = separator < 0 ? "" : header.substring(separator + 3);
		final boolean upstream = separator >= 0 && !tracking.endsWith("[gone]");
		final boolean pushed = upstream && !tracking.contains("[ahead ");
		return new GitState(branch, lines.size() == 1, pushed, upstream, null);
	}

	String describe(Messages messages) {
		if (error != null) {
			return messages.get(error);
		}
		final List<String> remarks = new ArrayList<>();
		if (!committed) {
			remarks.add(messages.get("git.uncommitted"));
		}
		if (!upstream) {
			remarks.add(messages.get("git.noUpstream"));
		} else if (!pushed) {
			remarks.add(messages.get("git.unpushed"));
		}
		return remarks.isEmpty() ? branch : branch + " (" + String.join(", ", remarks) + ")";
	}
}
