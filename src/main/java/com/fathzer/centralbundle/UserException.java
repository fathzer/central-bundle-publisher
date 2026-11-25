package com.fathzer.centralbundle;

/** An error whose message is intended to the user, in their language. */
class UserException extends RuntimeException {
	private static final long serialVersionUID = 1L;

	private final String key;
	private final transient Object[] args;

	UserException(String key, Object... args) {
		super(Messages.english().get(key, args));
		this.key = key;
		this.args = args.clone();
	}

	String getMessage(Messages messages) {
		return messages.get(key, args);
	}
}
