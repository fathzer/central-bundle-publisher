package com.fathzer.centralbundle;

import java.util.Arrays;
import java.util.List;

/**
 * What an unpublished project must satisfy to be checked by the "ready to publish" button.
 * <br>A criterion that can't be verified, because the project is not under git, is not satisfied.
 * @param branches The accepted branches, any one if empty
 * @param committed true if everything must be committed
 * @param pushed true if everything must be pushed
 * @param validated true if the user must have validated the project. Unlike the others, this criterion is not part of
 * {@link #accepts(GitState)}: it is applied by the page, which knows the validations made since it was loaded.
 */
record SelectionCriteria(List<String> branches, boolean committed, boolean pushed, boolean validated) {
	static final String BRANCHES_KEY = "select.branches";
	static final String COMMITTED_KEY = "select.committed";
	static final String PUSHED_KEY = "select.pushed";
	static final String VALIDATED_KEY = "select.validated";
	static final String DEFAULT_BRANCHES = "main,master";

	/** The criteria of a configuration. They are all enabled by default, except the validation. */
	static SelectionCriteria of(Config config) {
		final List<String> branches = Arrays.stream(config.get(BRANCHES_KEY, DEFAULT_BRANCHES).split(","))
				.map(String::trim).filter(b -> !b.isEmpty()).toList();
		return new SelectionCriteria(branches, !"false".equals(config.get(COMMITTED_KEY)), !"false".equals(config.get(PUSHED_KEY)),
				"true".equals(config.get(VALIDATED_KEY)));
	}

	/** @return true if the project is known to be on a branch that is not accepted */
	boolean isOtherBranch(GitState git) {
		return !branches.isEmpty() && git.branch() != null && !branches.contains(git.branch());
	}

	boolean accepts(GitState git) {
		return (branches.isEmpty() || git.branch() != null && branches.contains(git.branch()))
				&& (!committed || git.committed())
				&& (!pushed || git.pushed());
	}
}
