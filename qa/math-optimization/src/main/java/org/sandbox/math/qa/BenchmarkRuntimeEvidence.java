/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Retains the actually compiled variants and checks their runtime inputs outside timing. */
final class BenchmarkRuntimeEvidence {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SCHEMA = "sandbox.benchmark-runtime-evidence/v1";
    private BenchmarkRuntimeEvidence() { }

    record Trial(String benchmark, String workload, String fixtureSha256) { }

    static Snapshot begin(Path evidence, Path compiled, Trial trial, List<Path> archives) throws IOException {
        if (!Files.isDirectory(evidence, LinkOption.NOFOLLOW_LINKS) || trial.benchmark().isBlank()
                || trial.workload().isBlank() || !trial.fixtureSha256().matches("[0-9a-f]{64}"))
            throw new IOException("A fresh evidence directory and complete trial identity are required");
        var files = compiledTree(compiled);
        var runtime = runtime(archives);
        Path receipt = Files.createTempDirectory(evidence, "fork-" + ProcessHandle.current().pid() + "-");
        Path retained = Files.createDirectory(receipt.resolve("compiled"));
        for (String name : files.keySet()) {
            Path target = retained.resolve(CorpusFiles.safePath(name));
            Files.createDirectories(target.getParent()); Files.copy(compiled.resolve(name), target);
        }
        if (!files.equals(tree(retained))) throw new IOException("Compiled artifact copy changed");
        var before = new LinkedHashMap<String, Object>();
        before.put("schema", SCHEMA); before.put("trial", trial);
        before.put("processId", ProcessHandle.current().pid());
        before.put("processStartedAt", ProcessHandle.current().info().startInstant()
                .orElseThrow(() -> new IOException("Measurement process start is unavailable")).toString());
        before.put("jvm", org.openjdk.jmh.util.Utils.getCurrentJvm());
        before.put("javaRuntime", System.getProperty("java.runtime.version"));
        before.put("classPath", System.getProperty("java.class.path"));
        before.put("jvmArguments", ManagementFactory.getRuntimeMXBean().getInputArguments());
        before.put("compiledFiles", files); before.put("runtimeFiles", runtime);
        write(receipt.resolve("before.json"), before);
        return new Snapshot(receipt, compiled, trial, List.copyOf(archives), files, runtime,
                CorpusFiles.sha256(receipt.resolve("before.json")));
    }

    record Snapshot(Path directory, Path compiled, Trial trial, List<Path> archives,
            Map<String, String> files, Map<String, String> runtime, String beforeSha256) {
        Snapshot {
            archives = List.copyOf(archives); files = Map.copyOf(files); runtime = Map.copyOf(runtime);
        }
        void complete() throws IOException {
            CorpusFiles.requireHash(directory.resolve("before.json"), beforeSha256);
            if (!files.equals(tree(compiled)) || !files.equals(tree(directory.resolve("compiled"))))
                throw new IOException("Compiled benchmark bytes changed during the trial");
            if (!runtime.equals(BenchmarkRuntimeEvidence.runtime(archives)))
                throw new IOException("Benchmark runtime bytes changed during the trial");
            write(directory.resolve("completed.json"), Map.of("schema", SCHEMA, "beforeSha256", beforeSha256,
                    "compiledFiles", new TreeMap<>(files), "runtimeFiles", new TreeMap<>(runtime)));
        }
    }

