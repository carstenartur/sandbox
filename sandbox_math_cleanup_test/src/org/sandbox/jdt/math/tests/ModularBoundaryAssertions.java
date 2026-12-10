/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.math.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.IfStatement;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;

/** Independent syntax checks on authored Java and the emitted optimized branch. */
final class ModularBoundaryAssertions {
    private ModularBoundaryAssertions() { }

    static int assertPreserved(String original, String replacement) {
        int[] before = calls(parse(original));
        var branches = new ArrayList<IfStatement>();
        parse(replacement).accept(new ASTVisitor() {
            @Override public boolean visit(IfStatement branch) { branches.add(branch); return false; }
        });
        assertEquals(1, branches.size(), replacement);
        var branch = branches.getFirst();
        assertNotNull(branch.getElseStatement(), "The original fallback remains present");
        int[] after = calls(branch.getThenStatement());
        assertEquals(before[0] + before[1], after[0], "Every authored mod or modPow boundary remains in the optimized arm");
        assertEquals(0, after[1], "The optimized arm contains no opaque modular power");
        branch.getThenStatement().accept(new ASTVisitor() {
            @Override public boolean visit(MethodInvocation call) {
                if (call.getName().getIdentifier().equals("multiply")) {
                    ASTNode receiver = call;
                    while (receiver.getParent() instanceof ParenthesizedExpression) receiver = receiver.getParent();
                    assertTrue(receiver.getParent() instanceof MethodInvocation reduction
                            && reduction.getName().getIdentifier().equals("mod")
                            && reduction.getExpression() == receiver,
                            "A product must be reduced before another operation consumes it: " + call);
                }
                return true;
            }
        });
        return after[0];
    }

    private static int[] calls(ASTNode node) {
        int[] counts = {0, 0};
        node.accept(new ASTVisitor() {
            @Override public boolean visit(MethodInvocation call) {
                if (call.getName().getIdentifier().equals("mod")) counts[0]++;
                if (call.getName().getIdentifier().equals("modPow")) counts[1]++;
                return true;
            }
        });
        return counts;
    }

    private static ASTNode parse(String statements) {
        var parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setKind(ASTParser.K_STATEMENTS);
        parser.setCompilerOptions(StrictCompilerOptions.options(17));
        parser.setSource(statements.toCharArray());
        var result = parser.createAST(null);
        assertEquals(0, result.getFlags() & ASTNode.MALFORMED, statements);
        return result;
    }
}
