/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.ToolProvider;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.triggerpattern.test.policy.PinnedGitRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.sandbox.math.qa.ReedSolomonRegionSemantics.Reduction;

/** Run the existing source scanner on the upstream inventory without supplying a target. */
@EnabledIfSystemProperty(named = "sandbox.math.backblaze", matches = "true")
class ReedSolomonCodingLoopsTest {
    private static final String REMOTE = "https://github.com/Backblaze/JavaReedSolomon.git";
    private static final String PIN = "d3c481dc69471e0c47ff6f67f33d53bde941675e";
    private static final String PACKAGE = "com.backblaze.erasure.";
    @TempDir Path temporary;

    @Test void scansEveryRegisteredLoopAndComparesOrdinaryApplyToTheUpstreamEncoder() throws Exception {
        URI remote = URI.create(REMOTE);
        String mirror = System.getProperty("sandbox.math.backblaze.mirror");
        if (mirror != null) {
            Path directory = Path.of(mirror).toRealPath();
            try (var git = Git.open(directory.toFile())) {
                assertEquals(REMOTE, git.getRepository().getConfig().getString("remote", "origin", "url"));
            }
            remote = directory.toUri();
        }
        try (var checkout = PinnedGitRepository.cloneAtCommit(temporary.resolve("upstream"), remote,
                "refs/heads/master", PIN)) {
            assertEquals(PIN, checkout.headCommit());
            Path source = checkout.directory().resolve("src/main/java");
            Path original = compile(source, temporary.resolve("original"), temporary.resolve("empty-overlay"));
            Path output = Files.createDirectory(Path.of(System.getProperty("sandbox.math.backblaze.output",
                    temporary.resolve("reports").toString())));
            Path binaryJar = archive(original, output.resolve("binary.jar"));
            Path sourceJar = archive(source, output.resolve("sources.jar"));
            try (var loader = loader(original)) {
                var loops = implementations(loader);
                var names = Arrays.stream(loops).map(loop -> loop.getClass().getName()).sorted().toList();
                assertEquals(12, names.stream().distinct().count());
                var codec = loader.loadClass(PACKAGE + "ReedSolomon");
                var reference = codec.getMethod("create", int.class, int.class).invoke(null, 4, 2);
                var expected = exercise(reference);
                for (var loop : loops) assertTrue(Arrays.deepEquals(expected, exercise(encoder(loader, loop))));
                Map<Map<String, String>, Path> candidateOverlays = new LinkedHashMap<>();
                boolean interchange = Boolean.getBoolean("sandbox.math.backblaze.loopOrderCandidate");
                for (String profile : List.of("bc-strict", "bc-mathematical")) {
                    Path scan = output.resolve(profile);
                    var result = scan(binaryJar, sourceJar, source, profile, scan, names);
                    if (!result.changed().isEmpty()) candidateOverlays.putIfAbsent(result.changed(), scan);
                    Path classes = compile(source, temporary.resolve(profile), scan.resolve("generated"));
                    if (interchange) checkSecondApply(source, classes, scan, names);
                    try (var generated = loader(classes)) {
                        for (var loop : implementations(generated)) {
                            Object counterpart = loader.loadClass(loop.getClass().getName()).getConstructor().newInstance();
                            ReedSolomonRegionSemantics.compare(counterpart, loop);
                            var reduction = result.reductions().get(loop.getClass().getName());
                            if (reduction != null) {
                                ReedSolomonRegionSemantics.checkTypedReduction(counterpart, loop, reduction);
                                if (interchange && result.changed().containsKey(loop.getClass().getSimpleName()))
                                    ReedSolomonRegionSemantics.checkInterchanged(counterpart, loop);
                            }
                            assertTrue(Arrays.deepEquals(expected, exercise(encoder(generated, loop))),
                                    loop.getClass().getName());
                        }
                    }
                }
                if (interchange) {
                    assertEquals(1, candidateOverlays.size(), "Both profiles must emit the same Java sources");
                    var candidate = candidateOverlays.entrySet().iterator().next();
                    Path probe = temporary.resolve("guard-probe");
                    ReedSolomonRegionSemantics.instrumentBranches(source, candidate.getValue().resolve("generated"),
                            candidate.getKey().keySet(), probe);
                    try (var instrumented = loader(compile(source, temporary.resolve("guard-probe-classes"), probe))) {
                        for (var loop : implementations(instrumented)) {
                            if (candidate.getKey().containsKey(loop.getClass().getSimpleName())) {
                                ReedSolomonRegionSemantics.checkBranchSelection(loop);
                            }
                        }
                    }
                }
                if (Boolean.getBoolean("sandbox.math.backblaze.appliedTiming")) {
                    assertFalse(candidateOverlays.isEmpty(), "Paired timing requires a changed ordinary Apply source");
                    for (var entry : candidateOverlays.entrySet()) {
                        Path scan = entry.getValue();
                        String profile = scan.getFileName().toString();
                        ReedSolomonEncodingTiming.measure(source, scan.resolve("generated"), entry.getKey().keySet(),
                                temporary.resolve(profile + "-timing-classes"), scan.resolve("timing"), interchange);
                    }
                }
                if (Boolean.getBoolean("sandbox.math.backblaze.timing")) {
                    ReedSolomonEncodingTiming.measure(source, temporary.resolve("timing-classes"), output.resolve("timing"));
                }
            }
        }
    }

