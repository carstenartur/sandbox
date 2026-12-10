/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaQuadraticValueSource.require;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jdt.core.dom.*;

import de.regelsuche.math.algorithms.polynomial.RationalDenominatorPlan;
import de.regelsuche.math.algorithms.polynomial.RationalDenominatorReduction.Coefficient;
import de.regelsuche.math.algorithms.polynomial.RationalDenominatorReduction.Plan;
import de.regelsuche.math.algorithms.polynomial.RationalDenominatorSearch;
import de.regelsuche.sdk.optimization.*;
import de.regelsuche.sdk.optimization.polynomial.RationalDenominatorSdk;
import org.sandbox.jdt.internal.corext.fix.math.MathematicalAnalysis.*;

/** Common polynomial denominators for source-proved quadratic values; guarded non-units retain the original path. */
final class JavaValueDenominatorOptimizer {
    private static final String SCHEMA = "quadratic-value-denominator/1"; //$NON-NLS-1$
    private static final String DESCRIPTION = "Verified shared quadratic denominator (runtime unassessed)"; //$NON-NLS-1$
    private JavaValueDenominatorOptimizer() { }
    private record Site(MethodDeclaration method, TypeDeclaration owner, List<VariableDeclarationFragment> locals,
            ReturnStatement returned, MethodDeclaration horner, List<IVariableBinding> tables,
            SimpleName input, SimpleName weight, MethodInvocation inverseX, MethodInvocation inverseY,
            JavaQuadraticValueSource.Operations operations) {
        Statement start() { return (Statement) locals.getFirst().getParent(); }
    }
    private record Admission(Site site, JavaQuadraticValueSource.Domain domain, List<List<Coefficient>> coefficients) { }

    static void optimize(CompilationUnit ast, String source, MathCleanUpOptions options, IProgressMonitor monitor,
            int selectionOffset, int selectionLength, Map<String, String> compiler, SourceEnvironment environment,
            List<Replacement> replacements, List<VerifiedRegion> evidence, List<Diagnostic> diagnostics,
            JavaValueSourceSummary.Work work, MathematicalJavadoc documentation) {
        if (!options.mathematicalOptIn() || !options.kinds().contains(NumericKind.BIG_INTEGER)
                || options.goal() != OptimizationGoal.LOWER_ESTIMATED_RUNTIME) return;
        for (Object entry : ast.types()) if (entry instanceof TypeDeclaration owner && !owner.isInterface()) {
            for (var method : owner.getMethods()) {
                work.charge(1);
                if (method.getBody() == null || method.getBody().statements().size() < 7) continue;
                int start = method.getBody().getStartPosition(), length = method.getBody().getLength();
                if (selectionOffset >= 0 && !overlap(start, length, selectionOffset, Math.max(1, selectionLength))
                    || replacements.stream().anyMatch(edit -> overlap(start, length, edit.offset(), edit.length()))) continue;
                String original = text(source, method.getBody());
                if (original.contains(JavaComputationExtractor.ORIGINAL_FALLBACK_MARKER)) continue;
                try {
                    var site = inspect(ast, method, work);
                    var admission = admit(ast, site, options, work);
                    var request = request(admission);
                    var searched = RationalDenominatorSdk.search(request, work.budget(work.remaining(), options), work.token());
                    work.charge(searched.work());
                    if (searched.verified().isEmpty()) continue;
                    var plan = searched.verified().orElseThrow().certificate();
                    String replacement = emit(source, admission, plan.commonBase(), work);
                    String generated = source.substring(0, start) + replacement + source.substring(start + length);
                    work.charge(source.length() + (long) generated.length());
                    var after = MathematicalAnalysis.checkGeneratedSource(ast, source, generated, compiler, options.targetJava(),
                        monitor, environment, start, length, replacement.length());
                    try (var context = JavaSourceContext.open(after, generated, environment, monitor, options, work.remaining())) {
                        JavaSourceContext.valueWork(after, work);
                        replay(after, generated, start, replacement.length(), original, options, work);
                        context.checkpoint().requireCurrent(); work.check();
                    }
                    var absent = new SourceEvaluationTrace(List.of());
                    var proof = new VerificationEvidence(SCHEMA, ComputationOptimizer.SEMANTICS_REVISION,
                        "quadratic-source-laws/1", "quadratic-horner-and-unit-guard/1", JavaComputationTask.hash(original), //$NON-NLS-1$ //$NON-NLS-2$
                        JavaComputationTask.hash(replacement), JavaComputationTask.hash(original),
                        JavaComputationTask.hash(request.toString()), options.safety(), CheckedPolicy.NONE,
                        new RuntimeObligations(RuntimeObligations.GuardKind.NONE, absent, absent, false, false, false, 0, 0),
                        List.of("SOURCE_QUADRATIC_FORMULAS", "COMMON_POLYNOMIAL_SQUARE_AND_CUBE", "GUARDED_UNIT_NORM", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                            "ORIGINAL_NONUNIT_AND_EXCEPTION_FALLBACK"), work.used); //$NON-NLS-1$
                    var sourcePlan = new JavaSourceRewritePlan("Source.java", JavaComputationTask.hash(source), source.length(), //$NON-NLS-1$
                        start, length, List.of(), List.of(), Map.of(),
                        List.of(new JavaSourceRewritePlan.Change(start, length, JavaComputationTask.hash(original), replacement)));
                    replacements.add(new Replacement(start, length, replacement, DESCRIPTION));
                    evidence.add(new VerifiedRegion(start, length, proof, null, original, replacement, null, sourcePlan));
                    documentation.add(ast, start, length, "The guarded quadratic value path preserves fresh value wrappers. " //$NON-NLS-1$
                        + "BigInteger component reference identity and allocation-failure timing may change. " //$NON-NLS-1$
                        + "Non-unit norms and other exceptional inputs retain the original source path; runtime is unassessed."); //$NON-NLS-1$
                    diagnostics.add(new Diagnostic("VERIFIED_QUADRATIC_VALUE_DENOMINATOR", DESCRIPTION, start, length, Stage.SOURCE)); //$NON-NLS-1$
                } catch (UnsupportedShape ignored) { /* Exact source structure is required. */ }
                catch (JavaValueSourceSummary.WorkLimitExceeded | JavaValueSourceSummary.DeadlineExceeded exhausted) { throw exhausted; }
                catch (IllegalArgumentException unavailable) {
                    diagnostics.add(new Diagnostic("QUADRATIC_VALUE_DENOMINATOR_UNAVAILABLE", unavailable.getMessage(), start, length, Stage.SOURCE)); //$NON-NLS-1$
                }
            }
        }
    }

