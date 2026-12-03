/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import com.sun.source.util.JavacTask;

/** Checks platform APIs and named modules where standalone JDT cannot model the compilation environment. */
final class ArchiveCompilerCheck {
    private ArchiveCompilerCheck() { }

    record Result(List<String> errors, List<Map<String, Object>> warnings) { }

    static Result module(Path sourceRoot, Path binary, String moduleName, int targetJava) throws IOException {
        return check(sourceRoot, List.of(), targetJava, List.of("--patch-module", moduleName + "=" + binary),
                files -> files.getJavaFileObjectsFromPaths(List.of(sourceRoot.resolve("module-info.java"))));
    }

    static Result source(ArchiveSourceViews.View view, String unitName, String source, int targetJava) throws IOException {
        var unit = new SimpleJavaFileObject(view.sourceRoot().resolve(unitName).toUri(), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        return check(view.sourceRoot(), view.classpath().stream().map(Path::of).toList(), targetJava, List.of(),
                files -> List.of(unit));
    }

    private static Result check(Path sourceRoot, List<Path> classpath, int targetJava, List<String> contextOptions,
            Function<StandardJavaFileManager, Iterable<? extends JavaFileObject>> source) throws IOException {
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IOException("A JDK compiler is required to validate archive releases");
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var files = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            files.setLocationFromPaths(StandardLocation.CLASS_PATH, classpath);
            files.setLocationFromPaths(StandardLocation.SOURCE_PATH, List.of(sourceRoot));
            var options = new ArrayList<>(List.of("--release", Integer.toString(targetJava), "-proc:none", "-Xlint:all"));
            // Resolve peers from the same source view as JDT, independent of extraction and JAR timestamps.
            if (contextOptions.isEmpty()) options.add("-Xprefer:source");
            options.addAll(contextOptions);
            var compilerFiles = contextOptions.isEmpty() ? new ForwardingJavaFileManager<>(files) {
                @Override
                public JavaFileObject getJavaFileForInput(Location location, String className, JavaFileObject.Kind kind) throws IOException {
                    // The selected descriptor is checked in the named module. Ordinary overlay units use the classpath.
                    if (location == StandardLocation.SOURCE_PATH && className.equals("module-info")) return null;
                    return super.getJavaFileForInput(location, className, kind);
                }
            } : files;
            ((JavacTask) compiler.getTask(null, compilerFiles, diagnostics, options, null, source.apply(files))).analyze();
        }
        var errors = new ArrayList<String>();
        var warnings = new ArrayList<Map<String, Object>>();
        for (var diagnostic : diagnostics.getDiagnostics()) {
            String message = diagnostic.getMessage(Locale.ROOT);
            if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                errors.add(diagnostic.getLineNumber() + ": " + message);
            } else if (diagnostic.getKind() == Diagnostic.Kind.WARNING || diagnostic.getKind() == Diagnostic.Kind.MANDATORY_WARNING) {
                Map<String, Object> row = new TreeMap<>();
                row.put("id", diagnostic.getCode());
                row.put("start", diagnostic.getStartPosition());
                row.put("end", diagnostic.getEndPosition());
                row.put("line", diagnostic.getLineNumber());
                row.put("message", message);
                warnings.add(row);
            }
        }
        return new Result(List.copyOf(errors), List.copyOf(warnings));
    }
}
