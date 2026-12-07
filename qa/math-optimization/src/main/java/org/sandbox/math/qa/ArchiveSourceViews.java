/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarFile;
import org.sandbox.jdt.internal.corext.fix.math.MathematicalAnalysis.SourceEnvironment;

/** Builds unambiguous binding views while retaining the original archive paths for reporting. */
final class ArchiveSourceViews {
    private static final long MAX_VIEW_BYTES = 512_000_000L;
    private static final int MAX_CLASS_BYTES = 8_000_000;
    private static final int MAX_VIEW_FILES = 400_000;

    record View(Path sourceRoot, List<String> classpath) {
        SourceEnvironment environment(String unitName, Map<String, String> compilerOptions) {
            return new SourceEnvironment(unitName, classpath, List.of(sourceRoot.toString()), List.of("UTF-8"), compilerOptions);
        }
    }

    private final Path viewRoot;
    private final Map<Integer, View> views = new HashMap<>();
    private final Map<String, String> hashes = new HashMap<>();
    private long bytes;

    ArchiveSourceViews(Path viewRoot, Path sourceRoot, Path binary, List<String> entries,
            List<String> selected, Map<String, String> sourceHashes) throws IOException, InterruptedException {
        this.viewRoot = viewRoot;
        views.put(0, new View(sourceRoot, List.of(binary.toString())));
        var releases = new TreeSet<Integer>();
        for (String name : selected) {
            int release = CorpusFiles.LayerEntry.of(name).release();
            if (release > Runtime.version().feature() || release > 25)
                throw new IOException("Unsupported archive release for " + name);
            if (release > 0) releases.add(release);
        }
        if (releases.isEmpty()) return;

        Files.createDirectory(viewRoot);
        var sources = new TreeMap<Integer, Map<String, String>>();
        for (String name : entries) {
            var entry = CorpusFiles.LayerEntry.of(name);
            sources.computeIfAbsent(entry.release(), ignored -> new TreeMap<>()).put(entry.unitName(), name);
        }
        var binaries = extractBinaryLayers(binary, releases.getLast());
        for (int release : releases) {
            var visibleBinaryLayers = binaries.headMap(release, true);
            Path root = Files.createDirectories(viewRoot.resolve("sources").resolve(Integer.toString(release)));
            var visibleSources = new TreeMap<String, String>();
            for (var layer : sources.headMap(release, true).values()) visibleSources.putAll(layer);
            for (var source : visibleSources.entrySet()) {
                String name = source.getValue();
                Path input = sourceRoot.resolve(CorpusFiles.relative(name));
                Path target = root.resolve(CorpusFiles.relative(source.getKey()));
                String className = source.getKey().substring(0, source.getKey().length() - ".java".length()) + ".class";
                int sourceRelease = CorpusFiles.LayerEntry.of(name).release();
                if (visibleBinaryLayers.tailMap(sourceRelease, false).values().stream()
                        .anyMatch(layer -> Files.isRegularFile(layer.resolve(className)))) continue;
                record(target, Files.size(input), sourceHashes.get(input.toString()));
                try {
                    Files.createLink(target, input);
                } catch (IOException | UnsupportedOperationException unavailable) {
                    Files.copy(input, target);
                }
            }
            var classpath = new ArrayList<String>();
            visibleBinaryLayers.descendingMap().values().forEach(path -> classpath.add(path.toString()));
            classpath.add(binary.toString());
            views.put(release, new View(root, List.copyOf(classpath)));
        }
    }

    private NavigableMap<Integer, Path> extractBinaryLayers(Path binary, int lastRelease) throws IOException, InterruptedException {
        var layers = new TreeMap<Integer, Path>();
        try (var jar = new JarFile(binary.toFile())) {
            if (!jar.isMultiRelease()) return layers;
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var member = entries.nextElement();
                String path = member.getName();
                if (member.isDirectory() || !path.startsWith(CorpusFiles.VERSION_PREFIX) || !path.endsWith(".class")) continue;
                CorpusFiles.safePath(path);
                var entry = CorpusFiles.LayerEntry.of(path);
                if (entry.release() > lastRelease || entry.unitName().equals("module-info.class")) continue;
                Path root = viewRoot.resolve("classes").resolve(Integer.toString(entry.release()));
                layers.putIfAbsent(entry.release(), root);
                Path target = root.resolve(CorpusFiles.safePath(entry.unitName()));
                byte[] content;
                try (var stream = jar.getInputStream(member)) { content = stream.readNBytes(MAX_CLASS_BYTES + 1); }
                if (content.length > MAX_CLASS_BYTES) throw new IOException("Versioned class exceeds size bound: " + path);
                record(target, content.length, ProjectMathScan.hash(content));
                Files.write(target, content);
            }
        }
        return layers;
    }

    private void record(Path path, long size, String hash) throws IOException, InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Archive view creation cancelled");
        bytes += size;
        if (bytes > MAX_VIEW_BYTES || hashes.size() >= MAX_VIEW_FILES) throw new IOException("Archive view size limit");
        if (hashes.putIfAbsent(path.toString(), hash) != null) throw new IOException("Duplicate view entry: " + path);
        Files.createDirectories(path.getParent());
    }

    View at(int release) { return views.get(release); }

    String sourceHash(String identity, Map<String, String> sourceHashes) {
        return sourceHashes.getOrDefault(identity, hashes.get(identity));
    }

    void verify() throws IOException {
        if (views.size() > 1) ProjectMathScan.verifySourceSnapshot(viewRoot, hashes);
    }
}
