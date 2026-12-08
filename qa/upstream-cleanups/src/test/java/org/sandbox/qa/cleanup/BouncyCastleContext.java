/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Portable identities use actual binary bytes and ordered inputs, never dependency coordinates. */
final class BouncyCastleContext {
    private static final Gson JSON = new Gson();
    private final Map<Path, String> binaries = new HashMap<>();
    private final Map<Path, String> roots = new HashMap<>();
    private final Map<String, String> identity = new TreeMap<>();
    private final Set<Path> outputs = new HashSet<>();

    BouncyCastleContext(Map<Path, String> roots, Set<Path> outputs) {
        this.roots.putAll(roots);
        this.outputs.addAll(outputs);
    }

    Map<String, String> identity() { return Map.copyOf(identity); }

    static Map<String, String> capture(Path checkout, Path output, NativeBouncyCastle.VectorData data,
            NativeBouncyCastle nativeBuild) throws Exception {
        var current = data.verifyCurrent("Pinned vectors changed before capturing the portable context");
        return captureVerified(checkout, output, data, nativeBuild, current);
    }

    static Map<String, String> captureVerified(Path checkout, Path output, NativeBouncyCastle.VectorData data,
            NativeBouncyCastle nativeBuild, BouncyCastleVectors.Snapshot current) throws Exception {
        var context = new BouncyCastleContext(Map.of(), Set.of());
        var model = JsonParser.parseString(Files.readString(output.resolve("bc-model.json"))).getAsJsonObject();
        context.roots.put(checkout.toRealPath(), "checkout");
        context.roots.put(output.toRealPath(), "evidence");
        context.roots.put(data.directory().toRealPath(), "vectors");
        Path jdk = Path.of(model.get("javaHome").getAsString()).toRealPath();
        Path gradle = Path.of(model.get("gradleHome").getAsString()).toRealPath();
        context.roots.put(Path.of(model.get("gradleUserHome").getAsString()).toRealPath(), "gradle-cache");
        context.roots.put(Path.of(model.get("nativeHome").getAsString()).toRealPath(), "native-home");
        assertEquals(Path.of(System.getProperty("java.home")).toRealPath(), jdk, "Native compiler JDK identity");
        context.roots.put(jdk, "jdk");
        context.roots.put(gradle, "gradle");
        context.identity.put("jdk", treeDigest(jdk, true));
        context.identity.put("gradle", treeDigest(gradle, true));
        context.identity.put("source.commit", NativeBouncyCastle.COMMIT);
        context.identity.put("vectors.commit", data.headCommit());
        context.identity.put("vectors.tree", current.tree());
        context.identity.put("prepared.inputs", portableMap(nativeBuild.preparedInputs()));
        context.identity.put("vectors.inputs", portableMap(current.fingerprints()));
        context.identity.put("gradle.version", model.get("gradleVersion").getAsString());
        context.identity.put("java.version", model.get("javaVersion").getAsString());
        context.identity.put("gradle.workers", model.get("maxWorkers").getAsString());
        context.identity.put("host.os", System.getProperty("os.name"));
        context.identity.put("host.arch", System.getProperty("os.arch"));
        context.identity.put("diagnostic.locale", "C.UTF-8/en/US");
        context.identity.put("java.tool.options", "fixed-English-locale/private-empty-home");
        context.identity.put("helper.inputs", treeDigest(output.resolve("helper-inputs"), false));
        context.identity.put("helper.binary", NativeBouncyCastle.hash(output.resolve("org.sandbox.qa.cleanup.corpus_1.0.0.jar")));
        context.identity.put("product.checksums", NativeBouncyCastle.hash(output.resolve("product-SHA256SUMS")));
        context.identity.put("product.commit", Files.readString(output.resolve("product-commit.txt")).strip());
        for (JsonElement path : model.getAsJsonArray("outputs")) {
            Path produced = Path.of(path.getAsString());
            assertTrue(produced.isAbsolute() && produced.normalize().equals(produced) && produced.startsWith(checkout), "Native output escapes checkout");
            assertTrue(context.outputs.add(produced), "Duplicate native output");
        }
        context.value("produced.outputs", model.get("outputs"));
        context.arguments("gradle.jvmArguments", model.getAsJsonArray("gradleJvmArgs"));
        context.buildClasspaths(model.getAsJsonArray("buildClasspaths"));
        for (JsonElement element : model.getAsJsonArray("views")) {
            JsonObject view = element.getAsJsonObject();
            assertEquals(jdk, Path.of(view.get("javaHome").getAsString()).toRealPath(), "Every native compiler must use the verified JDK");
            String prefix = "compile/" + view.get("name").getAsString() + "/";
            for (String key : List.of("task", "source", "target", "release", "encoding", "destination", "javaHome", "roots", "files"))
                context.value(prefix + key, view.get(key));
            for (String key : List.of("classpath", "sourcepath", "annotationProcessorPath"))
                context.paths(prefix + key, view.getAsJsonArray(key));
            context.arguments(prefix + "arguments", view.getAsJsonArray("compilerArgs"));
            context.arguments(prefix + "jvmArguments", view.getAsJsonArray("compilerJvmArgs"));
        }
        context.value("empty.contexts", model.get("empty"));
        var tasks = new java.util.TreeSet<String>();
        for (JsonElement element : model.getAsJsonArray("tests")) {
            JsonObject test = element.getAsJsonObject();
            String task = test.get("task").getAsString();
            assertTrue(tasks.add(task), "Duplicate native test context");
            assertEquals(jdk, Path.of(test.get("javaHome").getAsString()).toRealPath(), "Every native test must use the verified JDK");
            String prefix = "test/" + task + "/";
            for (String key : List.of("javaHome", "systemProperties", "includes", "excludes",
                    "filterIncludes", "filterExcludes", "minHeapSize", "maxHeapSize", "maxParallelForks",
                    "forkEvery", "enableAssertions", "framework", "environment", "workingDir")) context.value(prefix + key, test.get(key));
            for (String key : List.of("classpath", "classes")) context.paths(prefix + key, test.getAsJsonArray(key));
            context.arguments(prefix + "jvmArguments", test.getAsJsonArray("jvmArgs"));
        }
        assertEquals(new java.util.TreeSet<>(NativeBouncyCastle.TESTS), tasks, "Complete native test contexts");
        return context.identity();
    }

