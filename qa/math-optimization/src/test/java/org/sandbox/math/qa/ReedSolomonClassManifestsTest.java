/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReedSolomonClassManifestsTest {
    @TempDir Path temporary;

    @Test void recordsTheExactClassPathsOfTwoFreshJvmProcessesAndRejectsAMutatedClass() throws Exception {
        var source = temporary.resolve("ReedSolomonEncodingBaseline.java");
        var original = temporary.resolve("original");
        var applied = temporary.resolve("applied");
        var trees = List.of(original, applied);
        for (var tree : trees) {
            Files.createDirectory(tree);
            Files.writeString(source, """
                    public class ReedSolomonEncodingBaseline {
                        public static void main(String[] args) { System.out.print(Nested.value()); }
                        static class Nested { static String value() { return "%s"; } }
                    }
                    """.formatted(tree.getFileName()));
            assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                    "--release", "21", "-d", tree.toString(), source.toString()));
            Files.writeString(tree.resolve("ignored.txt"), "resource");
        }
        var manifests = new ReedSolomonEncodingTiming.ClassManifests(trees, temporary);
        manifests.write("before");
        try (manifests) {
            for (var tree : trees) {
                var vm = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-cp", tree.toString(), "ReedSolomonEncodingBaseline").start();
                assertEquals(0, vm.waitFor());
                assertEquals(tree.getFileName().toString(), vm.inputReader().readLine());
            }
        }
        for (var tree : trees) {
            var before = temporary.resolve(tree.getFileName() + "-classes-before.sha256");
            var after = temporary.resolve(tree.getFileName() + "-classes-after.sha256");
            assertEquals(-1, Files.mismatch(before, after));
            String nested = "ReedSolomonEncodingBaseline$Nested.class", driver = "ReedSolomonEncodingBaseline.class";
            assertEquals(List.of(CorpusFiles.sha256(tree.resolve(nested)) + "  " + nested,
                    CorpusFiles.sha256(tree.resolve(driver)) + "  " + driver), Files.readAllLines(before));
        }
        var failed = Files.createDirectory(temporary.resolve("changed"));
        var changed = new ReedSolomonEncodingTiming.ClassManifests(trees, failed);
        changed.write("before");
        Files.delete(applied.resolve("ReedSolomonEncodingBaseline$Nested.class"));
        Files.createDirectories(applied.resolve("extra"));
        Files.write(applied.resolve("extra/Other.class"), new byte[]{1, 2, 3});
        assertThrows(IOException.class, changed::close);
        assertEquals(-1, Files.mismatch(failed.resolve("original-classes-before.sha256"),
                failed.resolve("original-classes-after.sha256")));
        assertTrue(Files.readString(failed.resolve("applied-classes-after.sha256")).contains("  extra/Other.class\n"));
    }
}
