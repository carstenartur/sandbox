package org.sandbox.quality;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import org.w3c.dom.Element;

final class CheckstyleReports {
    private CheckstyleReports() { }

    static void verify(Path root, Path target) throws IOException {
        Set<Path> expected = CompilerInputs.read(root, target);
        Path report = target.resolve("checkstyle-result.xml");
        if (expected.isEmpty() && !Files.exists(report)) {
            return;
        }
        Element document = ReportXml.read(report).getDocumentElement();
        if (!"checkstyle".equals(document.getTagName()) || document.getAttribute("version").isBlank()
                || document.getElementsByTagName("error").getLength() != 0) {
            throw new IOException("Checkstyle report is invalid or contains findings: " + report);
        }
        var files = ReportXml.elements(document, "file");
        Set<Path> checked = HashSet.newHashSet(files.size());
        for (Element file : files) {
            Path source = CompilerInputs.source(root, file.getAttribute("name"));
            if (!checked.add(source)) {
                throw new IOException("Duplicate Checkstyle source: " + source);
            }
        }
        expected.removeAll(checked);
        if (!expected.isEmpty()) {
            throw new IOException("Checkstyle omitted compiled sources: " + expected.stream().sorted().toList());
        }
    }

}