    private record Scan(Map<String, Reduction> reductions, Map<String, String> changed) {}

    private static Scan scan(Path binary, Path source, Path sourceRoot, String profile,
            Path output, List<String> names) throws Exception {
        Path profileFile = Path.of("qa/math-optimization/profiles", profile + ".properties");
        boolean prefixCandidate = Boolean.getBoolean("sandbox.math.backblaze.prefixCandidate");
        boolean interchange = Boolean.getBoolean("sandbox.math.backblaze.loopOrderCandidate");
        if (prefixCandidate || interchange) {
            assertFalse(prefixCandidate && interchange, "Qualify one rewrite at a time");
            String baseProfile = Files.readString(profileFile);
            String candidate = interchange ? "tableLoopInterchange" : "orderedInputPrefix";
            profileFile = output.resolveSibling(profile + "-" + candidate + ".properties");
            Files.writeString(profileFile, baseProfile + "\ncleanup.mathematics." + candidate + "=true\n");
        }
        var args = new ArrayList<>(List.of(binary.toString(), source.toString(),
                profileFile.toString(), output.toString(),
                CorpusFiles.sha256(source), "17", "--tasks"));
        var entries = names.stream().map(name -> name.replace('.', '/') + ".java").toList();
        args.addAll(entries);
        ProjectMathScan.main(args.toArray(String[]::new));
        var report = new ObjectMapper().readTree(output.resolve("review.json").toFile());
        assertEquals("COMPLETED", report.required("status").asText());
        assertEquals(entries.size(), report.required("parsedFiles").asInt());
        assertEquals(0, report.required("parseErrorFiles").asInt());
        List<String> seen = new ArrayList<>();
        Map<String, Reduction> reductions = new HashMap<>();
        Map<String, String> changed = new HashMap<>();
        for (var row : report.required("files")) {
            assertEquals("ANALYZED", row.required("status").asText());
            String path = row.required("path").asText();
            String name = path.substring(0, path.length() - ".java".length()).replace('/', '.');
            int accepted = row.required("acceptedRegions").asInt();
            assertEquals(interchange ? 2 * accepted : accepted, row.required("textEdits").asInt(), path);
            if (accepted > 0) {
                String after = CorpusFiles.sha256(output.resolve("generated").resolve(path));
                assertEquals(row.required("afterSha256").asText(), after);
                assertFalse(after.equals(CorpusFiles.sha256(sourceRoot.resolve(path))));
                changed.put(name.substring(name.lastIndexOf('.') + 1), after);
            }
            ReedSolomonRegionSemantics.readReduction(row, sourceRoot.resolve(path)).ifPresent(
                    reduction -> reductions.put(name, reduction));
            seen.add(path);
        }
        assertEquals(entries, seen);
        assertEquals(6, reductions.size());
        assertEquals(changed.size(), report.required("acceptedRegions").asInt());
        assertEquals((interchange ? 2 : 1) * changed.size(), report.required("textEdits").asInt());
        assertEquals(interchange ? 4 : prefixCandidate ? 2 : 0, changed.size());
        if (interchange) {
            assertEquals(Set.of("ByteOutputInputTableCodingLoop", "OutputByteInputTableCodingLoop",
                    "ByteInputOutputTableCodingLoop", "OutputInputByteTableCodingLoop"), changed.keySet());
        }
        if (prefixCandidate || interchange) {
            Path measured = Path.of("qa/math-optimization/results/backblaze-coding-loops/complete-region",
                    interchange ? "interchange-kernel" : "prefix", "sources.tsv");
            var hashes = Files.readAllLines(measured);
            assertEquals(changed.size() + 1, hashes.size());
            for (String line : hashes.subList(1, hashes.size())) {
                String[] columns = line.split("\t");
                Path path = Path.of("src/main/java").relativize(Path.of(columns[0]));
                assertEquals(columns[1], CorpusFiles.sha256(sourceRoot.resolve(path)), "upstream " + path);
                assertEquals(columns[2], CorpusFiles.sha256(output.resolve("generated").resolve(path)), "Apply " + path);
                String file = path.getFileName().toString();
                assertEquals(columns[2], changed.get(file.substring(0, file.length() - ".java".length())), file);
            }
        }
        return new Scan(Map.copyOf(reductions), Map.copyOf(changed));
    }

