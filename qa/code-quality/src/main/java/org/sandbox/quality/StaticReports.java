package org.sandbox.quality;

import static org.sandbox.quality.ReportXml.elements;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

final class StaticReports {
    private StaticReports() { }

    static Map<Finding, Integer> spotbugs(Path root, Path report, Path mainClasses, Path testClasses)
            throws IOException {
        Set<Path> outputs = new HashSet<>(2);
        Set<String> expectedClasses = new TreeSet<>();
        for (Path path : List.of(mainClasses, testClasses)) {
            Path output = path.toAbsolutePath().normalize();
            if (outputs.contains(output)) {
                continue;
            }
            Set<String> classes = binaryClasses(output);
            if (!classes.isEmpty()) {
                outputs.add(output);
                for (String binary : classes) {
                    if (!expectedClasses.add(binary)) {
                        throw new IOException("Shadowed SpotBugs input class " + binary + " in " + outputs);
                    }
                }
            }
        }
        if (outputs.isEmpty()) {
            return Map.of();
        }
        Document document = ReportXml.read(report);
        Element collection = document.getDocumentElement();
        if (!"BugCollection".equals(collection.getTagName()) || collection.getAttribute("version").isBlank()) {
            throw new IOException("Invalid SpotBugs report: " + report);
        }
        Element errors = only(collection, "Errors");
        if (integer(errors, "errors") != 0 || integer(errors, "missingClasses") != 0
                || errors.getElementsByTagName("Error").getLength() != 0
                || errors.getElementsByTagName("MissingClass").getLength() != 0) {
            throw new IOException("SpotBugs analysis is incomplete: " + report + "\n" + errors.getTextContent().strip());
        }
        Element project = only(collection, "Project");
        Set<Path> analyzed = elements(project, "Jar").stream()
                .map(jar -> Path.of(jar.getTextContent()).toAbsolutePath().normalize()).collect(Collectors.toSet());
        if (!analyzed.containsAll(outputs)) {
            throw new IOException("SpotBugs did not analyze all production/test outputs: " + outputs);
        }
        List<Path> sourceRoots = elements(project, "SrcDir").stream().map(e -> Path.of(e.getTextContent())).toList();
        Map<Finding, Integer> findings = new LinkedHashMap<>();
        List<Element> bugs = elements(collection, "BugInstance");
        Element summary = only(collection, "FindBugsSummary");
        verifyClassCoverage(summary, expectedClasses, report);
        if (integer(summary, "total_bugs") != bugs.size()) {
            throw new IOException("SpotBugs report summary does not match its contents: " + report);
        }
        Set<Path> compiledInputs = CompilerInputs.read(root.toRealPath(), Objects.requireNonNull(report.toAbsolutePath().getParent()));
        for (Element bug : bugs) {
            String type = required(bug, "type");
            String identity = required(bug, "instanceHash") + ":priority=" + required(bug, "priority");
            Set<String> sources = new HashSet<>();
            for (Element annotation : elements(bug, null)) {
                if ("true".equals(annotation.getAttribute("primary"))
                        && Set.of("Class", "Method", "Field").contains(annotation.getTagName())) {
                    identity += ":" + annotation.getTagName() + ":" + annotation.getAttribute("classname")
                            + ":" + annotation.getAttribute("name") + ":" + annotation.getAttribute("signature");
                    for (Element location : elements(annotation, "SourceLine")) {
                        sources.add(required(location, "sourcepath"));
                    }
                }
            }
            for (Element location : elements(bug, "SourceLine")) {
                if ("true".equals(location.getAttribute("primary"))) {
                    sources.add(required(location, "sourcepath"));
                }
            }
            if (sources.size() != 1) {
                throw new IOException("SpotBugs finding has missing or ambiguous primary source identity: " + type + " " + sources);
            }
            String relative = source(root, sourceRoots, compiledInputs, sources.iterator().next());
            findings.merge(new Finding("spotbugs:" + collection.getAttribute("version"), relative, type, identity), 1, Math::addExact);
        }
        return Map.copyOf(findings);
    }

    private static void verifyClassCoverage(Element summary, Set<String> expected, Path report) throws IOException {
        Set<String> seen = new TreeSet<>();
        for (Element pkg : elements(summary, "PackageStats")) {
            for (Element stat : elements(pkg, "ClassStats")) {
                String binary = required(stat, "class");
                if (!seen.add(binary)) {
                    throw new IOException("Duplicate SpotBugs class statistics for " + binary + " in " + report);
                }
            }
        }
        if (integer(summary, "total_classes") != seen.size()) {
            throw new IOException("SpotBugs class statistics disagree with its summary: " + report);
        }
        seen.removeIf(StaticReports::metadata);
        if (!seen.equals(expected)) {
            Set<String> missing = new TreeSet<>(expected);
            missing.removeAll(seen);
            seen.removeAll(expected);
            throw new IOException("SpotBugs class coverage differs in " + report + "; missing=" + missing + ", unexpected=" + seen);
        }
    }

    private static boolean metadata(String binary) {
        return "module-info".equals(binary) || "package-info".equals(binary) || binary.endsWith(".package-info");
    }

    private static Set<String> binaryClasses(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return Set.of();
        }
        try (var files = Files.walk(directory)) {
            return files.filter(Files::isRegularFile).map(directory::relativize).map(Path::toString)
                    .filter(name -> name.endsWith(".class"))
                    .map(name -> name.substring(0, name.length() - ".class".length()).replace('/', '.').replace('\\', '.'))
                    .filter(binary -> !metadata(binary)).collect(Collectors.toSet());
        }
    }

    private static String source(Path root, Iterable<Path> roots, Set<Path> compiledInputs, String source) throws IOException {
        Set<Path> candidates = new HashSet<>();
        Path realRoot = root.toRealPath();
        if (compiledInputs.isEmpty()) {
            for (Path directory : roots) {
                Path candidate = directory.resolve(source).normalize();
                if (Files.isRegularFile(candidate)) {
                    candidate = candidate.toRealPath();
                    if (!candidate.startsWith(realRoot)) {
                        throw new IOException("Quality source escapes repository: " + candidate);
                    }
                    candidates.add(candidate);
                }
            }
        } else {
            Path suffix = Path.of(source.replace('\\', '/'));
            for (Path input : compiledInputs) {
                if (input.endsWith(suffix)) candidates.add(input);
            }
        }
        if (candidates.size() != 1) {
            throw new IOException("Missing or ambiguous source for SpotBugs finding: " + source);
        }
        return realRoot.relativize(candidates.iterator().next()).toString().replace('\\', '/');
    }

    private static Element only(Element parent, String tag) throws IOException {
        List<Element> values = elements(parent, tag);
        if (values.size() != 1) {
            throw new IOException("Expected exactly one " + tag + " in quality report");
        }
        return values.getFirst();
    }

    private static String required(Element element, String attribute) throws IOException {
        String value = element.getAttribute(attribute);
        if (value.isBlank()) {
            throw new IOException("Missing " + attribute + " in " + element.getTagName());
        }
        return value;
    }

    private static int integer(Element element, String attribute) throws IOException {
        try {
            return Integer.parseInt(required(element, attribute));
        } catch (NumberFormatException ex) {
            throw new IOException("Invalid " + attribute + " in " + element.getTagName(), ex);
        }
    }
}