    private static Site inspect(CompilationUnit ast, MethodDeclaration method, JavaValueSourceSummary.Work work) {
        shape(method.getParent() instanceof TypeDeclaration && method.getBody() != null);
        var owner = (TypeDeclaration) method.getParent(); var statements = method.getBody().statements();
        shape(statements.size() >= 7 && statements.getLast() instanceof ReturnStatement);
        var locals = new ArrayList<VariableDeclarationFragment>();
        for (int i = statements.size() - 7; i < statements.size() - 1; i++) locals.add(declaration(statements.get(i)));
        var type = locals.getFirst().resolveBinding().getType();
        shape(JavaValueAccess.possiblyDirect(type));
        for (var local : locals) shape(local.resolveBinding().getType().isEqualTo(type));
        var tables = new ArrayList<IVariableBinding>();
        MethodDeclaration horner = null; SimpleName input = null;
        for (int i = 0; i < 4; i++) {
            var call = call(locals.get(i).getInitializer(), 2);
            shape(call.getExpression() == null && call.resolveMethodBinding() != null
                && Modifier.isPrivate(call.resolveMethodBinding().getModifiers())
                && !Modifier.isSynchronized(call.resolveMethodBinding().getModifiers())
                && call.resolveMethodBinding().getDeclaringClass().isEqualTo(owner.resolveBinding())
                && ast.findDeclaringNode(call.resolveMethodBinding()) instanceof MethodDeclaration);
            var current = (MethodDeclaration) ast.findDeclaringNode(call.resolveMethodBinding());
            if (horner == null) horner = current; else shape(horner == current);
            shape(argument(call, 0) instanceof SimpleName && argument(call, 1) instanceof SimpleName);
            var table = variable(argument(call, 0));
            shape(table != null && table.isField() && table.getDeclaringClass().isEqualTo(owner.resolveBinding()));
            var x = (SimpleName) argument(call, 1);
            shape(variable(x) != null && !variable(x).isField() && variable(x).isEffectivelyFinal());
            if (input == null) input = x; else shape(same(x, input.resolveBinding()));
            tables.add(table);
        }
        if (horner == null || input == null) throw new UnsupportedShape();
        var outX = call(locals.get(4).getInitializer(), 1);
        var outY = call(locals.get(5).getInitializer(), 1);
        var weighted = call(outY.getExpression(), 1);
        shape(same(outX.getExpression(), locals.get(0).resolveBinding())
            && same(argument(weighted, 0), locals.get(2).resolveBinding()) && weighted.getExpression() instanceof SimpleName);
        var weight = (SimpleName) weighted.getExpression();
        shape(variable(weight) != null && !variable(weight).isField() && variable(weight).isEffectivelyFinal()
            && weight.resolveTypeBinding().isEqualTo(type));
        var inverseX = call(argument(outX, 0), 0); var inverseY = call(argument(outY, 0), 0);
        shape(same(inverseX.getExpression(), locals.get(1).resolveBinding()) && same(inverseY.getExpression(), locals.get(3).resolveBinding())
            && inverseX.resolveMethodBinding().isEqualTo(inverseY.resolveMethodBinding())
            && outX.resolveMethodBinding().isEqualTo(outY.resolveMethodBinding())
            && outX.resolveMethodBinding().isEqualTo(weighted.resolveMethodBinding()));
        var arithmetic = horner(horner, type, work);
        shape(arithmetic.get(1).isEqualTo(outX.resolveMethodBinding()));
        IMethodBinding square = null;
        for (var candidate : type.getDeclaredMethods()) {
            work.charge(1);
            if (Modifier.isPublic(candidate.getModifiers()) && !Modifier.isStatic(candidate.getModifiers())
                && candidate.getParameterTypes().length == 0 && candidate.getReturnType().isEqualTo(type)
                && !candidate.isEqualTo(inverseX.resolveMethodBinding())) {
                // Discovery is syntactic; the independent source algebra proof decides the law.
                var definition = JavaSourceContext.definition(ast, candidate);
                if (definition != null && definition.declaration() instanceof MethodDeclaration body && body.getBody() != null
                    && body.getBody().statements().size() == 1 && body.getBody().statements().getFirst() instanceof ReturnStatement returned
                    && returned.getExpression() instanceof MethodInvocation product
                    && product.resolveMethodBinding() != null && product.resolveMethodBinding().isEqualTo(outX.resolveMethodBinding())
                    && (product.getExpression() == null || product.getExpression() instanceof ThisExpression receiver && receiver.getQualifier() == null)
                    && product.arguments().size() == 1
                    && product.arguments().getFirst() instanceof ThisExpression self && self.getQualifier() == null) square = candidate;
            }
        }
        shape(square != null);
        var uses = List.of(Set.of(outX.getExpression()), Set.of(inverseX.getExpression()), Set.of(argument(weighted, 0)),
            Set.of(inverseY.getExpression()));
        for (int i = 0; i < 4; i++) onlyUses(method.getBody(), locals.get(i).resolveBinding(), uses.get(i), work);
        return new Site(method, owner, List.copyOf(locals), (ReturnStatement) statements.getLast(), horner, List.copyOf(tables),
            input, weight, inverseX, inverseY, new JavaQuadraticValueSource.Operations(arithmetic.getFirst(), outX.resolveMethodBinding(),
                square, inverseX.resolveMethodBinding()));
    }

