package com.fathzer.centralbundle;

import java.nio.file.Path;
import java.util.Map;

/** Where the application stores its files, following the conventions of the operating system. */
record UserDirectories(Path config, Path cache) {
	private static final String NAME = "central-bundle-publisher";

	static UserDirectories ofCurrentUser() {
		return of(System.getProperty("os.name"), System.getenv(), Path.of(System.getProperty("user.home")));
	}

	static UserDirectories of(String os, Map<String, String> env, Path home) {
		if (os.startsWith("Windows")) {
			return new UserDirectories(base(env, "APPDATA", home.resolve("AppData/Roaming")).resolve(NAME),
					base(env, "LOCALAPPDATA", home.resolve("AppData/Local")).resolve(NAME).resolve("cache"));
		}
		return new UserDirectories(base(env, "XDG_CONFIG_HOME", home.resolve(".config")).resolve(NAME),
				base(env, "XDG_CACHE_HOME", home.resolve(".cache")).resolve(NAME));
	}

	private static Path base(Map<String, String> env, String variable, Path defaultValue) {
		final String value = env.get(variable);
		return value == null || value.isBlank() ? defaultValue : Path.of(value);
	}
}
