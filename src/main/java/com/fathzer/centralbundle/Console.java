package com.fathzer.centralbundle;

/** What the application writes in the console that launched it. */
final class Console {
	private static final System.Logger LOGGER = System.getLogger(Console.class.getName());

	private Console() {}

	/** Writes a message intended to the user. */
	// Choix délibéré : la console est l'interface de lancement de l'application.
	@SuppressWarnings("java:S106")
	static void out(String message) {
		System.out.println(message);
	}

	/** Logs an error. */
	static void err(String message) {
		LOGGER.log(System.Logger.Level.ERROR, message);
	}

	/** Reports an error that occurs while the application stops. */
	// Choix délibéré : les journaux Java peuvent déjà être fermés pendant l'arrêt, un logger perdrait le message.
	@SuppressWarnings("java:S4507")
	static void errOnShutdown(Exception e) {
		e.printStackTrace();
	}
}
