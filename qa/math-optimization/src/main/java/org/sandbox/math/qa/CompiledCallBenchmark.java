/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.openjdk.jmh.annotations.*;

/** Measures complete, independently compiled consumers in isolated class loaders.
 * Source/proof qualification is separate: matching outputs are a measurement
 * prerequisite, never a proof authorizing a cleanup.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 500, timeUnit = TimeUnit.MILLISECONDS)
@Measurement(iterations = 5, time = 500, timeUnit = TimeUnit.MILLISECONDS)
@Fork(value = 2, jvmArgsAppend = {"-Xms128m", "-Xmx512m"})
public class CompiledCallBenchmark {
    @State(Scope.Thread)
    public static class Inputs implements AutoCloseable {
        @Param({""}) public String originalClassPath;
        @Param({""}) public String candidateClassPath;
        @Param({""}) public String bridgeClass;
        @Param({""}) public String inputDirectory;
        @Param({""}) public String originalDigest;
        @Param({""}) public String candidateDigest;
        @Param({""}) public String inputDigest;
        private final List<URLClassLoader> loaders = new ArrayList<>();
        private Function<byte[], byte[]> original, candidate;
        private byte[][] inputs;
        private int cursor;

        @Setup(Level.Trial) public void setup() throws Exception {
            requireCurrent();
            try {
                original = load(originalClassPath); candidate = load(candidateClassPath);
                List<Path> paths;
                try (var files = Files.list(Path.of(inputDirectory))) {
                    paths = files.filter(Files::isRegularFile).sorted().toList();
                }
                if (paths.isEmpty() || paths.size() > 4096) throw new IOException("Supply 1..4096 prepared inputs");
                inputs = new byte[paths.size()][];
                for (int i = 0; i < inputs.length; i++) {
                    inputs[i] = Files.readAllBytes(paths.get(i));
                    if (inputs[i].length > 1_048_576) throw new IOException("Prepared input too large");
                    byte[] left = inputs[i].clone(), right = inputs[i].clone();
                    byte[] expected = original.apply(left), actual = candidate.apply(right);
                    if (expected == null || !Arrays.equals(expected, actual)
                            || !Arrays.equals(left, inputs[i]) || !Arrays.equals(right, inputs[i]))
                        throw new IOException("Complete consumer output differs or mutates a prepared input: " + i);
                }
                requireCurrent();
            } catch (Exception | Error failure) {
                try { close(); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
        }
        @SuppressWarnings("unchecked")
        private Function<byte[], byte[]> load(String classPath) throws Exception {
            String[] elements = classPath.split(java.io.File.pathSeparator);
            URL[] urls = new URL[elements.length];
            for (int i = 0; i < elements.length; i++) urls[i] = Path.of(elements[i]).toUri().toURL();
            var loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader()); loaders.add(loader);
            Object bridge = loader.loadClass(bridgeClass).getConstructor().newInstance();
            if (!(bridge instanceof Function<?, ?>)) throw new IOException("Bridge must implement Function<byte[],byte[]>");
            return (Function<byte[], byte[]>)bridge;
        }
        private void requireCurrent() throws Exception {
            if (!digestClassPath(originalClassPath).equals(originalDigest)
                    || !digestClassPath(candidateClassPath).equals(candidateDigest)
                    || !digestDirectory(Path.of(inputDirectory), false).equals(inputDigest))
                throw new IOException("Compiled consumer or input receipt changed");
        }
        byte[] next() { return inputs[(cursor++ & Integer.MAX_VALUE) % inputs.length]; }
        @TearDown(Level.Trial) public void tearDown() throws Exception {
            try { requireCurrent(); } finally { close(); }
        }
        @Override public void close() throws IOException {
            IOException failure = null;
            for (var loader : loaders) try { loader.close(); }
            catch (IOException exception) { if (failure == null) failure = exception; else failure.addSuppressed(exception); }
            loaders.clear(); if (failure != null) throw failure;
        }
    }
    @Benchmark public byte[] original(Inputs inputs) { return inputs.original.apply(inputs.next()); }
    @Benchmark public byte[] candidate(Inputs inputs) { return inputs.candidate.apply(inputs.next()); }

    static String digestClassPath(String classPath) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        for (String entry : classPath.split(java.io.File.pathSeparator)) {
            if (entry.isBlank()) throw new IOException("Empty classpath component");
            Path path = Path.of(entry).toAbsolutePath().normalize();
            add(digest, path.toString().getBytes(StandardCharsets.UTF_8));
            add(digest, Files.isDirectory(path) ? digestDirectory(path, true).getBytes(StandardCharsets.US_ASCII) : Files.readAllBytes(path));
        }
        return HexFormat.of().formatHex(digest.digest());
    }
    static String digestDirectory(Path directory, boolean classesOnly) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var files = Files.walk(directory)) {
            var entries = files.filter(Files::isRegularFile).filter(path -> !classesOnly || path.toString().endsWith(".class")).sorted().toList();
            if (entries.isEmpty()) throw new IOException("Empty fixture directory: " + directory);
            for (Path path : entries) {
                add(digest, directory.relativize(path).toString().getBytes(StandardCharsets.UTF_8));
                add(digest, Files.readAllBytes(path));
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
    private static void add(MessageDigest digest, byte[] bytes) {
        for (int shift = 24; shift >= 0; shift -= 8) digest.update((byte)(bytes.length >>> shift));
        digest.update(bytes);
    }
}