    private static List<IMethodBinding> horner(MethodDeclaration method, ITypeBinding type, JavaValueSourceSummary.Work work) {
        work.charge(1);
        shape(method.getBody() != null && method.parameters().size() == 2 && method.getBody().statements().size() == 3);
        var body = method.getBody().statements(); var result = declaration(body.getFirst());
        var table = parameter(method, 0); var input = parameter(method, 1);
        shape(table.getType().isArray() && table.getType().getDimensions() == 1 && table.getType().getElementType().isEqualTo(type)
            && input.getType().isEqualTo(type) && result.getInitializer() instanceof ArrayAccess);
        var initial = (ArrayAccess) result.getInitializer();
        shape(same(initial.getArray(), table) && initial.getIndex() instanceof InfixExpression);
        var last = (InfixExpression) initial.getIndex();
        shape(binary(last, InfixExpression.Operator.MINUS) && length(last.getLeftOperand(), table) && number(last.getRightOperand(), 1));
        shape(body.get(1) instanceof ForStatement && body.get(2) instanceof ReturnStatement
            && same(((ReturnStatement) body.get(2)).getExpression(), result.resolveBinding()));
        var loop = (ForStatement) body.get(1);
        shape(loop.initializers().size() == 1 && loop.initializers().getFirst() instanceof VariableDeclarationExpression);
        var init = (VariableDeclarationExpression) loop.initializers().getFirst(); shape(init.fragments().size() == 1);
        var index = (VariableDeclarationFragment) init.fragments().getFirst();
        shape(index.resolveBinding() != null && index.resolveBinding().getType().isPrimitive()
            && index.resolveBinding().getType().getName().equals("int") && index.getInitializer() instanceof InfixExpression //$NON-NLS-1$
            && loop.getExpression() instanceof InfixExpression && loop.updaters().size() == 1
            && loop.updaters().getFirst() instanceof PrefixExpression);
        var from = (InfixExpression) index.getInitializer(); var condition = (InfixExpression) loop.getExpression();
        var update = (PrefixExpression) loop.updaters().getFirst();
        shape(binary(from, InfixExpression.Operator.MINUS) && length(from.getLeftOperand(), table) && number(from.getRightOperand(), 2)
            && binary(condition, InfixExpression.Operator.GREATER_EQUALS) && same(condition.getLeftOperand(), index.resolveBinding())
            && number(condition.getRightOperand(), 0) && update.getOperator() == PrefixExpression.Operator.DECREMENT
            && same(update.getOperand(), index.resolveBinding()) && loop.getBody() instanceof Block);
        var iteration = ((Block) loop.getBody()).statements();
        shape(iteration.size() == 1 && iteration.getFirst() instanceof ExpressionStatement
            && ((ExpressionStatement) iteration.getFirst()).getExpression() instanceof Assignment);
        var assignment = (Assignment) ((ExpressionStatement) iteration.getFirst()).getExpression();
        shape(assignment.getOperator() == Assignment.Operator.ASSIGN && same(assignment.getLeftHandSide(), result.resolveBinding()));
        var add = call(assignment.getRightHandSide(), 1); var multiply = call(add.getExpression(), 1);
        shape(same(multiply.getExpression(), result.resolveBinding()) && same(argument(multiply, 0), input)
            && argument(add, 0) instanceof ArrayAccess);
        var cell = (ArrayAccess) argument(add, 0);
        shape(same(cell.getArray(), table) && same(cell.getIndex(), index.resolveBinding()));
        return List.of(add.resolveMethodBinding(), multiply.resolveMethodBinding());
    }

