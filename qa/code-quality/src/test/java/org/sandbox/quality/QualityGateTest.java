package org.sandbox.quality;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QualityGateTest {
    private static final List<String> INVALID_BASELINES = List.of(
            "", "# sandbox-quality-baseline-v1\n0\tx\ty\tz\ta\n",
            "# sandbox-quality-baseline-v1\n1\tx\t../escape\tz\ta\n",
            "# sandbox-quality-baseline-v1\n1\tx\ty\tz\ta\n1\tx\ty\tz\ta\n");
    @TempDir Path directory;
    private final Finding oldFinding = new Finding("spotbugs:4.10.5", "module/src/A.java", "EI_EXPOSE_REP", "A#get()");
    private final Finding newFinding = new Finding("spotbugs:4.10.5", "module/src/B.java", "EI_EXPOSE_REP", "B#get()");

    @Test void unchangedReviewedOccurrencesPass() {
        assertDoesNotThrow(() -> QualityGate.verify(Map.of(oldFinding, 2), Map.of(oldFinding, 2)));
    }

    @Test void replacingAnOldFindingDoesNotHideANewFinding() {
        IOException error = assertThrows(IOException.class,
                () -> QualityGate.verify(Map.of(oldFinding, 1), Map.of(newFinding, 1)));
        assertTrue(error.getMessage().contains("module/src/B.java"));
    }

    @Test void aSecondIdenticalOccurrenceFails() {
        assertThrows(IOException.class, () -> QualityGate.verify(Map.of(oldFinding, 1), Map.of(oldFinding, 2)));
    }

    @Test void removedWarningsRequirePruningToPreventReintroduction() {
        IOException error = assertThrows(IOException.class, () -> QualityGate.verify(Map.of(oldFinding, 1), Map.of()));
        assertTrue(error.getMessage().contains("obsolete"));
    }

    @Test void inventoryRoundTripsEscapesAndCountsDeterministically() throws IOException {
        Path first = directory.resolve("first.tsv");
        Path second = directory.resolve("second.tsv");
        Finding escaped = new Finding("javac", "module/src/A.java", "rawtypes", "a\\b\ttext\nnext");
        Map<Finding, Integer> entries = Map.of(escaped, 2, oldFinding, 1);
        QualityGate.writeInventory(first, entries);
        QualityGate.writeInventory(second, entries);
        assertEquals(entries, QualityGate.readBaseline(first));
        assertEquals(Files.readString(first), Files.readString(second));
    }

    @Test void malformedBaselineCannotTurnIntoAnEmptyAllowanceSet() throws IOException {
        Path file = directory.resolve("baseline.tsv");
        for (String invalid : INVALID_BASELINES) {
            Files.writeString(file, invalid, StandardCharsets.UTF_8);
            assertThrows(IOException.class, () -> QualityGate.readBaseline(file));
        }
    }

    @Test void lifecyclePersistsEvidenceButNeverApprovesItsOwnFindings() throws IOException {
        Path module = directory.resolve("module");
        Path target = module.resolve("target");
        Files.createDirectories(target);
        Files.writeString(target.resolve("quality-javac-test.log"),
                "warning: [options] example test diagnostic\n[total 1ms]\n1 warning\n");
        String[] args = { "verify", directory.toString(), module.toString(), target.toString(),
                target.resolve("classes").toString(), target.resolve("test-classes").toString(), "jar",
                module.resolve("src/main/java").toString(), module.resolve("src/test/java").toString() };
        assertThrows(IOException.class, () -> QualityGate.main(args));
        Path candidate = target.resolve("quality-current.tsv");
        assertEquals(1, QualityGate.readBaseline(candidate).size());
        Path approved = directory.resolve("qa/code-quality/baseline/module/findings.tsv");
        assertTrue(Files.notExists(approved));
        args[0] = "inventory";
        QualityGate.main(args);
        assertTrue(Files.notExists(approved));
        QualityGate.writeInventory(approved, QualityGate.readBaseline(candidate));
        args[0] = "verify";
        assertDoesNotThrow(() -> QualityGate.main(args));
        args[0] = "skip";
        assertThrows(IllegalArgumentException.class, () -> QualityGate.main(args));
    }

    @Test void lifecycleRejectsMissingCheckstyleCoverage() throws IOException {
        Path module = Files.createDirectories(directory.resolve("module"));
        Path sources = Files.createDirectories(module.resolve("src/main/java"));
        Path source = sources.resolve("Example.java");
        Files.writeString(source, "class Example {}", StandardCharsets.UTF_8);
        Path target = Files.createDirectories(module.resolve("target"));
        Files.writeString(target.resolve("quality-javac-main.log"),
                "[parsing started SimpleFileObject[" + source + "]]\n[total 1ms]\n", StandardCharsets.UTF_8);
        String[] args = { "verify", directory.toString(), module.toString(), target.toString(),
                target.resolve("classes").toString(), target.resolve("test-classes").toString(), "jar",
                sources.toString(), module.resolve("src/test/java").toString() };
        assertThrows(IOException.class, () -> QualityGate.main(args));
        Files.writeString(target.resolve("checkstyle-result.xml"),
                "<checkstyle version='14.1.0'><file name='" + source + "'/></checkstyle>", StandardCharsets.UTF_8);
        assertDoesNotThrow(() -> QualityGate.main(args));
    }
}
