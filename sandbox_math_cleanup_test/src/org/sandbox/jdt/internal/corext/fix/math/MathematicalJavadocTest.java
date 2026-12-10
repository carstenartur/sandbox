/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Arrays;
import java.util.Map;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.MultiTextEdit;
import org.eclipse.text.edits.ReplaceEdit;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sandbox.jdt.math.tests.StrictCompilerOptions;

class MathematicalJavadocTest {
    @ParameterizedTest @ValueSource(strings = {JavaCore.ENABLED, JavaCore.DISABLED})
    void undocumentedMethodsAndConstructorsKeepStrictDiagnosticProvenance(String documentation) throws Exception {
        String source = """
            import java.io.IOException;
            public class Notes {
                public Notes() { }
                public <T> T echo(T value) throws IOException { return value; }
                @Deprecated public int count(int value) { return value; }
                public void accept(String... values) { }
            }
            """;
        var compiler = compiler(documentation); var before = parse(source, compiler);
        String changed = annotate(before, source, compiler);
        assertFalse(changed.contains("/**")); assertFalse(changed.contains("@param")); assertFalse(changed.contains("@return"));
        assertFalse(changed.contains("@throws")); assertTrue(changed.contains("closing * / stays text"));
        var after = parse(changed, compiler);
        var originalMethods = ((TypeDeclaration) before.types().getFirst()).getMethods();
        var generatedMethods = ((TypeDeclaration) after.types().getFirst()).getMethods();
        assertEquals(originalMethods.length, generatedMethods.length);
        for (int i = 0; i < originalMethods.length; i++)
            assertTrue(originalMethods[i].getBody().subtreeMatch(new ASTMatcher(), generatedMethods[i].getBody()));
    }

    @ParameterizedTest @ValueSource(strings = {JavaCore.ENABLED, JavaCore.DISABLED})
    void authoredJavadocAndItsExistingTagsRemainIntact(String documentation) throws Exception {
        String source = """
            public class Notes {
                /** Authored summary.
                 * @param <T> authored type
                 * @param value authored parameter
                 * @return authored result
                 */
                public <T> T echo(T value) { return value; }
            }
            """;
        var compiler = compiler(documentation); String changed = annotate(parse(source, compiler), source, compiler);
        assertEquals(1, changed.split("/\\*\\*", -1).length - 1);
        assertTrue(changed.contains("Authored summary.")); assertTrue(changed.contains("@param <T> authored type"));
        assertTrue(changed.contains("@param value authored parameter")); assertTrue(changed.contains("@return authored result"));
        assertTrue(changed.contains("<strong>Mathematics cleanup:</strong>"));
    }

    private static String annotate(CompilationUnit ast, String source, Map<String, String> compiler) throws Exception {
        var notes = new MathematicalJavadoc();
        for (var method : ((TypeDeclaration) ast.types().getFirst()).getMethods())
            notes.add(ast, method.getStartPosition(), method.getLength(), "Retained numeric semantics; closing */ stays text.");
        var edit = new MultiTextEdit();
        for (var note : notes.edits(source)) {
            assertTrue(note.length() > 0, "Native stale-source validation remains a child of a nonempty edit");
            edit.addChild(new ReplaceEdit(note.offset(), note.length(), note.replacement()));
        }
        var ranges = GeneratedSourceDiagnostics.edits(edit); var document = new Document(source);
        var undo = edit.apply(document); String generated = document.get();
        MathematicalAnalysis.checkGeneratedSource(ast, source, generated, compiler, 17, null, null, ranges);
        undo.apply(document); assertEquals(source, document.get()); return generated;
    }
    private static Map<String, String> compiler(String documentation) {
        var options = StrictCompilerOptions.allWarnings(17); options.put(JavaCore.COMPILER_DOC_COMMENT_SUPPORT, documentation); return options;
    }
    private static CompilationUnit parse(String source, Map<String, String> compiler) {
        var parser = ASTParser.newParser(AST.getJLSLatest()); parser.setSource(source.toCharArray()); parser.setUnitName("Notes.java");
        parser.setEnvironment(null, null, null, true); parser.setResolveBindings(true); parser.setCompilerOptions(compiler);
        var ast = (CompilationUnit) parser.createAST(null);
        assertTrue(Arrays.stream(ast.getProblems()).noneMatch(problem -> problem.isError()), () -> Arrays.toString(ast.getProblems())); return ast;
    }
}
