package com.fathzer.centralbundle;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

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
			// Some poms declare a DOCTYPE: it is accepted, but nothing it references is read
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
			factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
			factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
			final DocumentBuilder builder = factory.newDocumentBuilder();
			// Errors are thrown, the default handler also prints them on the console
			builder.setErrorHandler(new DefaultHandler());
			return builder.parse(in).getDocumentElement();
		} catch (ParserConfigurationException | SAXException e) {
			throw new UserException("error.xml", e.getMessage());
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
		final Element result = element == null ? null : child(element, name);
		return result == null ? null : result.getTextContent().trim();
	}
}
