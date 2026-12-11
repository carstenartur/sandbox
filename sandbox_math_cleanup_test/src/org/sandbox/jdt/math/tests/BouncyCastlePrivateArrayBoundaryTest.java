/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.math.tests;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.jar.JarFile;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.SimpleName;
import org.junit.jupiter.api.Test;
import org.sandbox.jdt.internal.corext.fix.math.MathCleanUpOptions;
import org.sandbox.jdt.internal.corext.fix.math.MathematicalAnalysis;

/** Real retained upstream methods expose the boundary of the new source consumer. */
class BouncyCastlePrivateArrayBoundaryTest {
    @Test void recursiveHqcAndDynamicFftWorkspacesRemainOutsideTheSourceFragment() throws Exception {
        var sources = BouncyCastleFixture.SOURCES.path();
        var binary = BouncyCastleFixture.BINARY.path();
        assertEquals("b37ac84b1d5435ab7b8d166c16ab9f75e09f68f8ec50479bae433939b241b03f", //$NON-NLS-1$
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(sources)))); //$NON-NLS-1$
        assertEquals("986b0fb92ec10e0c66b43e036ce0077e6150cfaecd1db9fb92b56672e157afe5", //$NON-NLS-1$
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(binary)))); //$NON-NLS-1$
        var values = new HashMap<>(MathCleanUpOptions.defaults(17).toMap());
        values.put(MathCleanUpOptions.CLEANUP, "true"); //$NON-NLS-1$
        values.put(MathCleanUpOptions.KINDS, "INT,LONG"); //$NON-NLS-1$
        values.put(MathCleanUpOptions.PRIVATE_ARRAY_STORAGE, "true"); //$NON-NLS-1$
        values.put(MathCleanUpOptions.WORK_BUDGET, "1000000"); //$NON-NLS-1$
        var options = MathCleanUpOptions.parse(values, 17);
        try (var archive = new JarFile(sources.toFile())) {
            for (var item : List.of(List.of("GF2x", "mul"), List.of("FastFourierTransform", "computeFFTRec"))) { //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                String entry = "org/bouncycastle/pqc/crypto/hqc/" + item.getFirst() + ".java"; //$NON-NLS-1$ //$NON-NLS-2$
                String source;
                try (var input = archive.getInputStream(archive.getJarEntry(entry))) {
                    source = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                }
                var environment = new MathematicalAnalysis.SourceEnvironment(entry, List.of(binary.toString()), List.of(), List.of(),
                        StrictCompilerOptions.options(17));
                var parser = ASTParser.newParser(AST.getJLSLatest());
                parser.setSource(source.toCharArray()); parser.setUnitName(entry); parser.setResolveBindings(true);
                parser.setEnvironment(new String[]{binary.toString()}, new String[0], null, true);
                parser.setCompilerOptions(environment.compilerOptions());
                var ast = (CompilationUnit) parser.createAST(null);
                for (var problem : ast.getProblems()) assertFalse(problem.isError(), problem.toString());
                var methods = new ArrayList<MethodDeclaration>();
                ast.accept(new ASTVisitor() {
                    @Override public boolean visit(MethodDeclaration method) {
                        if (item.get(1).equals(method.getName().getIdentifier())) methods.add(method);
                        return true;
                    }
                });
                assertEquals(1, methods.size(), entry);
                var selected = methods.getFirst();
                selected.accept(new ASTVisitor() {
                    @Override public boolean visit(SimpleName name) {
                        assertNotNull(name.resolveBinding(), name.toString());
                        assertFalse(name.resolveBinding().isRecovered(), name.toString());
                        return true;
                    }
                });
                var result = MathematicalAnalysis.analyze(ast, source, options, null,
                        selected.getStartPosition(), selected.getLength(), environment);
                assertTrue(result.evidence().stream().noneMatch(region -> region.privateArray() != null), entry);
                assertTrue(result.diagnostics().stream().noneMatch(diagnostic -> diagnostic.stage() == MathematicalAnalysis.Stage.CANCELLATION), entry);
                assertTrue(result.diagnostics().stream().noneMatch(diagnostic -> diagnostic.stage() == MathematicalAnalysis.Stage.BUDGET), result.diagnostics().toString());
                assertTrue(source.contains(item.getFirst().equals("GF2x") ? "new long[size << 4]" : "new int[fftSize]"), entry); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            }
        }
    }
}
