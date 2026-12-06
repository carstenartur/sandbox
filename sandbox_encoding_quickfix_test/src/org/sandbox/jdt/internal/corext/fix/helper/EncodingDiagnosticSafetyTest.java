/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer and others.
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0, available at
 * https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.internal.corext.fix.helper;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.jdt.core.ICompilationUnit;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.compiler.IProblem;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.internal.ui.JavaPlugin;
import org.eclipse.jdt.launching.IVMInstall;
import org.eclipse.jdt.launching.JavaRuntime;
import org.eclipse.jdt.ui.cleanup.CleanUpContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.sandbox.jdt.internal.corext.fix2.MYCleanUpConstants;
import org.sandbox.jdt.internal.ui.fix.UseExplicitEncodingCleanUpCore;
import org.sandbox.jdt.ui.tests.quickfix.rules.CompilerDiagnosticAssertions;

/** Complete bound units reduced from Bouncy Castle's encoding diagnostics. */
@SuppressWarnings("nls")
class EncodingDiagnosticSafetyTest {
    private IProject resource;
    private IJavaProject project;
    private boolean autoBuilding;
    private IVMInstall originalVm;
    private IVMInstall createdVm;

    @BeforeEach
    void createProject() throws Exception {
        JavaPlugin.getDefault().getPreferenceStore();
        var workspace = ResourcesPlugin.getWorkspace();
        var description = workspace.getDescription();
        autoBuilding = description.isAutoBuilding();
        description.setAutoBuilding(false);
        workspace.setDescription(description);
        originalVm = JavaRuntime.getDefaultVMInstall();
        if (originalVm == null) {
            createdVm = JavaRuntime.getVMInstallTypes()[0].createVMInstall("encoding-diagnostic-regression");
            createdVm.setName("Encoding diagnostic regression");
            createdVm.setInstallLocation(Path.of(System.getProperty("java.home")).toFile());
            JavaRuntime.setDefaultVMInstall(createdVm, null);
        }
        resource = workspace.getRoot().getProject("EncodingDiagnosticSafety");
        resource.create(null);
        resource.open(null);
        var projectDescription = resource.getDescription();
        projectDescription.setNatureIds(new String[] { JavaCore.NATURE_ID });
        resource.setDescription(projectDescription, null);
        var source = resource.getFolder("src");
        source.create(true, true, null);
        project = JavaCore.create(resource);
        project.setRawClasspath(new org.eclipse.jdt.core.IClasspathEntry[] {
                JavaCore.newSourceEntry(source.getFullPath()),
                JavaCore.newContainerEntry(JavaRuntime.newDefaultJREContainerPath()) },
                resource.getFullPath().append("bin"), null);
    }

    @AfterEach
    void deleteProject() throws Exception {
        try {
            if (resource != null && resource.exists()) resource.delete(true, true, null);
        } finally {
            if (createdVm != null) {
                JavaRuntime.setDefaultVMInstall(originalVm, null);
                createdVm.getVMInstallType().disposeVMInstall(createdVm.getId());
            }
            var workspace = ResourcesPlugin.getWorkspace();
            var description = workspace.getDescription();
            description.setAutoBuilding(autoBuilding);
            workspace.setDescription(description);
        }
    }

    @Test
    void removesCharsetImportWhenAggregateUsesDirectConstant() throws Exception {
        String generated = check("""
                import java.nio.charset.Charset;
                public class E extends Parent {
                    public java.io.Reader reader(java.io.InputStream in) {
                        return new java.io.InputStreamReader(in, Charset.forName("UTF-8"));
                    }
                }
                class Parent { }
                """, JavaCore.VERSION_1_8);
        assertTrue(generated.contains("StandardCharsets.UTF_8"), generated);
        assertFalse(generated.contains("import java.nio.charset.Charset;"), generated);
    }

