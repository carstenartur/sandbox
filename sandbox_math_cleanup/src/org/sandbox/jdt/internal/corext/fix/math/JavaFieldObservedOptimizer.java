/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaGuardedFieldSource.*;
import static org.sandbox.jdt.internal.corext.fix.math.JavaFieldCallSite.text;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jdt.core.dom.*;
import org.sandbox.jdt.internal.corext.fix.math.MathematicalAnalysis.*;
import de.regelsuche.math.algorithms.modular.QuadraticRootObservation;
import de.regelsuche.math.algorithms.modular.QuadraticRootSearch;
import de.regelsuche.sdk.optimization.power.QuadraticRootSdk;

/** Builds and independently replays a source-dependent downstream observation specialization. */
final class JavaFieldObservedOptimizer {
    private JavaFieldObservedOptimizer() {}

    static boolean propose(CompilationUnit ast, String source, MethodDeclaration scalar, int selection, int length,
            MathCleanUpOptions options, Map<String,String> compiler, SourceEnvironment environment, IProgressMonitor monitor,
            List<Replacement> edits, List<VerifiedRegion> evidence, List<Diagnostic> diagnostics, JavaValueSourceSummary.Work work) {
        if (!Modifier.isStatic(scalar.getModifiers()) || Modifier.isSynchronized(scalar.getModifiers())
                || scalar.resolveBinding().getReturnType().isPrimitive() || !scalar.resolveBinding().getReturnType().isClass()) return false;
        var calls = JavaFieldCallSite.locate(scalar, -1, 0, work);
        if (calls.size() > 8) return false;
        for (var call : calls) {
            for (var observer : JavaFieldOutParameter.observers(call, work)) {
                if (!JavaFieldCallSite.overlaps(observer.caller(), selection, length)
                        || edits.stream().anyMatch(edit -> JavaFieldCallSite.overlaps(observer.caller(), edit.offset(), edit.length()))) continue;
                for (boolean swap : List.of(false, true)) {
                    try {
                        var site = new JavaGuardedFieldSource(ast, source, scalar, false, swap, work);
                        String prefix = "mathObserver";
                        while (source.contains(prefix) || JavaFieldCallSite.identifierUsesPrefix(site, prefix)) {
                            work.charge(source.length()); prefix += "X";
                        }
                        var bound = JavaFieldCallSite.bind(site, call.caller(), call.statement(), call.call());
                        var emitted = new JavaFieldObservedProgram(site, bound, observer, prefix);
                        var facts = JavaFieldGuardFacts.forNormalization(site, bound);
                        var expected = JavaGuardedFieldOptimizer.normalizedContract(site);
                        var found = JavaGuardedFieldOptimizer.search(expected, options, work);
                        if (found.certificate().isEmpty()) continue;
                        String id = identity(site, bound, observer);
                        var certificate = found.certificate().orElseThrow();
                        authorize(site, id, certificate, options);
                        var raw = JavaGuardedFieldOptimizer.search(JavaFieldExactArms.exactContract(expected), options, work);
                        var exact = raw.certificate().orElse(null);
                        var arms = JavaFieldExactArms.verify(expected,certificate,exact,options,work);
                        var lowered = emitted.lower(certificate.program(), facts, arms);
                        String original = text(source, observer.caller()), replacement = lowered.replacement();
                        int start = observer.caller().getStartPosition();
                        work.charge(replacement.length());
                        var anchor = JavaSourceRewritePlan.captureNode(observer.caller(), source);
                        var rewrite = new JavaSourceRewritePlan("Source.java", MathematicalAnalysis.digest(source), source.length(),
                                start, original.length(), List.of(anchor), List.of(), Map.of("observer", List.of(anchor.id())),
                                lowered.changes());
                        rewrite.resolve(ast, source);
                        var record = new FieldRootEvidence.Observation(key(call.caller().resolveBinding()), text(source, call.caller()),
                                key(observer.caller().resolveBinding()), id, exact);
                        var proof = new FieldRootEvidence(certificate, key(scalar.resolveBinding()), key(site.sink.resolveMethodBinding()), prefix, "",
                                swap, MathematicalAnalysis.digest(text(source, scalar)), List.copyOf(site.definitions), List.of(),
                                JavaSourceContext.receipts(ast), found.work() + raw.work(), found.candidates() + raw.candidates(), null, record);
                        var region = new VerifiedRegion(start, original.length(), null, null, original, replacement, null, rewrite,
                                null, null, null, null, null, null, null, null, proof);
                        String output = source.substring(0,start) + replacement + source.substring(start + original.length());
                        var after = MathematicalAnalysis.checkGeneratedSource(ast, source, output, compiler, options.targetJava(), monitor,
                                environment, GeneratedSourceDiagnostics.edits(rewrite));
                        verify(after, output, region, start, options, environment, monitor, work);
                        String message = "Both root orientations are checked at the complete receiver representation. Disagreement executes the exact scalar source.";
                        edits.add(new Replacement(start, original.length(), replacement, message));
                        evidence.add(region);
                        diagnostics.add(new Diagnostic("VERIFIED_FIELD_OBSERVATION", message, start, original.length(), Stage.PROOF));
                        return true;
                    } catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
                    catch (IllegalArgumentException | ArithmeticException unproven) {
                        diagnostics.add(new Diagnostic("FIELD_OBSERVATION_UNAVAILABLE", unproven.getMessage(),
                                observer.normalization().getStartPosition(), observer.normalization().getLength(), Stage.SOURCE));
                    }
                }
            }
        }
        return false;
    }

