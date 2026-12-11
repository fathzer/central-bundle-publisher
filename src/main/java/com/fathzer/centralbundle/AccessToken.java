package com.fathzer.centralbundle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;

/** The token that gives access to the local server. It is kept between launches, so that the pages stay valid. */
final class AccessToken {
	private static final SecureRandom RANDOM = new SecureRandom();

	private AccessToken() {}

	/** Gets the token of the user.
	 * @param directory Where the token is stored
	 * @param renew true to replace the existing token
	 * @return the stored token, a new one if there is none
	 */
	static String get(Path directory, boolean renew) throws IOException {
		final Path file = directory.resolve("token");
		if (!renew && Files.exists(file)) {
			final String result = Files.readString(file).trim();
			if (result.matches("[\\w-]{20,}")) {
				return result;
			}
		}
		final byte[] random = new byte[24];
		RANDOM.nextBytes(random);
		final String result = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
		PrivateFiles.write(file, result);
		return result;
	}
}
