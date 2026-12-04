/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.runner.BenchmarkList;
import org.openjdk.jmh.runner.BenchmarkListEntry;
import org.sandbox.jdt.internal.corext.fix.math.MathematicalAnalysis;

class JmhRegistrationTest {
    @Test void allCompiledBenchmarkMethodsHaveLoadableJmhTargets() throws Exception {
        List<BenchmarkListEntry> entries;
        try (var index = getClass().getResourceAsStream(BenchmarkList.BENCHMARK_LIST)) {
            assertNotNull(index, "JMH annotation processing must write the benchmark index");
            entries = BenchmarkList.readBenchmarkList(index);
        }
        Set<String> expected = compiledBenchmarkMethods();
        assertFalse(expected.isEmpty(), "Expected to discover compiled @Benchmark methods");
        var registered = entries.stream().map(BenchmarkListEntry::getUsername).collect(Collectors.toCollection(TreeSet::new));
        assertEquals(expected, registered, "JMH index must cover the compiled @Benchmark methods");
        assertEquals(entries.size(), new HashSet<>(entries).size(), "JMH entries must be unique");

        for (var entry : entries) {
            String target = entry.generatedTarget();
            int separator = target.lastIndexOf('.');
            Class<?> runner = Class.forName(target.substring(0, separator), false, getClass().getClassLoader());
            String methodName = target.substring(separator + 1);
            assertTrue(Arrays.stream(runner.getDeclaredMethods()).anyMatch(method -> method.getName().equals(methodName)), target);
        }
    }

    private static Set<String> compiledBenchmarkMethods() throws Exception {
        Path classes = Path.of(MathematicalAnalysis.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        ClassLoader loader = MathematicalAnalysis.class.getClassLoader();
        var names = new TreeSet<String>();
        try (var files = Files.walk(classes)) {
            for (Path file : files.filter(JmhRegistrationTest::isClassFile).toList()) {
                String classFile = classes.relativize(file).toString();
                String binaryName = classFile.substring(0, classFile.length() - ".class".length()).replace(File.separatorChar, '.');
                if (binaryName.contains(".jmh_generated.")) {
                    continue;
                }
                Class<?> type = Class.forName(binaryName, false, loader);
                if (Modifier.isAbstract(type.getModifiers())) {
                    continue;
                }
                for (Class<?> declaringType = type; declaringType != null; declaringType = declaringType.getSuperclass()) {
                    for (var method : declaringType.getDeclaredMethods()) {
                        if (method.isAnnotationPresent(Benchmark.class)) {
                            names.add(type.getCanonicalName() + "." + method.getName());
                        }
                    }
                }
            }
        }
        return names;
    }

    private static boolean isClassFile(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".class") && !name.equals("package-info.class") && !name.equals("module-info.class");
    }
}
