/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.ui.fix;

import static org.junit.jupiter.api.Assertions.*;
import static org.sandbox.jdt.ui.tests.quickfix.rules.CompilerDiagnosticAssertions.performAndCheck;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.core.resources.ProjectScope;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jdt.core.IClasspathEntry;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.refactoring.CompilationUnitChange;
import org.eclipse.jdt.internal.corext.fix.CleanUpConstants;
import org.eclipse.jdt.internal.ui.JavaPlugin;
import org.eclipse.jdt.internal.ui.preferences.cleanup.CleanUpProfileVersioner;
import org.eclipse.jdt.internal.ui.text.correction.AssistContext;
import org.eclipse.jdt.launching.JavaRuntime;
import org.eclipse.jdt.ui.JavaUI;
import org.eclipse.jdt.ui.text.java.IProblemLocation;
import org.eclipse.jdt.ui.text.java.correction.ChangeCorrectionProposal;
import org.junit.jupiter.api.Test;
import org.sandbox.jdt.internal.corext.fix.math.MathCleanUpOptions;

class MathematicalScratchAssistTest {
    @Test void nativeQuickAssistPreviewsAppliesAndUndoesOnePrivateWorkspace() throws Exception {
        var monitor = new NullProgressMonitor();
        var project = ResourcesPlugin.getWorkspace().getRoot().getProject("ScratchAssist-" + UUID.randomUUID());
        try {
            project.create(monitor); project.open(monitor);
            var description = project.getDescription(); description.setNatureIds(new String[] { JavaCore.NATURE_ID });
            project.setDescription(description, monitor);
            var src = project.getFolder("src"); src.create(true, true, monitor);
            var bin = project.getFolder("bin"); bin.create(true, true, monitor);
            var java = JavaCore.create(project);
            java.setRawClasspath(new IClasspathEntry[] {JavaCore.newSourceEntry(src.getFullPath()),
                JavaRuntime.getDefaultJREContainerEntry()}, bin.getFullPath(), monitor);
            var compiler = java.getOptions(false); JavaCore.setComplianceOptions("17", compiler); java.setOptions(compiler);
            var pkg = java.getPackageFragmentRoot(src).createPackageFragment("example", true, monitor);
            String source = """
                package example;
                public class Scratch {
                    public static long run(int n, long value) {
                        long[] output = new long[1]; walk(n, value, output); return output[0];
                    }
                    private static void walk(int n, long value, long[] output) {
                        if (n < 2) { leaf(value, output); return; }
                        walk(n / 2, value, output); walk(n - n / 2, value + 1, output);
                    }
                    private static void leaf(long value, long[] output) {
                        long[] table = new long[2]; kernel(table, value, output);
                    }
                    private static void kernel(long[] table, long value, long[] output) {
                        table[1] = value; output[0] ^= table[(int)value & 1];
                    }
                    public static long runLater(int n, long value) {
                        long[] output = new long[1]; walkLater(n, value, output); return output[0];
                    }
                    private static void walkLater(int n, long value, long[] output) {
                        if (n < 2) { bottomLater(value, output); return; }
                        walkLater(n / 2, value, output); walkLater(n - n / 2, value + 7, output);
                    }
                    private static void bottomLater(long value, long[] output) {
                        long[] table = new long[2]; kernel(table, value, output);
                    }
                }
                """;
            var unit = pkg.createCompilationUnit("Scratch.java", source, true, monitor);
            var options = new HashMap<>(MathCleanUpOptions.defaults(17).toMap());
            options.put(MathCleanUpOptions.CLEANUP, "true"); options.put(MathCleanUpOptions.MATHEMATICAL_OPT_IN, "true");
            options.put(MathCleanUpOptions.KINDS, "LONG"); options.put(MathCleanUpOptions.TIMEOUT_SECONDS, "30");
            options.put(MathCleanUpOptions.WORK_BUDGET, "800000"); options.put(MathCleanUpOptions.MAX_STATES, "20000");
            var parser = ASTParser.newParser(AST.getJLSLatest()); parser.setSource(unit); parser.setResolveBindings(true);
            var ast = (CompilationUnit) parser.createAST(monitor);
            int selection = source.lastIndexOf("long[] table =");
            String untouched = source.substring(source.indexOf("public static long run"), source.indexOf("public static long runLater"));
            for (String pattern : List.of("**/Scratch.java", "**/example/**")) {
                var excluded = new HashMap<>(options); excluded.put(MathCleanUpOptions.EXCLUSIONS, pattern);
                var result = MathematicalStructuralDiscovery.discover(ast, source, unit,
                    MathCleanUpOptions.parse(excluded, 17), selection, 20, monitor);
                assertTrue(result.change().isEmpty()); assertTrue(result.diagnostic().startsWith("EXCLUDED_FILE:"));
                assertEquals(source, unit.getSource());
            }
            options.put(MathCleanUpOptions.EXCLUSIONS, "**/unrelated/**");
            var preferences = new ProjectScope(project).getNode(JavaUI.ID_PLUGIN);
            Map<String, String> values = new HashMap<>(JavaPlugin.getDefault().getCleanUpRegistry()
                .getDefaultOptions(CleanUpConstants.DEFAULT_CLEAN_UP_OPTIONS).getMap());
            values.replaceAll((key, value) -> "true".equals(value) ? "false" : value);
            values.putAll(options); values.forEach(preferences::put);
            preferences.put(CleanUpConstants.CLEANUP_PROFILE, "_ScratchAssist");
            preferences.putInt(CleanUpConstants.CLEANUP_SETTINGS_VERSION_KEY, new CleanUpProfileVersioner().getCurrentVersion());
            preferences.flush();
            var whole = MathematicalStructuralDiscovery.discover(ast, source, unit, MathCleanUpOptions.parse(options, 17), -1, 0, monitor)
                .change().orElseThrow();
            var wholePreview = assertInstanceOf(CompilationUnitChange.class, whole.getChildren()[0]);
            assertTrue(wholePreview.getPreviewContent(monitor).contains("walk(n, value, output, scratch)"));
            whole.dispose();
            var assist = new MathematicalQuickAssist();
            var context = new AssistContext(unit, selection, 20);
            var pending = MathematicalQuickAssist.class.getDeclaredField("pending"); pending.setAccessible(true);
            var cache = MathematicalQuickAssist.class.getDeclaredField("cache"); cache.setAccessible(true);
            Job worker;
            synchronized (cache.get(assist)) {
                assertEquals(0, assist.getAssists(context, new IProblemLocation[0]).length);
                worker = (Job) ((Map<?, ?>) pending.get(assist)).values().iterator().next();
            }
            worker.join(); assertTrue(worker.getResult().isOK(), worker.getResult()::toString);
            var proposal = Arrays.stream(assist.getAssists(context, new IProblemLocation[0]))
                .filter(item -> item.getDisplayString().contains("scratch workspace")).findFirst().orElseThrow();
            MathematicalAnalysisJob.cancelAllAndWait(Duration.ofSeconds(30));
            var change = ((ChangeCorrectionProposal) proposal).getChange();
            assertInstanceOf(MathematicalStructuralChange.class, change);
            change.initializeValidationData(monitor);
            preferences.put(MathCleanUpOptions.EXCLUSIONS, "**/Scratch.java");
            assertTrue(change.isValid(monitor).hasFatalError());
            preferences.put(MathCleanUpOptions.EXCLUSIONS, "**/unrelated/**");
            preferences.put(MathCleanUpOptions.MATHEMATICAL_OPT_IN, "false");
            assertTrue(change.isValid(monitor).hasFatalError());
            preferences.put(MathCleanUpOptions.MATHEMATICAL_OPT_IN, "true");
            var undo = performAndCheck(change, monitor, unit);
            assertTrue(unit.getSource().contains("long[] scratch = new long[2]"));
            assertTrue(unit.getSource().contains(untouched));
            assertTrue(unit.getSource().contains("walkLater(n, value, output, scratch)"));
            undo.initializeValidationData(monitor);
            var redo = performAndCheck(undo, monitor, unit);
            assertEquals(source, unit.getSource());
            preferences.put(MathCleanUpOptions.MATHEMATICAL_OPT_IN, "false");
            assertTrue(redo.isValid(monitor).hasFatalError());
            redo.dispose(); undo.dispose(); change.dispose();
        } finally {
            MathematicalAnalysisJob.cancelAllAndWait(Duration.ofSeconds(30));
            if (project.exists()) project.delete(true, true, monitor);
        }
    }
}
