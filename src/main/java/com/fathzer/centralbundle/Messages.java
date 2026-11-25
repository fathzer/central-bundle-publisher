package com.fathzer.centralbundle;

import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.TreeMap;

/** The translated messages. To support a new language, add a messages_xx.properties resource. */
final class Messages {
	private final ResourceBundle bundle;

	private Messages(ResourceBundle bundle) {
		this.bundle = bundle;
	}

	/** @return the messages of a language, the English ones if it is not supported
	 * @param languageTag A language tag such as fr or fr-FR, possibly null
	 */
	static Messages of(String languageTag) {
		final Locale locale = languageTag == null ? Locale.ROOT : Locale.forLanguageTag(languageTag);
		// No fallback to the default locale of the system: the default messages are the English ones
		return new Messages(ResourceBundle.getBundle(Messages.class.getPackageName() + ".messages", locale,
				ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)));
	}

	static Messages english() {
		return of(null);
	}

	/** Gets a message, with {0}, {1}... replaced by the arguments. */
	String get(String key, Object... args) {
		String result = bundle.getString(key);
		for (int i = 0; i < args.length; i++) {
			result = result.replace("{" + i + "}", String.valueOf(args[i]));
		}
		return result;
	}

	/** @return all the messages */
	Map<String, String> all() {
		final Map<String, String> result = new TreeMap<>();
		bundle.keySet().forEach(k -> result.put(k, bundle.getString(k)));
		return result;
	}
}
