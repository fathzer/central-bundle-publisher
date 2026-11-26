package com.fathzer.centralbundle;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;

import org.junit.jupiter.api.Test;

class WebServerTest {
	@Test
	void pageEmbedsTheIcon() throws IOException {
		assertTrue(WebServer.page().contains("href=\"data:image/svg+xml;base64,PHN2Zy"));
	}
}
