/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/** Recovery of exact SWT target coordinates from dated, official P2 repositories. */
public final class SwtOrbitRecovery {
    private static final String ORIGINAL = "https://download.eclipse.org/tools/orbit/simrel/orbit-aggregation/milestone/S202610121234";
    private static final String RELEASE = "https://download.eclipse.org/tools/orbit/simrel/orbit-aggregation/release/4.42.0/";
    private static final String SIMREL = "https://download.eclipse.org/releases/2026-12/202610301000/";
    private static final Map<String, String> SIMREL_PINS = Map.of(
            "org.apache.lucene.core", "10.5.2.v20261004-1000",
            "org.apache.lucene.analysis-smartcn", "10.5.2.v20261004-1000",
            "org.apache.lucene.analysis-common", "10.5.2.v20261004-1000",
            "org.apache.httpcomponents.core5.httpcore5", "5.4.4.v20260925-1000",
            "org.apache.httpcomponents.core5.httpcore5-h2", "5.4.4.v20260925-1000");
    // Derived from successful artifact 15932284660 (2026-12-05), ZIP SHA-256
    // 325ee7aba8e83e6f4e0b58fcc05088cb803c7891bcf030020aece1b42972f5dd.
    // This authenticates the historical per-report dependency coordinates, not JAR bytes.
    private static final String HISTORICAL = "a388954c7fabcc7b73f9150c2b6c063ff581473f65d218117dc6b536326c9100";
    private static final Set<String> PROPERTIES = Set.of("java.class.path", "surefire.test.class.path", "osgi.bundles", "osgi.framework");
    // Tycho extracts nested bundle classpath JARs into directories ending in .jar.
    // Match the entire path up to a classpath delimiter, not the first .jar suffix.
    private static final Pattern JAR = Pattern.compile("/\\.m2/repository/([^\\s,;:@]+\\.jar)(?=$|[\\s,;:@])");

    private SwtOrbitRecovery() { }