    private static Admission admit(CompilationUnit ast, Site site, MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        var domain = JavaQuadraticValueSource.prove(ast, site.operations(), options, work);
        var coefficients = new ArrayList<List<Coefficient>>();
        for (var table : site.tables()) {
            shape(Modifier.isPrivate(table.getModifiers()) && Modifier.isStatic(table.getModifiers()) && Modifier.isFinal(table.getModifiers())
                && table.getType().isArray() && table.getType().getDimensions() == 1
                && table.getType().getElementType().isEqualTo(domain.access().shape().type())
                && ast.findDeclaringNode(table) instanceof VariableDeclarationFragment);
            var declaration = (VariableDeclarationFragment) ast.findDeclaringNode(table);
            shape(declaration.getInitializer() instanceof ArrayInitializer);
            var entries = ((ArrayInitializer) declaration.getInitializer()).expressions();
            shape(!entries.isEmpty() && entries.size() <= 32);
            var values = new ArrayList<Coefficient>();
            for (Object expression : entries) values.add(JavaQuadraticValueSource.coefficient((Expression) expression, domain, work));
            coefficients.add(List.copyOf(values));
            readonlyTable(site, table, work);
        }
        return new Admission(site, domain, List.copyOf(coefficients));
    }

    private static void readonlyTable(Site site, IVariableBinding table, JavaValueSourceSummary.Work work) {
        site.owner().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(SimpleName name) {
                if (name.isDeclaration() || !same(name, table)) return true;
                if (name.getParent() instanceof InfixExpression comparison && comparison.getLeftOperand() == name
                    && binary(comparison, InfixExpression.Operator.NOT_EQUALS) && comparison.getRightOperand() instanceof NullLiteral) return true;
                if (name.getParent() instanceof QualifiedName length && length.getQualifier() == name
                    && length.getName().getIdentifier().equals("length")) return true; //$NON-NLS-1$
                if (name.getParent() instanceof ArrayAccess access && access.getArray() == name
                    && access.getIndex() instanceof NumberLiteral && readCell(access)) return true;
                shape(name.getParent() instanceof MethodInvocation call && !call.arguments().isEmpty()
                    && call.arguments().getFirst() == name && site.horner().resolveBinding().isEqualTo(call.resolveMethodBinding()));
                return true;
            }
        });
    }

    private static String emit(String source, Admission admission, Plan commonBase, JavaValueSourceSummary.Work work) {
        var site = admission.site(); var domain = admission.domain(); var names = new HashSet<String>();
        site.method().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(SimpleName name) { work.charge(name.getLength()); names.add(name.getIdentifier()); return true; }
        });
        String base = fresh(names, "mathCommonDenominator", work), inverse = fresh(names, "mathCommonInverse", work); //$NON-NLS-1$ //$NON-NLS-2$
        String square = fresh(names, "mathInverseSquare", work), cube = fresh(names, "mathInverseCube", work); //$NON-NLS-1$ //$NON-NLS-2$
        String type = domain.access().shape().type().getQualifiedName();
        var factors = commonBase.denominator(); StringBuilder computation = new StringBuilder();
        computation.append(generatedLine(type + " " + base + " = " + JavaQuadraticValueSource.construct(factors.getLast(), domain, work) + ";", work)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        for (int i = factors.size() - 2; i >= 0; i--) computation.append(generatedLine(base + " = " + base + "." //$NON-NLS-1$ //$NON-NLS-2$
            + site.operations().multiply().getName() + "(" + site.input() + ")." + site.operations().add().getName() + "(" //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            + JavaQuadraticValueSource.construct(factors.get(i), domain, work) + ");", work)); //$NON-NLS-1$
        String inside = text(source, site.locals().get(0).getParent()) + "\n" + text(source, site.locals().get(2).getParent()) + "\n" //$NON-NLS-1$ //$NON-NLS-2$
            + type + " " + inverse + " = " + base + "." + site.operations().inverse().getName() + "();\n" //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            + type + " " + square + " = " + inverse + "." + site.operations().square().getName() + "();\n" //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            + type + " " + cube + " = " + square + "." + site.operations().multiply().getName() + "(" + inverse + ");\n" //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
            + substitute(source, site.locals().get(4).getParent(), site.inverseX(), square) + "\n" //$NON-NLS-1$
            + substitute(source, site.locals().get(5).getParent(), site.inverseY(), cube) + "\n" + text(source, site.returned()); //$NON-NLS-1$
        computation.append(generatedLine("if (" + unitGuard(base, domain) + ") {", work)).append(inside).append("\n}\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        int body = site.method().getBody().getStartPosition(), first = site.start().getStartPosition(), end = body + site.method().getBody().getLength();
        return source.substring(body, first) + generatedLine("if (" + guard(admission, work) + ") {", work) + computation + "}\n// " //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            + JavaComputationExtractor.ORIGINAL_FALLBACK_MARKER + "\n" + source.substring(first, end); //$NON-NLS-1$
    }

    private static String guard(Admission admission, JavaValueSourceSummary.Work work) {
        var domain = admission.domain(); var conditions = new ArrayList<String>();
        for (var object : List.of(admission.site().input().getIdentifier(), admission.site().weight().getIdentifier()))
            valueGuard(object, domain, null, conditions);
        for (var constant : JavaQuadraticValueSource.statics(domain)) {
            work.charge(1);
            require(Modifier.isPublic(constant.field().getModifiers()) || constant.field().getDeclaringClass().isEqualTo(admission.site().owner().resolveBinding()),
                "QUADRATIC_VALUE_STATIC_ACCESS"); //$NON-NLS-1$
            if (constant.value() instanceof JavaValueSourceSummary.Scalar scalar) {
                String path = constant.path(); exact(path, conditions);
                conditions.add(path + ".equals(" + JavaQuadraticValueSource.literal(JavaFixedPowerConstant.scalar(scalar.expression(), work)) + ")"); //$NON-NLS-1$ //$NON-NLS-2$
            } else {
                var value = (JavaValueSourceSummary.Value) constant.value();
                var coefficient = new Coefficient(JavaFixedPowerConstant.scalar(JavaQuadraticValueSource.component(value, 0), work),
                    JavaFixedPowerConstant.scalar(JavaQuadraticValueSource.component(value, 1), work));
                valueGuard(constant.path(), domain, coefficient, conditions);
            }
        }
        // A completed static field can retain values captured during an earlier cyclic
        // initialization. Check the actual cells, not only today's static constants.
        for (int i = 0; i < admission.site().tables().size(); i++) {
            var table = admission.site().tables().get(i); var values = admission.coefficients().get(i);
            conditions.add(table.getName() + " != null && " + table.getName() + ".length == " + values.size()); //$NON-NLS-1$ //$NON-NLS-2$
            for (int j = 0; j < values.size(); j++) {
                work.charge(1); valueGuard(table.getName() + "[" + j + "]", domain, values.get(j), conditions); //$NON-NLS-1$ //$NON-NLS-2$
            }
        }
        return String.join(" && ", conditions); //$NON-NLS-1$
    }

    private static void valueGuard(String object, JavaQuadraticValueSource.Domain domain, Coefficient exact, List<String> conditions) {
        conditions.add("java.util.Objects.nonNull(" + object + ")"); //$NON-NLS-1$ //$NON-NLS-2$
        for (int i = 0; i < 2; i++) {
            String leaf = domain.access().leaf(object, i); exact(leaf, conditions);
            conditions.add(exact == null ? leaf + ".signum() >= 0 && " + leaf + ".compareTo(" + JavaQuadraticValueSource.literal(domain.modulus()) + ") < 0" //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                : leaf + ".equals(" + JavaQuadraticValueSource.literal(i == 0 ? exact.real() : exact.imaginary()) + ")"); //$NON-NLS-1$ //$NON-NLS-2$
        }
    }
    private static void exact(String value, List<String> conditions) {
        conditions.add("java.util.Objects.nonNull(" + value + ")"); //$NON-NLS-1$ //$NON-NLS-2$
        conditions.add(value + ".getClass() == java.math.BigInteger.class"); //$NON-NLS-1$
    }
    private static String unitGuard(String value, JavaQuadraticValueSource.Domain domain) {
        String real = domain.access().leaf(value, 0), imaginary = domain.access().leaf(value, 1);
        return real + ".multiply(" + real + ").add(" + imaginary + ".multiply(" + imaginary + ")).gcd(" //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            + JavaQuadraticValueSource.literal(domain.modulus()) + ").equals(" + JavaQuadraticValueSource.literal(BigInteger.ONE) + ")"; //$NON-NLS-1$ //$NON-NLS-2$
    }

    static boolean isRegion(VerifiedRegion region) { return region.proof() != null && SCHEMA.equals(region.proof().schemaRevision()); }
    static void verifyCombined(CompilationUnit ast, String source, VerifiedRegion region, List<Replacement> edits,
            MathCleanUpOptions options, SourceEnvironment environment, IProgressMonitor monitor, JavaValueSourceSummary.Work work) {
        int start = region.offset();
        for (var edit : edits) { work.charge(1); if (edit.offset() < region.offset()) start += edit.replacement().length() - edit.length(); }
        require(start >= 0 && start + region.replacement().length() <= source.length() && source.startsWith(region.replacement(), start),
            "QUADRATIC_VALUE_COMBINED_TEXT"); //$NON-NLS-1$
        try (var context = JavaSourceContext.open(ast, source, environment, monitor, options, work.remaining())) {
            JavaSourceContext.valueWork(ast, work);
            replay(ast, source, start, region.replacement().length(), region.original(), options, work);
            context.checkpoint().requireCurrent(); work.check();
        }
    }

    private static void replay(CompilationUnit ast, String source, int start, int length, String original,
            MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        var node = NodeFinder.perform(ast, start, length);
        shape(node instanceof Block && node.getStartPosition() == start && node.getLength() == length && node.getParent() instanceof MethodDeclaration);
        var block = (Block) node; var site = inspect(ast, (MethodDeclaration) block.getParent(), work);
        var admission = admit(ast, site, options, work); var domain = admission.domain();
        var body = block.statements(); shape(body.size() >= 8 && body.get(body.size() - 8) instanceof IfStatement);
        var guard = (IfStatement) body.get(body.size() - 8);
        shape(guard.getElseStatement() == null && guard.getThenStatement() instanceof Block);
        int fallback = site.start().getStartPosition();
        // The entire original prefix and fallback, including comments and exceptional paths, stay byte exact.
        String retained = source.substring(start, guard.getStartPosition()) + source.substring(fallback, start + length);
        shape(retained.equals(original));
        var statements = ((Block) guard.getThenStatement()).statements();
        shape(statements.size() >= 2 && statements.getLast() instanceof IfStatement);
        var base = declaration(statements.getFirst()); var coefficients = new ArrayList<Coefficient>();
        coefficients.add(JavaQuadraticValueSource.emittedCoefficient(base.getInitializer(), domain, work));
        for (int i = 1; i < statements.size() - 1; i++) {
            work.charge(1);
            shape(statements.get(i) instanceof ExpressionStatement && ((ExpressionStatement) statements.get(i)).getExpression() instanceof Assignment);
            var assignment = (Assignment) ((ExpressionStatement) statements.get(i)).getExpression();
            shape(assignment.getOperator() == Assignment.Operator.ASSIGN && same(assignment.getLeftHandSide(), base.resolveBinding()));
            var add = call(assignment.getRightHandSide(), 1); var multiply = call(add.getExpression(), 1);
            shape(add.resolveMethodBinding().isEqualTo(site.operations().add()) && multiply.resolveMethodBinding().isEqualTo(site.operations().multiply())
                && same(multiply.getExpression(), base.resolveBinding()) && same(argument(multiply, 0), site.input().resolveBinding()));
            coefficients.addFirst(JavaQuadraticValueSource.emittedCoefficient(argument(add, 0), domain, work));
        }
        var unit = (IfStatement) statements.getLast(); shape(unit.getElseStatement() == null && unit.getThenStatement() instanceof Block);
        shape(compact(unit.getExpression()).equals(compact(unitGuard(base.getName().getIdentifier(), domain)))
            && compact(guard.getExpression()).equals(compact(guard(admission, work))));
        verifyGuards(guard.getExpression(), unit.getExpression(), admission, base.resolveBinding(), work);
        var fast = ((Block) unit.getThenStatement()).statements(); shape(fast.size() == 8);
        var inverse = declaration(fast.get(2)); var square = declaration(fast.get(3)); var cube = declaration(fast.get(4));
        operation(inverse.getInitializer(), site.operations().inverse(), base.resolveBinding());
        operation(square.getInitializer(), site.operations().square(), inverse.resolveBinding());
        operation(cube.getInitializer(), site.operations().multiply(), square.resolveBinding(), inverse.resolveBinding());
        outputs(site, fast, square.resolveBinding(), cube.resolveBinding(), work);
        var schedule = new RationalDenominatorPlan(request(admission), new Plan(coefficients),
            List.of(new RationalDenominatorPlan.Invert(0), new RationalDenominatorPlan.Square(1), new RationalDenominatorPlan.Multiply(2, 1)), List.of(2, 3));
        var checked = RationalDenominatorSdk.verify(request(admission), schedule, work.budget(work.remaining(), options), work.token());
        work.charge(checked.work()); shape(checked.verified().isPresent());
    }

    private static void outputs(Site source, List<?> target, IVariableBinding square, IVariableBinding cube, JavaValueSourceSummary.Work work) {
        var bindings = new HashMap<String, IBinding>();
        for (int[] pair : new int[][] {{0, 0}, {2, 1}, {4, 5}, {5, 6}})
            bindings.put(source.locals().get(pair[0]).resolveBinding().getKey(), declaration(target.get(pair[1])).resolveBinding());
        var matcher = new ASTMatcher() {
            @Override public boolean match(SimpleName expected, Object other) {
                work.charge(1);
                if (!(other instanceof SimpleName actual) || !super.match(expected, actual) || expected.resolveBinding() == null || actual.resolveBinding() == null) return false;
                var binding = expected.resolveBinding(); return bindings.getOrDefault(binding.getKey(), binding).isEqualTo(actual.resolveBinding());
            }
            @Override public boolean match(MethodInvocation expected, Object other) {
                work.charge(1);
                if (expected == source.inverseX() || expected == source.inverseY())
                    return other instanceof SimpleName name && same(name, expected == source.inverseX() ? square : cube);
                return super.match(expected, other);
            }
        };
        for (int[] pair : new int[][] {{0, 0}, {2, 1}, {4, 5}, {5, 6}})
            shape(source.locals().get(pair[0]).getParent().subtreeMatch(matcher, target.get(pair[1])));
        shape(source.returned().subtreeMatch(matcher, target.getLast()));
    }

    private static void verifyGuards(Expression outer, Expression unit, Admission admission, IVariableBinding base, JavaValueSourceSummary.Work work) {
        var site = admission.site(); var domain = admission.domain();
        var locals = List.<IBinding>of(site.input().resolveBinding(), site.weight().resolveBinding());
        // Table null checks are replayed separately; the common guard verifier handles exact scalar/value projections.
        var permitted = new HashSet<String>(); locals.forEach(binding -> permitted.add(binding.getKey())); permitted.add(base.getKey());
        site.tables().forEach(binding -> permitted.add(binding.getKey()));
        JavaQuadraticValueSource.statics(domain).forEach(value -> permitted.add(value.field().getKey()));
        for (Expression expression : List.of(outer, unit)) expression.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(SimpleName name) {
                if (name.getParent() instanceof QualifiedName field && field.getName() == name
                    && site.tables().stream().anyMatch(table -> length(field, table))) return true;
                if (name.resolveBinding() instanceof IVariableBinding variable) shape(permitted.contains(variable.getKey()));
                return true;
            }
            @Override public boolean visit(TypeLiteral literal) { shape(big(literal.getType().resolveBinding())); return true; }
            @Override public boolean visit(ClassInstanceCreation creation) {
                shape(big(creation.resolveTypeBinding()) && creation.getAnonymousClassDeclaration() == null && creation.getExpression() == null
                    && creation.arguments().size() == 1 && creation.arguments().getFirst() instanceof StringLiteral); return true;
            }
            @Override public boolean visit(MethodInvocation call) {
                var binding = call.resolveMethodBinding(); shape(binding != null && !binding.isRecovered());
                if (JavaValueGuardBindings.nonNull(binding)) return true;
                if (domain.access().getters().stream().anyMatch(getter -> getter.isEqualTo(binding))) return true;
                if (!binding.getDeclaringClass().isFromSource() && binding.getDeclaringClass().getQualifiedName().equals("java.lang.Object") && binding.getName().equals("getClass") //$NON-NLS-1$ //$NON-NLS-2$
                    && call.getExpression() != null && big(call.getExpression().resolveTypeBinding()) && call.arguments().isEmpty()) return true;
                shape(big(binding.getDeclaringClass()) && !Modifier.isStatic(binding.getModifiers())
                    && (JavaValueUseProof.scalarOriginMethod(binding) || binding.getName().equals("gcd") //$NON-NLS-1$
                        && binding.getParameterTypes().length == 1 && big(binding.getParameterTypes()[0])));
                return true;
            }
        });
        JavaValueGuardBindings.verifyNonNullCalls(outer, work);
    }

    private static void operation(Expression expression, IMethodBinding method, IVariableBinding receiver, IVariableBinding... operands) {
        var call = call(expression, operands.length); shape(call.resolveMethodBinding().isEqualTo(method) && same(call.getExpression(), receiver));
        for (int i = 0; i < operands.length; i++) shape(same(argument(call, i), operands[i]));
    }
    private static RationalDenominatorSearch.Request request(Admission admission) {
        return new RationalDenominatorSearch.Request(admission.coefficients().get(1), admission.coefficients().get(3), admission.domain().modulus());
    }
    private static void onlyUses(Block body, IVariableBinding binding, Set<? extends Expression> expected, JavaValueSourceSummary.Work work) {
        body.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(SimpleName name) { shape(name.isDeclaration() || !same(name, binding) || expected.contains(name)); return true; }
        });
    }
    private static boolean readCell(ArrayAccess access) {
        ASTNode cell = access;
        while (cell.getParent() instanceof ParenthesizedExpression parentheses) cell = parentheses;
        return !(cell.getParent() instanceof Assignment assignment && assignment.getLeftHandSide() == cell)
            && !(cell.getParent() instanceof PrefixExpression) && !(cell.getParent() instanceof PostfixExpression);
    }
    private static MethodInvocation call(Expression expression, int arity) { shape(expression instanceof MethodInvocation); var call = (MethodInvocation) expression; shape(call.arguments().size() == arity && call.resolveMethodBinding() != null && !call.resolveMethodBinding().isRecovered()); return call; }
    private static VariableDeclarationFragment declaration(Object statement) { shape(statement instanceof VariableDeclarationStatement); var declaration = (VariableDeclarationStatement) statement; shape(declaration.fragments().size() == 1); var fragment = (VariableDeclarationFragment) declaration.fragments().getFirst(); shape(fragment.resolveBinding() != null && fragment.getInitializer() != null); return fragment; }
    private static IVariableBinding parameter(MethodDeclaration method, int i) { return ((SingleVariableDeclaration) method.parameters().get(i)).resolveBinding(); }
    private static IVariableBinding variable(Expression expression) { return JavaValueSourceSummary.variable(expression); }
    private static boolean same(Expression expression, IBinding binding) { return expression instanceof SimpleName name && binding != null && binding.isEqualTo(name.resolveBinding()); }
    private static boolean length(Expression expression, IVariableBinding array) { return expression instanceof QualifiedName name && name.getName().getIdentifier().equals("length") && same(name.getQualifier(), array); } //$NON-NLS-1$
    private static boolean binary(InfixExpression expression, InfixExpression.Operator operator) { return expression.getOperator() == operator && !expression.hasExtendedOperands(); }
    private static boolean number(Expression expression, int n) { return expression instanceof NumberLiteral && Integer.valueOf(n).equals(expression.resolveConstantExpressionValue()); }
    private static Expression argument(MethodInvocation call, int i) { return (Expression) call.arguments().get(i); }
    private static boolean big(ITypeBinding type) { return type != null && !type.isFromSource() && !type.isNested() && !type.isRecovered() && type.getBinaryName().equals("java.math.BigInteger"); } //$NON-NLS-1$
    private static String fresh(Set<String> names, String name, JavaValueSourceSummary.Work work) {
        while (true) { work.charge(name.length()); if (names.add(name)) return name; name += "_"; } //$NON-NLS-1$
    }
    /** These generated lines contain only identifier names and decimal BigInteger string literals. */
    private static String generatedLine(String line, JavaValueSourceSummary.Work work) {
        work.charge(line.length()); int literals = 0;
        for (int i = 0; i < line.length(); i++) if (line.charAt(i) == '"') literals++;
        var result = new StringBuilder(line);
        for (int i = 1; i <= literals / 2; i++) result.append(" //$NON-NLS-").append(i).append('$'); //$NON-NLS-1$
        return result.append('\n').toString();
    }
    private static boolean overlap(int a, int length, int b, int otherLength) { return a < (long) b + otherLength && b < (long) a + length; }
    private static String compact(Object value) { return value.toString().replaceAll("\\s+", ""); } //$NON-NLS-1$ //$NON-NLS-2$
    private static String text(String source, ASTNode node) { return source.substring(node.getStartPosition(), node.getStartPosition() + node.getLength()); }
    private static String substitute(String source, ASTNode node, ASTNode changed, String replacement) { return source.substring(node.getStartPosition(), changed.getStartPosition()) + replacement + source.substring(changed.getStartPosition() + changed.getLength(), node.getStartPosition() + node.getLength()); }
    private static void shape(boolean admitted) { if (!admitted) throw new UnsupportedShape(); }
    private static final class UnsupportedShape extends IllegalArgumentException { private static final long serialVersionUID = 1L; }
}
