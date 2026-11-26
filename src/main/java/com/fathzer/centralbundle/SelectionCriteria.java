package com.fathzer.centralbundle;

import java.util.Arrays;
import java.util.List;

/**
 * What an unpublished project must satisfy to be checked by the "ready to publish" button.
 * <br>A criterion that can't be verified, because the project is not under git, is not satisfied.
 * @param branches The accepted branches, any one if empty
 * @param committed true if everything must be committed
 * @param pushed true if everything must be pushed
 */
record SelectionCriteria(List<String> branches, boolean committed, boolean pushed) {
	static final String BRANCHES = "select.branches";
	static final String COMMITTED = "select.committed";
	static final String PUSHED = "select.pushed";
	static final String DEFAULT_BRANCHES = "main,master";

	/** The criteria of a configuration. They are all enabled by default. */
	static SelectionCriteria of(Config config) {
		final List<String> branches = Arrays.stream(config.get(BRANCHES, DEFAULT_BRANCHES).split(","))
				.map(String::trim).filter(b -> !b.isEmpty()).toList();
		return new SelectionCriteria(branches, !"false".equals(config.get(COMMITTED)), !"false".equals(config.get(PUSHED)));
	}

	boolean accepts(GitState git) {
		return (branches.isEmpty() || git.branch() != null && branches.contains(git.branch()))
				&& (!committed || git.committed())
				&& (!pushed || git.pushed());
	}
}
