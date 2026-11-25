package com.fathzer.centralbundle;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

/** Minimal XML reading, based on the JDK. */
final class Xml {
	private Xml() {}

	static Element parse(Path file) throws IOException {
		try (InputStream in = Files.newInputStream(file)) {
			return parse(in);
		}
	}

	static Element parse(InputStream in) throws IOException {
		try {
			final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			return factory.newDocumentBuilder().parse(in).getDocumentElement();
		} catch (ParserConfigurationException | SAXException e) {
			throw new IOException("XML invalide : " + e.getMessage(), e);
		}
	}

	static List<Element> children(Element element, String name) {
		final List<Element> result = new ArrayList<>();
		if (element != null) {
			for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
				if (node instanceof Element e && e.getTagName().equals(name)) {
					result.add(e);
				}
			}
		}
		return result;
	}

	/** @return the first child with that name, or null */
	static Element child(Element element, String name) {
		final List<Element> result = children(element, name);
		return result.isEmpty() ? null : result.get(0);
	}

	/** @return the trimmed text of the first child with that name, or null */
	static String text(Element element, String name) {
		final Element result = child(element, name);
		return result == null ? null : result.getTextContent().trim();
	}
}
