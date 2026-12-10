/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeMap;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

class SwtOrbitRecoveryTest {
    @TempDir Path temp;

    private static String target() {
        var xml = new StringBuilder("""
                <target><locations>
                <location includeMode="slicer" includeSource="true" includeAllPlatforms="true" type="InstallableUnit">
                <unit id="org.apache.lucene.core" version="10.5.2.v20261004-1000"/>
                <unit id="org.apache.lucene.analysis-smartcn" version="10.5.2.v20261004-1000"/>
                <unit id="org.apache.lucene.analysis-common" version="10.5.2.v20261004-1000"/>
                <unit id="org.apache.httpcomponents.core5.httpcore5" version="5.4.4.v20260925-1000"/>
                <unit id="org.apache.httpcomponents.core5.httpcore5-h2" version="5.4.4.v20260925-1000"/>
                """);
        for (int i = 0; i < 14; i++) xml.append("<unit id=\"other.").append(i).append("\" version=\"1.2.3\"/>\n");
        return xml.append("""
                <repository location="https://download.eclipse.org/tools/orbit/simrel/orbit-aggregation/milestone/S202610121234"/>
                </location>
                <location includeMode="slicer"><unit id="untouched" version="2.3.4"/><repository location="https://example.invalid/unchanged"/></location>
                </locations></target>
                """).toString();
    }

    @Test
    void splitsOnlyRepositoryOriginsAndPreservesAllExactPins() throws Exception {
        Path input = Files.writeString(temp.resolve("original.target"), target(), StandardCharsets.UTF_8);
        Path output = temp.resolve("recovery.target");
        SwtOrbitRecovery.splitTarget(input, output);
        assertEquals(target(), Files.readString(input, StandardCharsets.UTF_8));
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var before = factory.newDocumentBuilder().parse(input.toFile());
        var after = factory.newDocumentBuilder().parse(output.toFile());
        var expected = new TreeMap<String, String>();
        var actual = new TreeMap<String, String>();
        var originalUnits = before.getElementsByTagName("unit");
        for (int i = 0; i < originalUnits.getLength(); i++) {
            var unit = (Element) originalUnits.item(i);
            expected.put(unit.getAttribute("id"), unit.getAttribute("version"));
        }
        var recoveredUnits = after.getElementsByTagName("unit");
        for (int i = 0; i < recoveredUnits.getLength(); i++) {
            var unit = (Element) recoveredUnits.item(i);
            actual.put(unit.getAttribute("id"), unit.getAttribute("version"));
        }
        assertEquals(expected, actual);
        assertEquals(20, recoveredUnits.getLength());
        var locations = after.getElementsByTagName("location");
        assertEquals(3, locations.getLength());
        assertEquals(14, ((Element) locations.item(0)).getElementsByTagName("unit").getLength());
        assertEquals(5, ((Element) locations.item(1)).getElementsByTagName("unit").getLength());
        assertEquals("true", ((Element) locations.item(1)).getAttribute("includeSource"));
        String text = Files.readString(output, StandardCharsets.UTF_8);
        assertTrue(text.contains("orbit-aggregation/release/4.42.0/"));
        assertTrue(text.contains("releases/2026-12/202610301000/"));
        assertTrue(text.contains("https://example.invalid/unchanged"));
    }

    @Test
    void refusesChangedOrUnpinnedOrbitInputs() throws Exception {
        Path input = Files.writeString(temp.resolve("original.target"), target().replace("10.5.2.v20261004-1000", "10.6.0"), StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> SwtOrbitRecovery.splitTarget(input, temp.resolve("recovery.target")));
        Files.writeString(input, target().replace("version=\"1.2.3\"", "version=\"0.0.0\""), StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> SwtOrbitRecovery.splitTarget(input, temp.resolve("recovery.target")));
    }

    @Test
    void inventoryRetainsEveryNestedTychoJarRatherThanItsBundleDirectory() throws Exception {
        Path file = temp.resolve("TEST-nested.xml");
        String prefix = ".cache/tycho/org.apache.ant-1.10.18.v20260906-1000.jar/lib/";
        String ant = prefix + "ant.jar";
        String launcher = prefix + "ant-launcher.jar";
        String report = """
                <testsuite><properties>
                <property name="java.class.path" value="/a/.m2/repository/%s:/a/.m2/repository/%s"/>
                <property name="osgi.bundles" value="reference:file:/a/.m2/repository/%s@start"/>
                </properties><testcase name="pass"/></testsuite>
                """.formatted(ant, launcher, ant);
        Files.writeString(file, report, StandardCharsets.UTF_8);
        var inventory = SwtOrbitRecovery.inventory(temp);
        assertEquals(Set.of(ant, launcher), inventory.jars());
        Files.writeString(file, report.replace("ant-launcher.jar", "ant-junit.jar"), StandardCharsets.UTF_8);
        assertNotEquals(inventory.digest(), SwtOrbitRecovery.inventory(temp).digest());
    }