    private static Document parse(Path file) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(file.toFile());
    }

    static void splitTarget(Path original, Path output) throws Exception {
        Document target = parse(original);
        var repositories = target.getElementsByTagName("repository");
        Element repository = null;
        for (int i = 0; i < repositories.getLength(); i++) {
            var candidate = (Element) repositories.item(i);
            if (ORIGINAL.equals(candidate.getAttribute("location"))) {
                if (repository != null) throw new IOException("Duplicate original Orbit repository");
                repository = candidate;
            }
        }
        if (repository == null || !(repository.getParentNode() instanceof Element location)
                || !"location".equals(location.getTagName())
                || !"slicer".equals(location.getAttribute("includeMode"))) {
            throw new IOException("Expected pinned Orbit slicer location");
        }
        var units = location.getElementsByTagName("unit");
        var moved = new ArrayList<Element>();
        var seen = new TreeSet<String>();
        for (int i = 0; i < units.getLength(); i++) {
            var unit = (Element) units.item(i);
            String id = unit.getAttribute("id");
            String version = unit.getAttribute("version");
            if (unit.getParentNode() != location || !seen.add(id) || version.isBlank() || "0.0.0".equals(version)) {
                throw new IOException("Unexpected or unpinned Orbit unit: " + id);
            }
            if (SIMREL_PINS.containsKey(id)) {
                if (!SIMREL_PINS.get(id).equals(version)) throw new IOException("Changed SimRel pin: " + id);
                moved.add(unit);
            }
        }
        if (seen.size() != 19 || moved.size() != SIMREL_PINS.size()
                || location.getElementsByTagName("repository").getLength() != 1) {
            throw new IOException("Unexpected pinned Orbit target structure");
        }
        Element second = (Element) location.cloneNode(false);
        for (Element unit : moved) second.appendChild(unit);
        Element secondRepository = (Element) repository.cloneNode(true);
        secondRepository.setAttribute("location", SIMREL);
        second.appendChild(secondRepository);
        repository.setAttribute("location", RELEASE);
        location.getParentNode().insertBefore(second, location.getNextSibling());
        var factory = TransformerFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        factory.newTransformer().transform(new DOMSource(target), new StreamResult(output.toFile()));
    }

    record Inventory(String digest, Set<String> jars, int reports, int tests, int skipped, int failed, int unboundReports) { }

    static Inventory inventory(Path root) throws Exception {
        var byReport = new TreeMap<String, Set<String>>();
        var all = new TreeSet<String>();
        int tests = 0, skipped = 0, failed = 0, unboundReports = 0;
        List<Path> reports;
        try (var files = Files.walk(root)) {
            reports = files.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().startsWith("TEST-")
                    && p.getFileName().toString().endsWith(".xml")).toList();
        }
        for (Path report : reports) {
            var document = parse(report);
            var properties = document.getElementsByTagName("property");
            var jars = new TreeSet<String>();
            for (int i = 0; i < properties.getLength(); i++) {
                var property = (Element) properties.item(i);
                if (PROPERTIES.contains(property.getAttribute("name"))) {
                    var matcher = JAR.matcher(property.getAttribute("value"));
                    while (matcher.find()) jars.add(matcher.group(1));
                }
            }
            all.addAll(jars);
            byReport.put(root.relativize(report).toString().replace('\\', '/'), jars);
            var cases = document.getElementsByTagName("testcase");
            if (cases.getLength() != 0 && jars.isEmpty()) unboundReports++;
            tests += cases.getLength();
            for (int i = 0; i < cases.getLength(); i++) {
                var test = (Element) cases.item(i);
                if (test.getElementsByTagName("skipped").getLength() != 0) skipped++;
                if (test.getElementsByTagName("failure").getLength() != 0 || test.getElementsByTagName("error").getLength() != 0) failed++;
            }
        }
        var canonical = new StringBuilder();
        byReport.forEach((name, jars) -> {
            canonical.append(name).append('\n');
            jars.forEach(jar -> canonical.append(jar).append('\n'));
            canonical.append('\n');
        });
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        return new Inventory(digest, Set.copyOf(all), reports.size(), tests, skipped, failed, unboundReports);
    }

    static void requireHistorical(Inventory inventory) throws IOException {
        if (!HISTORICAL.equals(inventory.digest()) || inventory.jars().size() != 275 || inventory.reports() != 175
                || inventory.tests() != 5012 || inventory.skipped() != 462 || inventory.failed() != 0) {
            throw new IOException("Recovered runtime differs from historical SWT evidence: " + inventory.digest()
                    + "; reports=" + inventory.reports() + "; tests=" + inventory.tests()
                    + "; skipped=" + inventory.skipped() + "; failed=" + inventory.failed() + "; jars=" + inventory.jars().size());
        }
    }

    static void recordCohort(Path root, Path repository, Path output) throws Exception {
        record(root, repository, output, false);
    }

    private static void record(Path root, Path repository, Path output, boolean historical) throws Exception {
        Inventory inventory = inventory(root);
        if (historical) requireHistorical(inventory);
        else if (inventory.reports() == 0 || inventory.jars().isEmpty() || inventory.unboundReports() != 0
                || inventory.tests() <= inventory.skipped() || inventory.failed() != 0) {
            throw new IOException("A runtime receipt requires executed successful tests and dependency coordinates");
        }
        var lines = new ArrayList<String>();
        lines.add("# " + (historical ? "historical " : "") + "dependency-coordinate digest: " + inventory.digest());
        for (String jar : new TreeSet<>(inventory.jars())) {
            Path file = repository.resolve(jar).normalize();
            if (!file.startsWith(repository) || !Files.isRegularFile(file)) throw new IOException("Missing recovered JAR: " + jar);
            var digest = MessageDigest.getInstance("SHA-256");
            try (var stream = new DigestInputStream(Files.newInputStream(file), digest)) {
                stream.transferTo(java.io.OutputStream.nullOutputStream());
            }
            lines.add(HexFormat.of().formatHex(digest.digest()) + "  " + jar);
        }
        Files.write(output, lines, StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 3 && "target".equals(args[0])) {
            splitTarget(Path.of(args[1]), Path.of(args[2]));
        } else if (args.length == 4 && "record".equals(args[0])) {
            record(Path.of(args[1]), Path.of(args[2]).toAbsolutePath().normalize(), Path.of(args[3]), true);
        } else if (args.length == 4 && "cohort".equals(args[0])) {
            recordCohort(Path.of(args[1]), Path.of(args[2]).toAbsolutePath().normalize(), Path.of(args[3]));
        } else if (args.length == 2 && "inventory".equals(args[0])) {
            requireHistorical(inventory(Path.of(args[1])));
        } else {
            throw new IllegalArgumentException("target ORIGINAL OUTPUT | record REPORTS REPOSITORY OUTPUT | cohort REPORTS REPOSITORY OUTPUT | inventory REPORTS");
        }
    }
}
