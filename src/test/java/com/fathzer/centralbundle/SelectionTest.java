package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SelectionTest {
	@TempDir
	Path dir;

	@Test
	void parseGitStatus() {
		assertEquals(new GitState("main", true, true, true, null), parse("## main...origin/main"));
		assertEquals(new GitState("main", true, true, true, null), parse("## main...origin/main [behind 2]"));
		assertEquals(new GitState("main", true, false, true, null), parse("## main...origin/main [ahead 1, behind 2]"));
		assertEquals(new GitState("main", true, false, false, null), parse("## main...origin/main [gone]"));
		assertEquals(new GitState("main", false, false, false, null), parse("## No commits yet on main", "?? a"));
	}

	@Test
	void notUnderGit() {
		assertEquals("git.none", GitState.read(dir).error());
	}

	@Test
	void defaultCriteriaAreStrict() {
		final SelectionCriteria criteria = SelectionCriteria.of(new Config("c", Map.of()));
		assertTrue(criteria.accepts(parse("## master...origin/master")));
		assertFalse(criteria.accepts(parse("## dev...origin/dev")));
		assertFalse(criteria.accepts(parse("## main...origin/main", " M a")));
		assertFalse(criteria.accepts(parse("## main...origin/main [ahead 1]")));
		assertFalse(criteria.accepts(new GitState(null, false, false, false, "git.none")));
	}

	@Test
	void otherBranches() {
		final SelectionCriteria criteria = SelectionCriteria.of(new Config("c", Map.of()));
		assertTrue(criteria.isOtherBranch(parse("## dev")));
		assertFalse(criteria.isOtherBranch(parse("## main", " M a")));
		// Not under git is not the same as being on another branch
		assertFalse(criteria.isOtherBranch(new GitState(null, false, false, false, "git.none")));
		assertFalse(SelectionCriteria.of(new Config("c", Map.of("select.branches", ""))).isOtherBranch(parse("## dev")));
	}

	@Test
	void withoutCriteriaEverythingIsAccepted() {
		final SelectionCriteria criteria = SelectionCriteria.of(new Config("c",
				Map.of("select.branches", "", "select.committed", "false", "select.pushed", "false")));
		assertEquals(List.of(), criteria.branches());
		assertTrue(criteria.accepts(parse("## dev", " M a")));
		assertTrue(criteria.accepts(new GitState(null, false, false, false, "git.none")));
	}

	@Test
	void validationIsOnlyRequiredOnDemand() {
		assertFalse(SelectionCriteria.of(new Config("c", Map.of())).validated());
		assertTrue(SelectionCriteria.of(new Config("c", Map.of("select.validated", "true"))).validated());
	}

	private static GitState parse(String... lines) {
		return GitState.parse(List.of(lines));
	}
}
