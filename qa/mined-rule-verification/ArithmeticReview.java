/* SPDX-License-Identifier: EPL-2.0 */
import static de.regelsuche.sdk.optimization.JavaExpressions.operation;
import static de.regelsuche.sdk.optimization.NumericKind.INT;
import static de.regelsuche.sdk.optimization.NumericOperation.ADD;
import static de.regelsuche.sdk.optimization.NumericOperation.MULTIPLY;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.InfixExpression;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.eclipse.jdt.core.dom.PrimitiveType;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.sandbox.mining.core.candidate.CandidateVerifier;
import org.sandbox.mining.core.candidate.MiningCandidate;

import com.google.gson.GsonBuilder;
import com.google.gson.Strictness;

import de.regelsuche.ast.Expr;
import de.regelsuche.ast.VariableExpr;
import de.regelsuche.sdk.optimization.CancellationToken;
import de.regelsuche.sdk.optimization.CheckedPolicy;
import de.regelsuche.sdk.optimization.ComputationOptimizer;
import de.regelsuche.sdk.optimization.OptimizationBudget;
import de.regelsuche.sdk.optimization.OptimizationGoal;
import de.regelsuche.sdk.optimization.OptimizationRequest;
import de.regelsuche.sdk.optimization.OptimizationResult;
import de.regelsuche.sdk.optimization.SafetyProfile;
import de.regelsuche.sdk.optimization.SourceEvaluationTrace;
import de.regelsuche.sdk.optimization.VerificationResult;
import de.regelsuche.search.program.JointComputationPlan;

/** An opt-in second opinion on one stored edit. Never installs the rule or changes its status. */
public final class ArithmeticReview {
    enum Verdict { NO_EVIDENCE, REJECTED_EXAMPLES, UNSUPPORTED, NO_CANDIDATE, DIFFERENT_EDIT, UNVERIFIED, VERIFIED_EXAMPLE }

    private ArithmeticReview() {}

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("Expected one MiningCandidate JSON file");
        }
        var result = review(load(Path.of(args[0])));
        System.out.println(result);
        if (result != Verdict.VERIFIED_EXAMPLE) {
            System.exit(1);
        }
    }

    static MiningCandidate load(Path path) throws IOException {
        try (var reader = Files.newBufferedReader(path)) {
            var json = new GsonBuilder().setStrictness(Strictness.STRICT).create();
            return json.fromJson(reader, MiningCandidate.class);
        }
    }

    static Verdict review(MiningCandidate candidate) {
        if (candidate == null || candidate.getSourceEvidence() == null) {
            return Verdict.NO_EVIDENCE;
        }
        var examples = new CandidateVerifier().verify(candidate);
        if (!examples.successful()) {
            return Verdict.REJECTED_EXAMPLES;
        }
        var evidence = candidate.getSourceEvidence();
        Calculation before;
        Calculation after;
        try {
            before = read(candidate.getBeforeExample(), evidence.before());
            after = read(candidate.getAfterExample(), evidence.after());
        } catch (IllegalArgumentException ex) {
            return Verdict.UNSUPPORTED;
        }
        if (!before.context().equals(after.context()) || !before.names().equals(after.names())) {
            return Verdict.UNSUPPORTED;
        }

        var type = INT.type();
        var names = before.names();
        var inputs = Map.of(names.get(0), type, names.get(1), type, names.get(2), type);
        var plan = new JointComputationPlan(inputs, Map.of(), List.of(
                new JointComputationPlan.Output("answer", type, before.value())));
        var request = new OptimizationRequest(plan, SourceEvaluationTrace.fromPlan(plan),
                Set.of(INT), ComputationOptimizer.SEMANTICS_REVISION, Set.of(), SafetyProfile.PRESERVE_JAVA,
                OptimizationGoal.LOWER_ESTIMATED_RUNTIME, OptimizationBudget.DEFAULT, CheckedPolicy.NONE);
        var optimizer = new ComputationOptimizer();
        if (!(optimizer.optimize(request, CancellationToken.NONE) instanceof OptimizationResult.Candidate proposal)) {
            return Verdict.NO_CANDIDATE;
        }
        if (!proposal.plan().outputExpressions().equals(List.of(after.value()))) {
            return Verdict.DIFFERENT_EDIT;
        }
        return optimizer.reverify(request, proposal, CancellationToken.NONE) instanceof VerificationResult.Verified
                ? Verdict.VERIFIED_EXAMPLE : Verdict.UNVERIFIED;
    }

    private record Calculation(List<String> names, String context, Expr value) {}

    private static Calculation read(String source, String span) {
        var parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setSource(source.toCharArray());
        var unit = (CompilationUnit) parser.createAST(null);
        if (unit.getProblems().length != 0 || unit.types().size() != 1
                || !(unit.types().getFirst() instanceof TypeDeclaration owner)
                || owner.bodyDeclarations().size() != 1 || owner.getMethods().length != 1) {
            throw new IllegalArgumentException("Expected a single method");
        }
        var method = owner.getMethods()[0];
        if (!(method.getReturnType2() instanceof PrimitiveType result) || result.getPrimitiveTypeCode() != PrimitiveType.INT
                || method.getExtraDimensions() != 0 || method.parameters().size() != 3 || method.getBody() == null
                || method.getBody().statements().size() != 1
                || !(method.getBody().statements().getFirst() instanceof ReturnStatement statement)) {
            throw new IllegalArgumentException("Expected an int calculation");
        }
        var names = new ArrayList<String>();
        for (Object parameter : method.parameters()) {
            var input = (SingleVariableDeclaration) parameter;
            if (!(input.getType() instanceof PrimitiveType type) || type.getPrimitiveTypeCode() != PrimitiveType.INT
                    || !Modifier.isFinal(input.getModifiers()) || input.isVarargs() || input.getExtraDimensions() != 0) {
                throw new IllegalArgumentException("Expected final int parameters");
            }
            names.add(input.getName().getIdentifier());
        }
        var expression = statement.getExpression();
        int start = expression.getStartPosition();
        int end = start + expression.getLength();
        if (!source.substring(start, end).equals(span)) {
            throw new IllegalArgumentException("The hunk must identify the entire returned expression");
        }
        return new Calculation(names, source.substring(0, start) + "#" + source.substring(end), translate(expression, names));
    }

    private static Expr translate(Expression expression, List<String> names) {
        if ((expression.getFlags() & (ASTNode.MALFORMED | ASTNode.RECOVERED)) == 0) {
            if (expression instanceof ParenthesizedExpression group) {
                return translate(group.getExpression(), names);
            }
            if (expression instanceof SimpleName name && names.contains(name.getIdentifier())) {
                return new VariableExpr(name.getIdentifier());
            }
            if (expression instanceof InfixExpression binary && !binary.hasExtendedOperands()
                    && (binary.getOperator() == InfixExpression.Operator.PLUS
                            || binary.getOperator() == InfixExpression.Operator.TIMES)) {
                return operation(INT, binary.getOperator() == InfixExpression.Operator.PLUS ? ADD : MULTIPLY,
                        translate(binary.getLeftOperand(), names), translate(binary.getRightOperand(), names));
            }
        }
        throw new IllegalArgumentException("Unsupported Java expression");
    }
}