    private static String portableMap(Map<Path, String> source) {
        var result = new TreeMap<String, String>();
        source.forEach((path, hash) -> result.put(path.toString().replace('\\', '/'), hash));
        return JSON.toJson(result);
    }

    private void value(String key, JsonElement element) {
        assertNotNull(element, "Missing portable context field: " + key);
        identity.put(key, portable(canonical(element)).toString());
    }

    private static JsonElement canonical(JsonElement element) {
        if (element.isJsonObject()) {
            var result = new JsonObject();
            new TreeMap<>(element.getAsJsonObject().asMap()).forEach((key, value) -> result.add(key, canonical(value)));
            return result;
        }
        if (element.isJsonArray()) {
            var result = new JsonArray();
            element.getAsJsonArray().forEach(value -> result.add(canonical(value)));
            return result;
        }
        return element;
    }

    private JsonElement portable(JsonElement element) {
        if (element.isJsonObject()) {
            var result = new JsonObject();
            element.getAsJsonObject().entrySet().forEach(entry -> result.add(entry.getKey(), portable(entry.getValue())));
            return result;
        }
        if (element.isJsonArray()) {
            var result = new JsonArray();
            element.getAsJsonArray().forEach(value -> result.add(portable(value)));
            return result;
        }
        return element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()
                ? new com.google.gson.JsonPrimitive(portableText(element.getAsString())) : element;
    }

