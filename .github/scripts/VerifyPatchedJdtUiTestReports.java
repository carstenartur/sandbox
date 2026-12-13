/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;

/** Requires successful native execution of the pinned host's regression tests. */
public final class VerifyPatchedJdtUiTestReports {
    private static final String IMPORTS = "org.eclipse.jdt.ui.tests.core.ImportOrganizeTest25";
    private static final List<String> CLASSES = List.of(IMPORTS,
            "org.eclipse.jdt.ui.tests.quickfix.CoordinatedCleanUpPreviewTest",
            "org.eclipse.jdt.ui.tests.quickfix.MultiFileCleanUpScopeExpansionTest");
    private static final Set<String> MODULE_TESTS = Set.of(
            "testGeneratedModuleChangeJoinsSourceOnlyPreviewAndUndoesEveryFile",
            "testSharedDescriptorConnectsCandidatesAndContributorsButNotIndependentImports",
            "testExistingModuleEditsAndUnchangedSourceRemainCoordinated");

    private VerifyPatchedJdtUiTestReports() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: VerifyPatchedJdtUiTestReports <surefire-reports>");
        }
        Path reports = Path.of(args[0]);
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        int total = 0;
        for (String className : CLASSES) {
            Path report = reports.resolve("TEST-" + className + ".xml");
            require(Files.isRegularFile(report), "Missing native test report: " + className);
            Element suite;
            try (var input = Files.newInputStream(report)) {
                suite = factory.newDocumentBuilder().parse(input).getDocumentElement();
            }
            require("testsuite".equals(suite.getTagName()) && className.equals(suite.getAttribute("name")),
                    "Unexpected test suite in " + report);
            for (String attribute : List.of("failures", "errors", "skipped")) {
                require(Integer.parseInt(suite.getAttribute(attribute)) == 0,
                        className + " has nonzero " + attribute);
            }
            var cases = suite.getElementsByTagName("testcase");
            require(cases.getLength() > 0 && cases.getLength() == Integer.parseInt(suite.getAttribute("tests")),
                    "Missing or inconsistent test cases for " + className);
            Set<String> methods = new HashSet<>();
            for (int index = 0; index < cases.getLength(); index++) {
                Element test = (Element) cases.item(index);
                require(className.equals(test.getAttribute("classname")), "Unexpected testcase class in " + report);
                for (String outcome : List.of("failure", "error", "skipped")) {
                    require(test.getElementsByTagName(outcome).getLength() == 0,
                            className + " contains a testcase with " + outcome);
                }
                require(methods.add(test.getAttribute("name")), "Duplicate testcase in " + report);
            }
            if (IMPORTS.equals(className)) {
                require(methods.containsAll(MODULE_TESTS), "Required module regression did not execute: " + className);
            }
            total += cases.getLength();
            System.out.println(className + ": " + cases.getLength() + " tests, no failures, errors or skips");
        }
        System.out.println("Verified " + total + " native tests in all three required classes.");
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new IllegalStateException(message);
        }
    }
}
