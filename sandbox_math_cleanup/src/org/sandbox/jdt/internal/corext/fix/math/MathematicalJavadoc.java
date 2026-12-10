/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.NodeFinder;

/** Separate edits put optimization metadata on the enclosing method without inventing API documentation. */
final class MathematicalJavadoc {
    private final Map<MethodDeclaration, LinkedHashSet<String>> notes = new LinkedHashMap<>();

    void add(CompilationUnit ast, JavaComputationRegion region, String note) {
        add(ast, region.start(), region.length(), note);
    }

    void add(CompilationUnit ast, int start, int length, String note) {
        ASTNode node = NodeFinder.perform(ast, start, length);
        while (node != null && !(node instanceof MethodDeclaration)) node = node.getParent();
        if (node == null) throw new IllegalArgumentException("MISSING_CONTRACT_METHOD");
        notes.computeIfAbsent((MethodDeclaration) node, key -> new LinkedHashSet<>()).add(note);
    }

    List<MathematicalAnalysis.Replacement> edits(String source) {
        List<MathematicalAnalysis.Replacement> edits = new ArrayList<>();
        String newline = source.contains("\r\n") ? "\r\n" : "\n";
        notes.forEach((method, descriptions) -> {
            int start = method.getStartPosition();
            int line = source.lastIndexOf('\n', start) + 1;
            String indentation = source.substring(line, start);
            if (!indentation.isBlank()) indentation = "";
            String text = String.join(" ", descriptions);
            // JDT can retain the declaration's comment start while doc-comment parsing is disabled.
            int commentStart = method.getJavadoc() == null ? start : method.getJavadoc().getStartPosition();
            // The registered JDT change attaches its stale-source validation as
            // a child of every selectable edit. A zero-length ReplaceEdit cannot
            // contain that child: retain one original character in the replacement.
            if (source.startsWith("/**", commentStart)) {
                String note = newline + indentation + " * <p><strong>Mathematics cleanup:</strong> " //$NON-NLS-1$
                    + text.replace("*/", "*&#47;") + "</p>" + newline + indentation + " * "; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                edits.add(new MathematicalAnalysis.Replacement(commentStart + 3, 1, note + source.charAt(commentStart + 3), "Document mathematical contract"));
            } else {
                // A new Javadoc would introduce missing @param/@return/@throws warnings
                // and imply authored API documentation. Keep generated metadata ordinary.
                String plain = text.replace("*/", "* /"); //$NON-NLS-1$ //$NON-NLS-2$
                String comment = "/*" + newline + indentation + " * Mathematics cleanup: " + plain //$NON-NLS-1$ //$NON-NLS-2$
                    + newline + indentation + " */" + newline + indentation; //$NON-NLS-1$
                edits.add(new MathematicalAnalysis.Replacement(start, 1, comment + source.charAt(start), "Document mathematical contract")); //$NON-NLS-1$
            }
        });
        return List.copyOf(edits);
    }
}