    @Test
    void removesStaticCharsetLookupImport() throws Exception {
        String generated = check("""
                import static java.nio.charset.Charset.forName;
                public class E extends Parent {
                    public Object charset() { return forName("UTF-8"); }
                }
                class Parent { }
                """, JavaCore.VERSION_1_8);
        assertTrue(generated.contains("StandardCharsets.UTF_8"), generated);
        assertFalse(generated.contains("import static"), generated);
    }

    @Test
    void retainsCharsetImportNeededByNewAggregateField() throws Exception {
        String generated = check("""
                import java.nio.charset.Charset;
                public class E {
                    public Object charset() { return Charset.forName("UTF-8"); }
                }
                """, JavaCore.VERSION_1_8);
        assertTrue(generated.contains("import java.nio.charset.Charset;"), generated);
        assertTrue(generated.contains("private static final Charset UTF_8"), generated);
        assertTrue(generated.contains("return E.UTF_8;"), generated);
    }

    @Test
    void avoidsSyntheticPrivateFieldAccessFromAnonymousClassOnJava8() throws Exception {
        String generated = check(anonymousAccess(), JavaCore.VERSION_1_8);
        assertTrue(generated.contains("return value.getBytes(E.UTF_8);"), generated);
        assertTrue(generated.contains("return value.getBytes(StandardCharsets.UTF_8);"), generated);
    }

    @Test
    void retainsAggregateFieldAccessWithJava11Nestmates() throws Exception {
        String generated = check(anonymousAccess(), JavaCore.VERSION_11);
        assertEquals(2, generated.split("getBytes\\(E\\.UTF_8\\)", -1).length - 1, generated);
    }

    @ParameterizedTest
    @EnumSource(ChangeBehavior.class)
    void retainsPrivateBroadThrowsContractWithoutSurvivingIOException(ChangeBehavior mode) throws Exception {
        String generated = check("""
                public class E {
                    private byte[] ascii(String value) throws java.io.IOException {
                        return value.getBytes("US-ASCII");
                    }
                    public byte[] caller(String value) {
                        try { return ascii(value); }
                        catch (java.io.IOException ex) { return new byte[0]; }
                    }
                    public byte[] other(String value) { return value.getBytes(); }
                }
                """, JavaCore.VERSION_1_8, mode, true);
        assertTrue(generated.contains("getBytes(\"US-ASCII\")"), generated);
        assertFalse(generated.contains("return value.getBytes();"), generated);
    }

    @ParameterizedTest
    @EnumSource(ChangeBehavior.class)
    void modernizesPrivateMethodWithSurvivingIOException(ChangeBehavior mode) throws Exception {
        String generated = check("""
                public class E {
                    private byte[] ascii(String value, java.io.InputStream in) throws java.io.IOException {
                        in.read();
                        return value.getBytes("US-ASCII");
                    }
                    public byte[] caller(String value, java.io.InputStream in) throws java.io.IOException {
                        return ascii(value, in);
                    }
                }
                """, JavaCore.VERSION_1_8, mode, true);
        assertFalse(generated.contains("getBytes(\"US-ASCII\")"), generated);
        assertTrue(generated.contains("US_ASCII"), generated);
    }

    @ParameterizedTest
    @EnumSource(ChangeBehavior.class)
    void retainsLegacyWriterWhenWrapperAddsExplicitCloseWarning(ChangeBehavior mode) throws Exception {
        check(manuallyClosedWriter(), JavaCore.VERSION_1_8, mode, false);
    }

    @Test
    void modernizesExplicitlyClosedWriterWithJava11CharsetConstructor() throws Exception {
        String generated = check(manuallyClosedWriter(), JavaCore.VERSION_11, ChangeBehavior.KEEP_BEHAVIOR, true);
        assertTrue(generated.contains("Charset.defaultCharset()"), generated);
        assertFalse(generated.contains("new OutputStreamWriter"), generated);
    }