    private String portableText(String text) {
        // Only independently verified private/toolchain roots may be relocated.
        for (var root : roots.entrySet().stream().sorted((a, b) -> Integer.compare(b.getKey().toString().length(), a.getKey().toString().length())).toList()) {
            String path = root.getKey().toString().replace('\\', '/');
            var pattern = java.util.regex.Pattern.compile("(?<![\\w/.-])" + java.util.regex.Pattern.quote(path) + "(?=$|[/\\s\"':;])");
            text = pattern.matcher(text).replaceAll(java.util.regex.Matcher.quoteReplacement("@" + root.getValue()));
        }
        return text;
    }

    void paths(String key, JsonArray paths) throws Exception {
        assertNotNull(paths, "Missing ordered native path inventory: " + key);
        var entries = new ArrayList<String>();
        var order = new ArrayList<String>();
        for (JsonElement element : paths) {
            Path path = Path.of(element.getAsString());
            assertTrue(path.isAbsolute(), "Native paths must be absolute");
            assertEquals(path.normalize(), path, "Noncanonical native path");
            String label = JSON.toJson(portableText(path.toString()));
            if (label.equals(JSON.toJson(path.toString())) || label.contains("@gradle-cache/")) label = "external/" + path.getFileName();
            String fingerprint = binaries.get(path);
            if (fingerprint == null) {
                fingerprint = binaryDigest(path);
                binaries.put(path, fingerprint);
            }
            entries.add(label + "\t" + fingerprint);
            order.add(label);
            identity.put(key + "/stable/" + (entries.size() - 1), canonicalBinary(path, outputs));
            if (!path.startsWith(roots.entrySet().stream().filter(entry -> entry.getValue().equals("checkout"))
                    .map(Map.Entry::getKey).findFirst().orElseThrow())) {
                identity.put("external/" + key + "/" + (entries.size() - 1), label + "\t" + fingerprint);
            }
        }
        identity.put(key, JSON.toJson(entries));
        identity.put(key + "/order", JSON.toJson(order));
    }

    void buildClasspaths(JsonArray projects) throws Exception {
        assertNotNull(projects, "Missing project buildscript classpaths");
        var names = new java.util.TreeSet<String>();
        for (JsonElement element : projects) {
            JsonObject project = element.getAsJsonObject();
            String name = project.get("project").getAsString();
            assertTrue(names.add(name), "Duplicate buildscript project");
            paths("gradle/buildscript/" + name + "/classpath", project.getAsJsonArray("classpath"));
        }
        assertTrue(names.contains(":"), "The root buildscript must be included");
        identity.put("gradle.buildProjects", JSON.toJson(names));
    }

    void arguments(String key, JsonArray arguments) throws Exception {
        assertNotNull(arguments, "Missing compiler arguments");
        var copy = arguments.deepCopy();
        for (int i = 0; i < copy.size(); i++) {
            String option = copy.get(i).getAsString();
            assertFalse(option.startsWith("@") || option.startsWith("--module-path=")
                    || option.startsWith("--class-path=") || option.startsWith("--patch-module")
                    || option.startsWith("--processor-module-path=") || option.startsWith("--processor-path=")
                    || option.startsWith("--upgrade-module-path") || option.startsWith("--module-source-path")
                    || option.startsWith("--source-path") || option.equals("-sourcepath")
                    || option.startsWith("--system") || option.equals("-bootclasspath")
                    || option.startsWith("--boot-class-path") || option.equals("-extdirs") || option.equals("-endorseddirs")
                    || option.startsWith("-Xbootclasspath") || option.startsWith("-agentpath:")
                    || option.startsWith("-agentlib:"), "Unsupported untracked compiler/JVM input: " + option);
            if (option.startsWith("-javaagent:")) {
                String[] agent = option.substring("-javaagent:".length()).split("=", 2);
                var paths = new JsonArray();
                paths.add(agent[0]);
                String inventory = key + "/agent-" + i;
                paths(inventory, paths);
                copy.set(i, new com.google.gson.JsonPrimitive("-javaagent:@" + inventory + (agent.length == 2 ? "=" + agent[1] : "")));
                continue;
            }
            if (List.of("--module-path", "-p", "--class-path", "-classpath", "-cp", "-processorpath", "--processor-path", "--processor-module-path").contains(option)) {
                assertTrue(++i < copy.size(), "Missing path argument for " + option);
                var paths = new JsonArray();
                for (String path : copy.get(i).getAsString().split(java.util.regex.Pattern.quote(java.io.File.pathSeparator), -1)) {
                    assertFalse(path.isBlank(), "Implicit working-directory compiler path");
                    paths.add(path);
                }
                String inventory = key + "/path-" + i;
                paths(inventory, paths);
                copy.set(i, new com.google.gson.JsonPrimitive("@" + inventory));
            }
        }
        value(key, copy);
    }