    @Test
    void inventoryIgnoresRunnerPrefixAndOrderButDetectsCoordinateDrift() throws Exception {
        Path file = temp.resolve("TEST-example.xml");
        String report = """
                <testsuite><properties><property name="java.class.path" value="/a/.m2/repository/x/a.jar:/a/.m2/repository/y/b.jar"/></properties>
                <testcase name="pass"/><testcase name="skip"><skipped/></testcase></testsuite>
                """;
        Files.writeString(file, report, StandardCharsets.UTF_8);
        var first = SwtOrbitRecovery.inventory(temp);
        assertEquals(Set.of("x/a.jar", "y/b.jar"), first.jars());
        assertEquals(2, first.tests());
        assertEquals(1, first.skipped());
        assertEquals(0, first.failed());
        Files.writeString(file, report.replace("/a/.m2/repository/x/a.jar:/a/.m2/repository/y/b.jar", "/b/.m2/repository/y/b.jar:/b/.m2/repository/x/a.jar"), StandardCharsets.UTF_8);
        assertEquals(first.digest(), SwtOrbitRecovery.inventory(temp).digest());
        Files.writeString(file, report.replace("x/a.jar", "x/c.jar"), StandardCharsets.UTF_8);
        assertNotEquals(first.digest(), SwtOrbitRecovery.inventory(temp).digest());
        assertThrows(IOException.class, () -> SwtOrbitRecovery.requireHistorical(first));
    }

    @Test
    void releaseReceiptsDetectChangedDependencyBytesWithoutRewritingHistoricalIdentity() throws Exception {
        Path repository = Files.createDirectories(temp.resolve(".m2/repository"));
        Path dependency = Files.writeString(repository.resolve("dependency.jar"), "first-runtime");
        Path reports = Files.createDirectories(temp.resolve("reports"));
        Files.writeString(reports.resolve("TEST-release.xml"), releaseReport("<testcase name='runs'/>"));
        Path before = temp.resolve("before.sha256"), after = temp.resolve("after.sha256");
        SwtOrbitRecovery.recordCohort(reports, repository, before);
        SwtOrbitRecovery.recordCohort(reports, repository, after);
        assertEquals(Files.readString(before), Files.readString(after));
        Files.writeString(dependency, "different-runtime");
        SwtOrbitRecovery.recordCohort(reports, repository, after);
        assertNotEquals(Files.readString(before), Files.readString(after));
        assertThrows(IOException.class, () -> SwtOrbitRecovery.main(new String[] {
                "record", reports.toString(), repository.toString(), after.toString()}));
        Files.delete(dependency);
        assertThrows(IOException.class, () -> SwtOrbitRecovery.recordCohort(reports, repository, after));
    }

    @Test
    void releaseReceiptsRejectEmptyFailedSkippedOnlyAndUnboundRuns() throws Exception {
        Path repository = Files.createDirectories(temp.resolve(".m2/repository"));
        Files.writeString(repository.resolve("dependency.jar"), "runtime");
        Path reports = Files.createDirectories(temp.resolve("reports"));
        Path report = reports.resolve("TEST-release.xml"), output = temp.resolve("receipt.sha256");
        for (String cases : new String[] {"", "<testcase><skipped/></testcase>",
                "<testcase><error/></testcase>", "<testcase><failure/></testcase>"}) {
            Files.writeString(report, releaseReport(cases));
            assertThrows(IOException.class, () -> SwtOrbitRecovery.recordCohort(reports, repository, output));
        }
        Files.writeString(report, "<testsuite><testcase name='unbound'/></testsuite>");
        assertThrows(IOException.class, () -> SwtOrbitRecovery.recordCohort(reports, repository, output));
        Files.writeString(reports.resolve("TEST-bound.xml"), releaseReport("<testcase name='runs'/>"));
        assertThrows(IOException.class, () -> SwtOrbitRecovery.recordCohort(reports, repository, output),
                "One bound report must not conceal another report without dependency coordinates");
    }

    private static String releaseReport(String cases) {
        return "<testsuite><properties><property name='java.class.path' "
                + "value='/runner/.m2/repository/dependency.jar'/></properties>" + cases + "</testsuite>";
    }
}
