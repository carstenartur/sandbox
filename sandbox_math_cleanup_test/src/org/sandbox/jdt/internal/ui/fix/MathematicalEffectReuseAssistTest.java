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
import org.sandbox.jdt.internal.corext.fix.math.JavaEffectPreservingReuse;
import org.sandbox.jdt.internal.corext.fix.math.MathCleanUpOptions;

class MathematicalEffectReuseAssistTest {
    @Test void nativeEffectProposalUsesSelectionProfileFreshnessAndAtomicPreviewApplyUndo() throws Exception {
        var monitor = new NullProgressMonitor();
        var project = ResourcesPlugin.getWorkspace().getRoot().getProject("EffectReuseAssist-" + UUID.randomUUID());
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
                public class CheckedBytes {
                    public static int checks;
                    private static void policy() { checks++; }
                    private static byte[] calculate(byte[] input) {
                        byte[] result = new byte[8]; policy();
                        for (int i = 0; i < input.length; i++) result[i & 7] = (byte)(result[i & 7] * 31 + input[i]);
                        return result;
                    }
                    public static int run(int seed) {
                        byte[] input = new byte[32];
                        for (int i = 0; i < input.length; i++) input[i] = (byte)(i ^ seed);
                        byte[] first = calculate(input);
                        int before = first[0];
                        byte[] second = calculate(input);
                        first[0] = 99;
                        return (second[0] << 16) ^ before ^ checks;
                    }
                    public static int runLater(int seed) {
                        byte[] input = new byte[17];
                        for (int i = 0; i < input.length; i++) input[i] = (byte)(i ^ seed);
                        byte[] first = calculate(input);
                        int before = first[0];
                        byte[] second = calculate(input);
                        first[0] = 99;
                        return (second[0] << 16) ^ before ^ checks;
                    }
                }
                """;
            var unit = pkg.createCompilationUnit("CheckedBytes.java", source, true, monitor);
            var options = new HashMap<>(MathCleanUpOptions.defaults(17).toMap());
            options.put(MathCleanUpOptions.CLEANUP, "true"); options.put(MathCleanUpOptions.MATHEMATICAL_OPT_IN, "true");
            options.put(MathCleanUpOptions.KINDS, "BYTE,INT"); options.put(MathCleanUpOptions.TIMEOUT_SECONDS, "30");
            options.put(MathCleanUpOptions.WORK_BUDGET, "2000000"); options.put(MathCleanUpOptions.MAX_STATES, "20000");
            var parser = ASTParser.newParser(AST.getJLSLatest()); parser.setSource(unit); parser.setResolveBindings(true);
            var ast = (CompilationUnit) parser.createAST(monitor);
            int selection = source.lastIndexOf("byte[] second");
            String untouched = source.substring(source.indexOf("public static int run"), source.indexOf("public static int runLater"));
            for (String pattern : List.of("**/CheckedBytes.java", "**/example/**")) {
                var excluded = new HashMap<>(options); excluded.put(MathCleanUpOptions.EXCLUSIONS, pattern);
                var result = MathematicalStructuralDiscovery.discover(ast, source, unit,
                    MathCleanUpOptions.parse(excluded, 17), selection, 1, monitor);
                assertTrue(result.change().isEmpty()); assertTrue(result.diagnostic().startsWith("EXCLUDED_FILE:"));
                assertEquals(source, unit.getSource());
            }
            options.put(MathCleanUpOptions.EXCLUSIONS, "**/unrelated/**");
            assertTrue(MathematicalStructuralDiscovery.discover(ast, source, unit, MathCleanUpOptions.parse(options, 17),
                source.indexOf("void policy"), 1, monitor).change().isEmpty());
            for (var entry : Map.of(MathCleanUpOptions.MATHEMATICAL_OPT_IN, "false", MathCleanUpOptions.KINDS, "BIG_INTEGER",
                    MathCleanUpOptions.WORK_BUDGET, "16").entrySet()) {
                var disabled = new HashMap<>(options); disabled.put(entry.getKey(), entry.getValue());
                assertTrue(MathematicalStructuralDiscovery.discover(ast, source, unit, MathCleanUpOptions.parse(disabled, 17),
                    selection, 1, monitor).change().isEmpty());
            }
            String wider = source.replace("CheckedBytes", "LongBytes").replace("* 31 +", "* 31L +");
            var wideUnit = pkg.createCompilationUnit("LongBytes.java", wider, true, monitor);
            parser = ASTParser.newParser(AST.getJLSLatest()); parser.setSource(wideUnit); parser.setResolveBindings(true);
            var wideAst = (CompilationUnit) parser.createAST(monitor);
            assertTrue(MathematicalStructuralDiscovery.discover(wideAst, wider, wideUnit, MathCleanUpOptions.parse(options, 17),
                wider.indexOf("byte[] second"), 1, monitor).change().isEmpty());
            wideUnit.delete(true, monitor);
            // Exhausted/cancelled analysis cannot obtain a fresh account when constructing native preview.
            String path = unit.getPath().removeFirstSegments(1).toPortableString();
            var cancelled = new NullProgressMonitor();
            var parsed = MathCleanUpOptions.parse(options, 17);
            var candidate = JavaEffectPreservingReuse.analyze(Map.of(path, source), path, List.of(), 17,
                parsed.optimizationBudget(parsed.workBudget()), cancelled).orElseThrow();
            cancelled.setCanceled(true);
            assertThrows(IllegalArgumentException.class, () -> MathematicalStructuralChange.preview("Cancelled effect preview",
                Map.of(path, unit), candidate.sources(), monitor, candidate::inspectionWork));

            var preferences = new ProjectScope(project).getNode(JavaUI.ID_PLUGIN);
            Map<String, String> values = new HashMap<>(JavaPlugin.getDefault().getCleanUpRegistry()
                .getDefaultOptions(CleanUpConstants.DEFAULT_CLEAN_UP_OPTIONS).getMap());
            values.replaceAll((key, value) -> "true".equals(value) ? "false" : value);
            values.putAll(options); values.forEach(preferences::put);
            preferences.put(CleanUpConstants.CLEANUP_PROFILE, "_EffectReuseAssist");
            preferences.putInt(CleanUpConstants.CLEANUP_SETTINGS_VERSION_KEY, new CleanUpProfileVersioner().getCurrentVersion());
            preferences.flush();
            var whole = MathematicalStructuralDiscovery.discover(ast, source, unit, MathCleanUpOptions.parse(options, 17), -1, 0, monitor)
                .change().orElseThrow();
            var wholePreview = assertInstanceOf(CompilationUnitChange.class, whole.getChildren()[0]);
            String wholeSource = wholePreview.getPreviewContent(monitor);
            assertTrue(wholeSource.indexOf("calculateShared(input, first)") < wholeSource.indexOf("public static int runLater"));
            whole.dispose();
            var assist = new MathematicalQuickAssist(); var context = new AssistContext(unit, selection, 10);
            var pending = MathematicalQuickAssist.class.getDeclaredField("pending"); pending.setAccessible(true);
            var cache = MathematicalQuickAssist.class.getDeclaredField("cache"); cache.setAccessible(true);
            Job worker;
            synchronized (cache.get(assist)) {
                assertEquals(0, assist.getAssists(context, new IProblemLocation[0]).length);
                worker = (Job) ((Map<?, ?>) pending.get(assist)).values().iterator().next();
            }
            worker.join(); assertTrue(worker.getResult().isOK(), worker.getResult()::toString);
            var proposal = Arrays.stream(assist.getAssists(context, new IProblemLocation[0]))
                .filter(item -> item.getDisplayString().contains("retain checks")).findFirst().orElseThrow();
            MathematicalAnalysisJob.cancelAllAndWait(Duration.ofSeconds(30));
            var change = ((ChangeCorrectionProposal) proposal).getChange();
            var structural = assertInstanceOf(MathematicalStructuralChange.class, change);
            assertEquals(1, structural.getChildren().length);
            var preview = assertInstanceOf(CompilationUnitChange.class, structural.getChildren()[0]);
            assertTrue(preview.getPreviewContent(monitor).contains("calculateShared(input, first)"));
            assertTrue(preview.getPreviewContent(monitor).contains(untouched));
            change.initializeValidationData(monitor);
            preferences.put(MathCleanUpOptions.EXCLUSIONS, "**/CheckedBytes.java");
            assertTrue(change.isValid(monitor).hasFatalError());
            preferences.put(MathCleanUpOptions.EXCLUSIONS, "**/unrelated/**");
            preferences.put(MathCleanUpOptions.MATHEMATICAL_OPT_IN, "false");
            assertTrue(change.isValid(monitor).hasFatalError());
            preferences.put(MathCleanUpOptions.MATHEMATICAL_OPT_IN, "true");
            var undo = performAndCheck(change, monitor, unit);
            assertTrue(unit.getSource().contains("calculateShared(input, first)"));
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
