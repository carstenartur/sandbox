/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;

/** Fixed JDK-only snapshot template, independently replayed together with its resolved member bindings. */
final class JavaPreparedTableCache {
    private JavaPreparedTableCache() {}

    private static final String PREPARE = """
            $State $cachedPlan = $cache;
            boolean $cacheMatches = false;
            if ($cachedPlan != null) {
                $cacheMatches = $cachedPlan.inputCount == $ins && $cachedPlan.outputCount == $outs;
                for (int $cacheO = 0; $cacheMatches && $cacheO < $outs; ++$cacheO) {
                    for (int $cacheI = 0; $cacheMatches && $cacheI < $ins; ++$cacheI) {
                        $cacheMatches = $cachedPlan.coefficients[$cacheO][$cacheI] == $coeff[$cacheO][$cacheI];
                    }
                }
                for (int $cacheR = 0; $cacheMatches && $cacheR < 256; ++$cacheR) {
                    if ($cachedPlan.rows[$cacheR] != null) {
                        for (int $cacheV = 0; $cacheMatches && $cacheV < 256; ++$cacheV) {
                            $cacheMatches = $cachedPlan.rows[$cacheR][$cacheV] == $table[$cacheR][$cacheV];
                        }
                    }
                }
            }
            if ($cachedPlan == null || !$cacheMatches) {
                byte[][] $cacheCoefficients = new byte[$outs][$ins];
                byte[][] $cacheRows = new byte[256][];
                for (int $cacheO = 0; $cacheO < $outs; ++$cacheO) {
                    for (int $cacheI = 0; $cacheI < $ins; ++$cacheI) {
                        byte $cacheCoefficient = $coeff[$cacheO][$cacheI];
                        $cacheCoefficients[$cacheO][$cacheI] = $cacheCoefficient;
                        int $cacheR = $cacheCoefficient & 255;
                        if ($cacheRows[$cacheR] == null) {
                            byte[] $cacheRow = new byte[256];
                            for (int $cacheV = 0; $cacheV < 256; ++$cacheV) {
                                $cacheRow[$cacheV] = $table[$cacheR][$cacheV];
                            }
                            $cacheRows[$cacheR] = $cacheRow;
                        }
                    }
                }
                $packSnapshot
                $cachedPlan = new $State($ins, $outs, $cacheCoefficients, $cacheRows, $packed);
                $cache = $cachedPlan;
            }
            int[][] $packed = $cachedPlan.packed;
            """.stripTrailing(); //$NON-NLS-1$

    private static final String MEMBERS = """
            private static final class $State {
                private final int inputCount;
                private final int outputCount;
                private final byte[][] coefficients;
                private final byte[][] rows;
                private final int[][] packed;
                private $State(int $savedInputs, int $savedOutputs, byte[][] $savedCoefficients, byte[][] $savedRows, int[][] $savedPacked) {
                    this.inputCount = $savedInputs;
                    this.outputCount = $savedOutputs;
                    this.coefficients = $savedCoefficients;
                    this.rows = $savedRows;
                    this.packed = $savedPacked;
                }
            }
            private static volatile $State $cache;
            """.stripTrailing(); //$NON-NLS-1$

    static String kernel(String packed, String preparation) {
        String snapshot = preparation.replace("$table", "$cacheRows").replace("$coeff", "$cacheCoefficients"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
        return packed.replace(preparation.replace("\n", "\n    "), //$NON-NLS-1$ //$NON-NLS-2$
                PREPARE.replace("$packSnapshot", snapshot.replace("\n", "\n    ")).replace("\n", "\n    ")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
    }

    static String members() { return MEMBERS; }

    static Map<String, String> names(MethodDeclaration host, String kernel, JavaValueSourceSummary.Work work) {
        return Map.of("$State", JavaTableKernelMethod.freshName(host, kernel + "Plan", work), //$NON-NLS-1$ //$NON-NLS-2$
                "$cache", JavaTableKernelMethod.freshName(host, kernel + "Cache", work)); //$NON-NLS-1$ //$NON-NLS-2$
    }

    /** Match all three sibling members. Binding bijections include locals, fields, types and constructors:
     * spelling alone must not admit a shadowed cache reference or a different snapshot declaration. */
    static boolean matches(MethodDeclaration method, String kernel, Map<String, String> expectedNames, JavaValueSourceSummary.Work work) {
        List<?> siblings = ((TypeDeclaration) method.getParent()).bodyDeclarations();
        int index = siblings.indexOf(method);
        if (index < 0 || index + 2 >= siblings.size()) return false;
        if (!(siblings.get(index + 1) instanceof TypeDeclaration holder) || !(siblings.get(index + 2) instanceof FieldDeclaration field)
                || field.fragments().size() != 1) return false;
        if (expectedNames != null && (!expectedNames.get("$State").equals(holder.getName().getIdentifier()) //$NON-NLS-1$
                || !expectedNames.get("$cache").equals(((VariableDeclarationFragment) field.fragments().getFirst()).getName().getIdentifier()))) return false; //$NON-NLS-1$
        String template = "class $Checked { private static void $helper(byte[][] $table, byte[][] $coeff, byte[][] $input, int $ins, " //$NON-NLS-1$
                + "byte[][] $output, int $outs, int $from, int $tableEnd) {\n" + kernel + "\n}\n" + MEMBERS + "\n}"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        work.charge(template.length());
        ASTParser parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setSource(template.toCharArray());
        parser.setUnitName("$Checked.java"); //$NON-NLS-1$
        parser.setEnvironment(null, null, null, true);
        parser.setResolveBindings(true);
        var compiler = new HashMap<String, String>();
        JavaCore.setComplianceOptions(JavaCore.VERSION_1_8, compiler);
        parser.setCompilerOptions(compiler);
        var unit = (CompilationUnit) parser.createAST(null);
        for (var problem : unit.getProblems()) if (problem.isError()) return false;
        var expected = ((TypeDeclaration) unit.types().getFirst()).bodyDeclarations();
        Map<String, String> forward = new HashMap<>(), reverse = new HashMap<>();
        var matcher = new ASTMatcher(true) {
            @Override public boolean match(SimpleName pattern, Object other) {
                work.charge(1);
                if (!(other instanceof SimpleName actual)) return false;
                if (!pattern.getIdentifier().startsWith("$") && !pattern.getIdentifier().equals(actual.getIdentifier())) return false; //$NON-NLS-1$
                IBinding left = declaration(pattern.resolveBinding()), right = declaration(actual.resolveBinding());
                if (left == null || right == null || left.isRecovered() || right.isRecovered() || left.getKind() != right.getKind()
                        || left.getKey() == null || right.getKey() == null) return false;
                if (left instanceof IVariableBinding a && right instanceof IVariableBinding b
                        && (a.isField() != b.isField() || a.isParameter() != b.isParameter())) return false;
                String known = forward.putIfAbsent(left.getKey(), right.getKey());
                String inverse = reverse.putIfAbsent(right.getKey(), left.getKey());
                return (known == null || known.equals(right.getKey())) && (inverse == null || inverse.equals(left.getKey()));
            }
        };
        for (int i = 0; i < 3; i++)
            if (!((ASTNode) expected.get(i)).subtreeMatch(matcher, siblings.get(index + i))) return false;
        return true;
    }

    private static IBinding declaration(IBinding binding) {
        if (binding instanceof IVariableBinding variable) return variable.getVariableDeclaration();
        if (binding instanceof IMethodBinding method) return method.getMethodDeclaration();
        if (binding instanceof ITypeBinding type) return type.getTypeDeclaration();
        return binding;
    }
}
