package org.sandbox.quality;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.w3c.dom.Element;

/** Exact source inputs recorded by the native Maven and PDE compilers. */
final class CompilerInputs {
    private static final Pattern PARSED_SOURCE = Pattern.compile(
            "^\\[parsing started (?:SimpleFileObject|RegularFileObject|PathFileObject)\\[(.+\\.java)\\]\\]$");
    private static final Pattern GENERATED_SOURCE = Pattern.compile(
            "^\\[parsing started DirectoryFileObject\\[(.+):([^:\\r\\n]+\\.java)\\]\\]$");

    private CompilerInputs() { }

    static Set<Path> read(Path root, Path target) throws IOException {
        Set<Path> inputs = new HashSet<>();
        Path status = target.resolve("maven-status/maven-compiler-plugin");
        if (Files.isDirectory(status)) {
            try (var paths = Files.walk(status)) {
                for (Path list : paths.filter(path -> path.endsWith("inputFiles.lst")).toList()) {
                    for (String input : Files.readAllLines(list, StandardCharsets.UTF_8)) {
                        if (!input.isBlank()) {
                            inputs.add(source(root, input));
                        }
                    }
                }
            }
        }
        for (String scope : List.of("main", "test")) {
            Path log = target.resolve("quality-javac-" + scope + ".log");
            if (Files.isRegularFile(log)) {
                for (String line : Files.readAllLines(log, StandardCharsets.UTF_8)) {
                    Matcher parsed = PARSED_SOURCE.matcher(line);
                    Matcher generated = GENERATED_SOURCE.matcher(line);
                    if (parsed.matches()) {
                        inputs.add(source(root, parsed.group(1)));
                    } else if (generated.matches()) {
                        inputs.add(source(root, Path.of(generated.group(1)).resolve(generated.group(2)).toString()));
                    } else if (line.startsWith("[parsing started ")) {
                        throw new IOException("Unrecognized javac source evidence: " + line);
                    }
                }
            }
            Path ecj = target.resolve("quality-ecj-" + scope);
            if (Files.isDirectory(ecj)) {
                try (var paths = Files.walk(ecj)) {
                    for (Path xml : paths.filter(path -> path.toString().endsWith(".xml")).toList()) {
                        Element compiler = ReportXml.read(xml).getDocumentElement();
                        for (Element sources : ReportXml.elements(compiler, "sources")) {
                            for (Element input : ReportXml.elements(sources, "source")) {
                                inputs.add(source(root, input.getAttribute("path")));
                            }
                        }
                    }
                }
            }
        }
        return inputs;
    }

    static Path source(Path root, String name) throws IOException {
        if (name.isBlank()) {
            throw new IOException("Missing source path in quality evidence for " + root);
        }
        Path path = Path.of(name).toRealPath();
        if (!path.startsWith(root) || !Files.isRegularFile(path)) {
            throw new IOException("Quality source does not belong to the repository: " + path);
        }
        return path;
    }
}