    private static void checkSecondApply(Path sources, Path classes, Path scan, List<String> names) throws Exception {
        var binary = archive(classes, scan.resolve("applied.jar"));
        var archive = archive(sources, scan.resolve("applied-sources.jar"), scan.resolve("generated"));
        var out = scan.resolve("second-apply");
        var profile = scan.resolveSibling(scan.getFileName() + "-tableLoopInterchange.properties");
        var args = new ArrayList<>(List.of(binary.toString(), archive.toString(), profile.toString(), out.toString(),
                CorpusFiles.sha256(archive), "17"));
        names.forEach(n -> args.add(n.replace('.', '/') + ".java"));
        ProjectMathScan.main(args.toArray(String[]::new));
        var report = new ObjectMapper().readTree(out.resolve("review.json").toFile());
        assertEquals("COMPLETED", report.required("status").asText());
        assertEquals(names.size(), report.required("parsedFiles").asInt());
        assertEquals(0, report.required("acceptedRegions").asInt(), "Retained fallbacks must remain stable");
    }

    private static Path compile(Path sources, Path classes, Path overlay) throws IOException {
        Files.createDirectory(classes);
        var args = new ArrayList<>(List.of("--release", "17", "-encoding", "UTF-8", "-d", classes.toString()));
        try (var stream = Files.walk(sources)) {
            for (var source : stream.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
                var replacement = overlay.resolve(sources.relativize(source));
                args.add((Files.exists(replacement) ? replacement : source).toString());
            }
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new)));
        return classes;
    }

    private static Path archive(Path root, Path target) throws IOException {
        return archive(root, target, root);
    }

    private static Path archive(Path root, Path target, Path overlay) throws IOException {
        try (var jar = new JarOutputStream(Files.newOutputStream(target)); var stream = Files.walk(root)) {
            for (var path : stream.filter(Files::isRegularFile).sorted().toList()) {
                var entry = new JarEntry(root.relativize(path).toString().replace(java.io.File.separatorChar, '/'));
                entry.setTimeLocal(java.time.LocalDateTime.of(2000, 1, 1, 0, 0));
                jar.putNextEntry(entry);
                var appliedPath = overlay.resolve(root.relativize(path));
                Files.copy(Files.isRegularFile(appliedPath) ? appliedPath : path, jar);
                jar.closeEntry();
            }
        }
        return target;
    }

    private static URLClassLoader loader(Path classes) throws IOException {
        return new URLClassLoader(new URL[]{classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    private static Object[] implementations(URLClassLoader loader) throws ReflectiveOperationException {
        return (Object[]) loader.loadClass(PACKAGE + "CodingLoop").getField("ALL_CODING_LOOPS").get(null);
    }

    private static Object encoder(URLClassLoader loader, Object loop) throws ReflectiveOperationException {
        return loader.loadClass(PACKAGE + "ReedSolomon").getConstructor(int.class, int.class,
                loader.loadClass(PACKAGE + "CodingLoop")).newInstance(4, 2, loop);
    }

    private static byte[][] exercise(Object codec) throws ReflectiveOperationException {
        var shards = new byte[6][75];
        var random = new Random(727L);
        for (var shard : shards) random.nextBytes(shard);
        var verify = codec.getClass().getMethod("isParityCorrect", byte[][].class, int.class, int.class);
        codec.getClass().getMethod("encodeParity", byte[][].class, int.class, int.class)
                .invoke(codec, shards, 3, 67);
        assertTrue((boolean) verify.invoke(codec, shards, 3, 67));
        shards[4][19] ^= 1;
        assertFalse((boolean) verify.invoke(codec, shards, 3, 67));
        shards[4][19] ^= 1;
        return shards;
    }
}