    /** A failed or missing fork remains a failed evidence cohort, even if timing JSON exists. */
    static Map<String, Object> verify(Path directory, Map<Trial, Integer> expected) throws IOException {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) || expected.isEmpty()
                || expected.values().stream().anyMatch(count -> count == null || count <= 0))
            throw new IOException("Expected a complete positive fork inventory");
        var counts = new LinkedHashMap<Trial, Integer>(); var receipts = new ArrayList<Map<String, String>>();
        var processes = new HashSet<String>();
        JsonNode compiledReference = null, runtimeReference = null, classPathReference = null, argumentsReference = null;
        List<Path> entries;
        try (var paths = Files.list(directory)) { entries = paths.sorted().toList(); }
        for (Path entry : entries) {
            if (!Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Unexpected evidence member: " + entry);
            Path beforePath = entry.resolve("before.json"), completePath = entry.resolve("completed.json");
            if (!Files.isRegularFile(beforePath, LinkOption.NOFOLLOW_LINKS)
                    || !Files.isRegularFile(completePath, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Missing plain before/after binary evidence receipt");
            var before = JSON.readTree(beforePath.toFile()); var complete = JSON.readTree(completePath.toFile());
            if (!SCHEMA.equals(before.path("schema").asText()) || !SCHEMA.equals(complete.path("schema").asText())
                    || !before.path("trial").isObject() || !before.path("compiledFiles").isObject()
                    || !before.path("runtimeFiles").isObject() || before.path("runtimeFiles").isEmpty()
                    || !before.path("classPath").isTextual() || before.path("classPath").asText().isBlank()
                    || !before.path("jvmArguments").isArray())
                throw new IOException("Incomplete binary evidence receipt");
            if (!org.openjdk.jmh.util.Utils.getCurrentJvm().equals(before.path("jvm").asText())
                    || !System.getProperty("java.runtime.version").equals(before.path("javaRuntime").asText()))
                throw new IOException("Binary evidence belongs to a different measurement JVM");
            CorpusFiles.requireHash(beforePath, complete.path("beforeSha256").asText());
            for (String field : List.of("compiledFiles", "runtimeFiles"))
                if (!before.path(field).equals(complete.path(field))) throw new IOException("Before/after binary identity differs");
            if (!JSON.valueToTree(compiledTree(entry.resolve("compiled"))).equals(before.path("compiledFiles")))
                throw new IOException("Retained compiled bytes do not match their receipt");
            var identity = before.path("trial");
            var trial = new Trial(identity.path("benchmark").asText(), identity.path("workload").asText(),
                    identity.path("fixtureSha256").asText());
            if (!expected.containsKey(trial)) throw new IOException("Unexpected binary evidence trial: " + trial);
            counts.merge(trial, 1, Integer::sum);
            if (compiledReference == null) {
                compiledReference = before.path("compiledFiles"); runtimeReference = before.path("runtimeFiles");
                classPathReference = before.path("classPath"); argumentsReference = before.path("jvmArguments");
            } else if (!compiledReference.equals(before.path("compiledFiles")) || !runtimeReference.equals(before.path("runtimeFiles"))
                    || !classPathReference.equals(before.path("classPath")) || !argumentsReference.equals(before.path("jvmArguments")))
                throw new IOException("Mixed compiled or runtime bytes across forks");
            if (!before.path("processId").isIntegralNumber() || !before.path("processId").canConvertToLong()
                    || before.path("processId").asLong() <= 0
                    || !processes.add(before.path("processId").asText() + "@" + processStartedAt(before)))
                throw new IOException("Missing or duplicated measurement process");
            receipts.add(Map.of("directory", entry.getFileName().toString(), "beforeSha256", CorpusFiles.sha256(beforePath),
                    "completedSha256", CorpusFiles.sha256(completePath)));
        }
        if (!expected.equals(counts)) throw new IOException("Missing or additional binary evidence forks");
        return Map.of("schema", SCHEMA, "status", "COMPLETE", "forks", receipts,
                "compiledFiles", compiledReference, "runtimeFiles", runtimeReference,
                "classPath", classPathReference, "jvmArguments", argumentsReference);
    }

    private static Instant processStartedAt(JsonNode receipt) throws IOException {
        var value = receipt.path("processStartedAt");
        if (!value.isTextual() || value.asText().isBlank()) throw new IOException("Missing measurement process start");
        try { return Instant.parse(value.asText()); }
        catch (DateTimeParseException invalid) { throw new IOException("Invalid measurement process start", invalid); }
    }

    private static Map<String, String> compiledTree(Path directory) throws IOException {
        var files = tree(directory);
        for (String variant : List.of("original/", "generated/"))
            if (files.keySet().stream().noneMatch(name -> name.startsWith(variant) && name.endsWith(".class")))
                throw new IOException("Missing actually compiled variant: " + variant);
        return files;
    }

    private static Map<String, String> runtime(List<Path> archives) throws IOException {
        var result = new TreeMap<String, String>();
        Path home = Path.of(System.getProperty("java.home"));
        var files = new ArrayList<>(archives);
        files.add(Path.of(org.openjdk.jmh.util.Utils.getCurrentJvm())); files.add(home.resolve("release"));
        files.add(home.resolve("lib/modules"));
        var vm = List.of("lib/server/libjvm.so", "lib/server/libjvm.dylib", "bin/server/jvm.dll").stream()
                .map(home::resolve).filter(Files::isRegularFile).toList();
        if (vm.size() != 1) throw new IOException("Cannot identify the JVM implementation binary");
        files.add(vm.getFirst());
        for (String entry : System.getProperty("java.class.path").split(Pattern.quote(File.pathSeparator), -1)) {
            if (entry.isBlank()) throw new IOException("Unbounded empty classpath entry");
            Path path = Path.of(entry).toRealPath();
            if (Files.isDirectory(path)) {
                for (var file : tree(path).entrySet()) result.put(path.resolve(file.getKey()).toString(), file.getValue());
            } else files.add(path);
        }
        for (Path file : files) {
            Path real = file.toRealPath();
            if (!Files.isRegularFile(real, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Nonregular runtime input: " + real);
            result.put(real.toString(), CorpusFiles.sha256(real));
        }
        return result;
    }

    private static Map<String, String> tree(Path directory) throws IOException {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing artifact directory: " + directory);
        var result = new TreeMap<String, String>();
        try (var paths = Files.walk(directory)) {
            for (Path path : paths.sorted().toList()) {
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) continue;
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Nonregular artifact: " + path);
                String name = directory.relativize(path).toString().replace('\\', '/');
                CorpusFiles.safePath(name); result.put(name, CorpusFiles.sha256(path));
            }
        }
        return result;
    }

    private static void write(Path path, Object value) throws IOException {
        Files.writeString(path, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(value) + "\n",
                StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
    }
}
