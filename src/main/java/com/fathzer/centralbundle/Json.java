package com.fathzer.centralbundle;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Minimal JSON writer. */
final class Json {
	private Json() {}

	static String write(Object value) {
		if (value == null || value instanceof Boolean || value instanceof Number) {
			return String.valueOf(value);
		}
		if (value instanceof Map<?, ?> map) {
			return map.entrySet().stream().map(e -> write(e.getKey().toString()) + ":" + write(e.getValue()))
					.collect(Collectors.joining(",", "{", "}"));
		}
		if (value instanceof List<?> list) {
			return list.stream().map(Json::write).collect(Collectors.joining(",", "[", "]"));
		}
		final StringBuilder result = new StringBuilder("\"");
		for (char c : value.toString().toCharArray()) {
			if (c == '"' || c == '\\') {
				result.append('\\').append(c);
			} else if (c < 0x20) {
				result.append(String.format("\\u%04x", (int) c));
			} else {
				result.append(c);
			}
		}
		return result.append('"').toString();
	}
}