    static void verify(CompilationUnit generated, String source, VerifiedRegion region, int start,
            MathCleanUpOptions options, SourceEnvironment env, IProgressMonitor monitor, JavaValueSourceSummary.Work work) {
        require(options.rootObserverGuard());
        var proof = region.fieldRoot();
        String replacement = region.replacement();
        require(source.startsWith(replacement, start));
        var producer = requireType(generated.findDeclaringNode(proof.observer().producerKey()), MethodDeclaration.class);
        String restored = source;
        if (!text(source, producer).equals(proof.observer().producerSource())) {
            // A whole-unit Apply may independently specialize the observable raw producer for its other
            // callers. Remove only a fully replayed exact-pair candidate to recover the original binding.
            try (var context = JavaSourceContext.open(generated, source, env, monitor, options, work.remaining())) {
                JavaSourceContext.valueWork(generated, work);
                var scalar = requireType(generated.findDeclaringNode(proof.methodKey()), MethodDeclaration.class);
                require(matchesExactProducer(generated, source, producer, scalar, proof.observer().producerSource(), options, work));
                context.checkpoint().requireCurrent();
            }
            int at = producer.getStartPosition(), end = at + producer.getLength();
            require(end <= start || at >= start + replacement.length());
            restored = source.substring(0, at) + proof.observer().producerSource() + source.substring(end);
            if (at < start) start += proof.observer().producerSource().length() - producer.getLength();
        }
        String before = restored.substring(0,start) + region.original() + restored.substring(start + replacement.length());
        work.charge(before.length() + (long)source.length());
        var original = MathematicalAnalysis.parseSource(generated, before, MathematicalAnalysis.compilerOptions(generated,env),
                options.targetJava(), monitor, env);
        require(Arrays.stream(original.getProblems()).noneMatch(p -> p.isError()));
        try (var local = JavaSourceContext.open(original, before, env, monitor, options, work.remaining())) {
            JavaSourceContext.valueWork(original, work);
            var root = requireType(original.findDeclaringNode(proof.methodKey()), MethodDeclaration.class);
            require(MathematicalAnalysis.digest(text(before, root)).equals(proof.methodHash()));
            var site = new JavaGuardedFieldSource(original, before, root, false, proof.swappedInputs(), work);
            require(key(site.sink.resolveMethodBinding()).equals(proof.sinkKey()));
            var code = proof.observer();
            for (var call : JavaFieldCallSite.locate(root, -1, 0, work)) {
                if (!key(call.caller().resolveBinding()).equals(code.producerKey())) continue;
                var scalar = JavaFieldCallSite.bind(site, call.caller(), call.statement(), call.call());
                for (var observer : JavaFieldOutParameter.observers(scalar, work)) {
                    if (!key(observer.caller().resolveBinding()).equals(code.observerKey()) || observer.caller().getStartPosition() != start) continue;
                    var emitter = new JavaFieldObservedProgram(site, scalar, observer, proof.prefix());
                    var facts = JavaFieldGuardFacts.forNormalization(site, scalar);
                    String id = identity(site, scalar, observer);
                    require(code.observerIdentity().equals(id) && proof.bindings().equals(List.copyOf(site.definitions))
                            && proof.dependencies().containsAll(local.checkpoint().receipts()));
                    authorize(site, id, proof.certificate(), options);
                    var arms = JavaFieldExactArms.verify(JavaGuardedFieldOptimizer.normalizedContract(site), proof.certificate(),
                            code.exactAlternative(), options, work);
                    require(emitter.emit(proof.certificate().program(), facts, arms).equals(replacement));
                    JavaFieldObserverBindings.verify(emitter, generated, source, proof.certificate().program(), facts, arms);
                    local.checkpoint().requireCurrent();
                    return;
                }
            }
            throw unavailable();
        }
    }

