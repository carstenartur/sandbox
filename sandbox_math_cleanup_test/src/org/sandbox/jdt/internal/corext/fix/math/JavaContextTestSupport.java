/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import javax.tools.ToolProvider;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.TextEdit;
import org.junit.jupiter.api.io.TempDir;
import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.OptimizationGoal;
import de.regelsuche.sdk.optimization.SafetyProfile;

abstract class JavaContextTestSupport {
    @TempDir Path temporary;
    static MathematicalAnalysis.Analysis analyze(String source) {
        return analyze(source, options());
    }
    static MathematicalAnalysis.Analysis analyze(String source, MathCleanUpOptions options) {
        var ast = JavaEarlyExitGuardFactsTest.parse(source);
        return MathematicalAnalysis.analyze(ast, source, options, null, -1, 0, JavaEarlyExitGuardFactsTest.environment(ast));
    }
    static MathCleanUpOptions options() {
        return new MathCleanUpOptions(true, EnumSet.allOf(NumericKind.class), SafetyProfile.PRESERVE_JAVA,
                OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 1_000_000, 20_000, false, 17, List.of());
    }
    static String changed(String source) {
        return changed(source, null);
    }
    static String changed(String source, String anchor) {
        var analysis = analyze(source);
        assertTrue(analysis.changed(), analysis.diagnostics().toString());
        if (anchor != null) assertTrue(analysis.evidence().stream().anyMatch(e -> e.original().equals(anchor)),
                analysis.evidence().toString());
        var document = new Document(source);
        try {
            var undo = analysis.newEdit().apply(document, TextEdit.CREATE_UNDO);
            String generated = document.get();
            JavaEarlyExitGuardFactsTest.parse(generated);
            undo.apply(document); assertEquals(source, document.get());
            return generated;
        } catch (Exception failure) { throw new AssertionError(failure); }
    }
    void equivalent(String source, String generated) throws Exception {
        try (var before = compile(source); var after = compile(generated)) {
            var original = before.loadClass("Sample").getMethod("run", int.class);
            var optimized = after.loadClass("Sample").getMethod("run", int.class);
            for (int input : new int[]{Integer.MIN_VALUE, -129, -1, 0, 1, 127, 128, Integer.MAX_VALUE})
                assertEquals(original.invoke(null, input), optimized.invoke(null, input), "input=" + input);
        }
    }
    protected URLClassLoader compile(String source) throws Exception {
        Path directory = Files.createTempDirectory(temporary, "compiled");
        Path file = directory.resolve("Sample.java"); Files.writeString(file, source, StandardCharsets.UTF_8);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "17", "-d", directory.toString(), file.toString()));
        return new URLClassLoader(new java.net.URL[]{directory.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
}
