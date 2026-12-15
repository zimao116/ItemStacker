package com.zimao.itemstacker.gametest;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

// A JUnit XML test case represents one named assertion. Fail fast because a
// failed scenario may have left the test level in an inconsistent state.
final class TestReport {
	private final Document xml;
	private final Element root;
	private String suite = "bootstrap";
	private int passed;
	private int beforeSuite;
	private int failures;

	TestReport() {
		try {
			xml = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
		} catch (ParserConfigurationException e) {
			throw new IllegalStateException(e);
		}
		root = xml.createElement("testsuite");
		root.setAttribute("name", "ItemStacker");
		xml.appendChild(root);
	}

	void startSuite(String name) {
		suite = name;
		beforeSuite = passed;
		System.out.println("Running " + name);
	}

	void finishSuite() {
		if (beforeSuite == passed) throw new AssertionError("Empty suite: " + suite);
		System.out.println(suite + ": " + (passed - beforeSuite) + " assertions passed");
	}

	int count() {
		return passed;
	}

	private Element testCase(String label) {
		Element test = xml.createElement("testcase");
		test.setAttribute("classname", "com.zimao.itemstacker.gametest." + suite);
		test.setAttribute("name", label);
		root.appendChild(test);
		return test;
	}

	void pass(String label) {
		testCase(label);
		passed++;
	}

	void failure(Throwable error) {
		failures++;
		var trace = new StringWriter();
		error.printStackTrace(new PrintWriter(trace));
		Element failure = xml.createElement("failure");
		failure.setAttribute("type", error.getClass().getName());
		failure.setAttribute("message", error.toString());
		failure.setTextContent(trace.toString());
		testCase(String.valueOf(error.getMessage())).appendChild(failure);
	}

	void write() throws Exception {
		root.setAttribute("tests", Integer.toString(passed + failures));
		root.setAttribute("failures", Integer.toString(failures));
		root.setAttribute("errors", "0");
		root.setAttribute("skipped", "0");
		Path file = Path.of(System.getProperty("itemstacker.report"));
		Files.createDirectories(file.getParent());
		var transformer = TransformerFactory.newInstance().newTransformer();
		transformer.setOutputProperty(OutputKeys.INDENT, "yes");
		try (var stream = Files.newOutputStream(file)) {
			transformer.transform(new DOMSource(xml), new StreamResult(stream));
		}
	}
}