    static String binaryDigest(Path path) throws Exception {
        return NativeBouncyCastle.hash(canonicalBinary(path.toAbsolutePath().normalize(), Set.of()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static String canonicalBinary(Path path, Set<Path> outputs) throws Exception {
        // Map.of iteration order is deliberately randomized between JVMs.
        // Canonicalize only object keys; array order is actual classpath order.
        return JSON.toJson(canonical(JSON.toJsonTree(binary(path, new HashSet<>(), outputs))));
    }

    private static Object binary(Path path, java.util.Set<Path> visited, Set<Path> outputs) throws Exception {
        noSymlinkAncestors(path);
        BasicFileAttributes attributes;
        try { attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); }
        catch (NoSuchFileException absent) { return Map.of("state", "ABSENT"); }
        assertFalse(attributes.isSymbolicLink(), "Symbolic classpath entry: " + path);
        if (!visited.add(path)) return Map.of("state", "CYCLE", "name", path.getFileName().toString());
        boolean produced = outputs.stream().anyMatch(path::startsWith);
        if (attributes.isDirectory()) {
            visited.remove(path);
            return Map.of("state", "DIRECTORY", "sha256", produced ? "GENERATED_OUTPUT" : treeDigest(path, false));
        }
        assertTrue(attributes.isRegularFile(), "Unexpected binary input: " + path);
        var result = new TreeMap<String, Object>();
        result.put("state", "FILE");
        result.put("sha256", produced ? "GENERATED_OUTPUT" : path.getFileName().toString().endsWith(".jar")
                ? jarDigest(path) : NativeBouncyCastle.hash(path));
        if (path.getFileName().toString().endsWith(".jar")) {
            try (var jar = new JarFile(path.toFile(), false)) {
                String classpath = jar.getManifest() == null ? null : jar.getManifest().getMainAttributes().getValue(Attributes.Name.CLASS_PATH);
                if (classpath != null && !classpath.isBlank()) {
                    var references = new ArrayList<Object>();
                    for (String entry : classpath.strip().split("\\s+")) {
                        URI uri = URI.create(entry);
                        assertFalse(uri.isAbsolute() || uri.getRawAuthority() != null || uri.getQuery() != null || uri.getFragment() != null,
                                "Nonrelative manifest classpath: " + entry);
                        Path target = path.getParent().resolve(uri.getPath()).normalize();
                        references.add(Map.of("entry", entry, "input", binary(target, visited, outputs)));
                    }
                    result.put("manifest", references);
                }
            }
        }
        visited.remove(path);
        return result;
    }

    static String treeDigest(Path root, boolean allowInternalLinks) throws Exception {
        noSymlinkAncestors(root.toAbsolutePath());
        var rootAttributes = Files.readAttributes(root, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        assertTrue(rootAttributes.isDirectory() && !rootAttributes.isSymbolicLink(), "Missing or symbolic input directory: " + root);
        var entries = new TreeMap<String, String>();
        Path physical = root.toRealPath();
        try (var walk = Files.walk(root)) {
            for (Path file : walk.sorted().toList()) {
                if (file.equals(root)) continue;
                String name = root.relativize(file).toString().replace('\\', '/');
                var attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attributes.isSymbolicLink()) {
                    assertTrue(allowInternalLinks, "Unexpected input symlink: " + file);
                    Path target = file.toRealPath();
                    assertTrue(target.startsWith(physical), "Toolchain symlink escapes its distribution: " + file);
                    entries.put(name, "LINK:" + physical.relativize(target).toString().replace('\\', '/'));
                } else if (attributes.isDirectory()) entries.put(name, "DIRECTORY");
                else {
                    assertTrue(attributes.isRegularFile(), "Unexpected tree input: " + file);
                    entries.put(name, NativeBouncyCastle.hash(file));
                }
            }
        }
        return NativeBouncyCastle.hash(JSON.toJson(entries).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** ZIP timestamps/compression are not classloader inputs; names/order/entry bytes all are retained. */
    static String jarDigest(Path path) throws Exception {
        var entries = new ArrayList<String>();
        var names = new HashSet<String>();
        try (var jar = new JarFile(path.toFile(), false)) {
            var enumeration = jar.entries();
            while (enumeration.hasMoreElements()) {
                var entry = enumeration.nextElement();
                assertTrue(names.add(entry.getName()), "Duplicate JAR entry: " + entry.getName());
                BouncyCastleCheckpoint.safe(Path.of("/jar"), entry.isDirectory()
                        ? entry.getName().replaceFirst("/$", "") : entry.getName());
                try (var input = jar.getInputStream(entry)) {
                    entries.add(entry.getName() + "\t" + (entry.isDirectory() ? "DIRECTORY" : NativeBouncyCastle.hash(input.readAllBytes())));
                }
            }
        }
        return NativeBouncyCastle.hash(JSON.toJson(entries).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static void assertStableAfterDelta(Map<String, String> before, Map<String, String> after,
            List<BouncyCastleCheckpoint.Change> changes) {
        assertEquals(before.keySet(), after.keySet(), "Native input context inventory changed");
        var deleted = new HashSet<String>();
        var added = new HashSet<String>();
        for (var change : changes) {
            if (change.after() == null) deleted.add("@checkout/" + change.path());
            if (change.before() == null && change.path().endsWith(".java")) added.add("@checkout/" + change.path());
        }
        var compiledAdditions = new HashSet<String>();
        before.forEach((key, value) -> {
            if (key.startsWith("compile/") && key.endsWith("/files")) {
                var original = new java.util.TreeSet<>(List.of(JSON.fromJson(value, String[].class)));
                var actual = new java.util.TreeSet<>(List.of(JSON.fromJson(after.get(key), String[].class)));
                var expected = new java.util.TreeSet<>(original);
                expected.removeAll(deleted);
                var newFiles = new java.util.TreeSet<>(actual);
                newFiles.removeAll(original);
                assertTrue(added.containsAll(newFiles), "Unexpected newly compiled source: " + key);
                expected.addAll(newFiles);
                compiledAdditions.addAll(newFiles);
                assertEquals(expected, actual, "Native source selection changed beyond the exact delta: " + key);
                return;
            }
            // Fresh native outputs legitimately reflect the delta. External dependencies,
            // toolchains, vectors, source restoration and all compiler settings remain exact.
            boolean produced = !key.startsWith("external/") && (key.endsWith("/classpath")
                    || key.endsWith("/classes") || key.endsWith("/sourcepath")
                    || key.endsWith("/annotationProcessorPath") || key.matches(".*/path-[0-9]+"));
            if (!produced) assertEquals(value, after.get(key), "Native execution changed context: " + key);
        });
        assertEquals(added, compiledAdditions, "Every newly created Java source must be compiled natively");
    }

    private static void noSymlinkAncestors(Path path) throws IOException {
        Path current = path.getRoot();
        for (Path part : path) {
            current = current.resolve(part);
            BasicFileAttributes attributes;
            try { attributes = Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); }
            catch (NoSuchFileException absent) { return; }
            assertFalse(attributes.isSymbolicLink(), "Symbolic binary ancestor: " + current);
            if (!current.equals(path)) assertTrue(attributes.isDirectory(), "Non-directory binary ancestor: " + current);
        }
    }
}