    private static String manuallyClosedWriter() {
        return """
                public class E {
                    public void write(java.io.File file) throws java.io.IOException {
                        java.io.BufferedWriter writer = new java.io.BufferedWriter(new java.io.FileWriter(file));
                        writer.write("value");
                        writer.close();
                    }
                }
                """;
    }

    private static String anonymousAccess() {
        return """
                public class E {
                    public byte[] direct(String value) { return value.getBytes(); }
                    public java.util.function.Function<String, byte[]> nested() {
                        return new java.util.function.Function<String, byte[]>() {
                            @Override public byte[] apply(String value) { return value.getBytes(); }
                        };
                    }
                }
                """;
    }

    private String check(String before, String compliance) throws Exception {
        return check(before, compliance, ChangeBehavior.ENFORCE_UTF8_AGGREGATE, true);
    }

    private String check(String before, String compliance, ChangeBehavior mode, boolean changed) throws Exception {
        var options = project.getOptions(false);
        JavaCore.setComplianceOptions(compliance, options);
        options.put(JavaCore.COMPILER_RELEASE, JavaCore.ENABLED);
        options.put(JavaCore.COMPILER_PB_UNUSED_IMPORT, JavaCore.WARNING);
        options.put(JavaCore.COMPILER_PB_SYNTHETIC_ACCESS_EMULATION, JavaCore.WARNING);
        options.put(JavaCore.COMPILER_PB_UNUSED_DECLARED_THROWN_EXCEPTION, JavaCore.IGNORE);
        options.put(JavaCore.COMPILER_PB_EXPLICITLY_CLOSED_AUTOCLOSEABLE, JavaCore.IGNORE);
        project.setOptions(options);
        ICompilationUnit unit = project.getPackageFragmentRoot(resource.getFolder("src"))
                .createPackageFragment("", false, null).createCompilationUnit("E.java", before, false, null);
        CompilationUnit root = parse(unit);
        assertFalse(Arrays.stream(root.getProblems()).anyMatch(IProblem::isError), Arrays.toString(root.getProblems()));
        var cleanup = new UseExplicitEncodingCleanUpCore(Map.of(
                MYCleanUpConstants.EXPLICITENCODING_CLEANUP, "true",
                switch (mode) {
                    case KEEP_BEHAVIOR -> MYCleanUpConstants.EXPLICITENCODING_KEEP_BEHAVIOR;
                    case ENFORCE_UTF8 -> MYCleanUpConstants.EXPLICITENCODING_INSERT_UTF8;
                    case ENFORCE_UTF8_AGGREGATE -> MYCleanUpConstants.EXPLICITENCODING_AGGREGATE_TO_UTF8;
                }, "true"));
        var fix = cleanup.createFix(new CleanUpContext(unit, root));
        if (fix == null) {
            assertFalse(changed, "Expected a supported transformation");
            assertEquals(before, unit.getSource());
            return before;
        }
        var change = fix.createChange(null);
        try {
            String generated = change.getPreviewContent(null);
            // Check the diagnostic gate before asserting whether a conservative no-op was expected.
            assertEquals(before, unit.getSource(), "Preview must not change the unit");
            change.initializeValidationData(null);
            var undo = CompilerDiagnosticAssertions.performAndCheck(change, null, unit);
            assertNotNull(undo);
            try {
                assertEquals(generated, unit.getSource());
                assertFalse(Arrays.stream(parse(unit).getProblems()).anyMatch(IProblem::isError));
                var redo = undo.perform(null);
                if (redo != null) redo.dispose();
                assertEquals(before, unit.getSource());
            } finally {
                undo.dispose();
            }
            assertEquals(changed, !before.equals(generated), generated);
            return generated;
        } finally {
            change.dispose();
        }
    }

    private static CompilationUnit parse(ICompilationUnit unit) {
        ASTParser parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setSource(unit);
        parser.setResolveBindings(true);
        return (CompilationUnit) parser.createAST(null);
    }
}