    private static boolean matchesExactProducer(CompilationUnit unit, String source, MethodDeclaration producer,
            MethodDeclaration scalar, String original, MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        var statements = producer.getBody().statements();
        for (int i = 1; i < statements.size(); i++) {
            work.charge(1);
            var statement = (Statement)statements.get(i);
            if (!(statements.get(i - 1) instanceof VariableDeclarationStatement declaration) || declaration.fragments().size() != 1
                    || !(declaration.fragments().getFirst() instanceof VariableDeclarationFragment temp)
                    || !(temp.getInitializer() instanceof MethodInvocation attempt)
                    || !(JavaFieldCallSite.destination(statement) instanceof ConditionalExpression choice)
                    || !(choice.getElseExpression() instanceof MethodInvocation fallback)
                    || !(choice.getThenExpression() instanceof SimpleName value) || !temp.resolveBinding().isEqualTo(value.resolveBinding())
                    || !(choice.getExpression() instanceof InfixExpression test) || test.hasExtendedOperands()
                    || test.getOperator() != InfixExpression.Operator.NOT_EQUALS || !(test.getRightOperand() instanceof NullLiteral)
                    || !(test.getLeftOperand() instanceof SimpleName reference) || !temp.resolveBinding().isEqualTo(reference.resolveBinding())
                    || !JavaFieldCallSite.matches(scalar, fallback)
                    || !JavaFieldCallOptimizer.isEmittedCandidate(unit, source, scalar, producer, declaration, statement, attempt, fallback, options, work))
                continue;
            String recovered = source.substring(producer.getStartPosition(), declaration.getStartPosition())
                    + source.substring(statement.getStartPosition(), choice.getStartPosition()) + text(source, fallback)
                    + source.substring(choice.getStartPosition() + choice.getLength(), producer.getStartPosition() + producer.getLength());
            if (recovered.equals(original)) return true;
        }
        return false;
    }

    private static String identity(JavaGuardedFieldSource site, JavaFieldCallSite inner, JavaFieldOutParameter.Observer out) {
        return JavaFieldNormalizationSite.identity(JavaFieldNormalizationSite.rootIdentity(site), key(inner.caller().resolveBinding()),
                text(site.source, inner.caller()), key(out.caller().resolveBinding()), text(site.source, out.caller()),
                String.join("|", site.definitions), String.join("|", site.dependencies().stream()
                        .map(JavaSourceContext.Receipt::sha256).sorted().toList()));
    }

    private static void authorize(JavaGuardedFieldSource site, String id, QuadraticRootSearch.Certificate cert, MathCleanUpOptions options) {
        var work = site.work;
        var result = QuadraticRootSdk.prepareObservation(JavaGuardedFieldOptimizer.normalizedContract(site), id,
                new QuadraticRootObservation.Certificate(cert, id), work.budget(work.remaining(), options), work);
        work.charge(result.work());
        require(result.plan().isPresent() && result.plan().orElseThrow().program().equals(cert.program()));
    }
}
