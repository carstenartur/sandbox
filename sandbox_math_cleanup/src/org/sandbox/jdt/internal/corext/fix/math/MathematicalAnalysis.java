/*
 * Copyright (c) 2026 Carsten Hammer.
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 at https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.internal.corext.fix.math;

import de.regelsuche.sdk.optimization.CancellationToken;
import de.regelsuche.sdk.optimization.CandidateRanking;
import de.regelsuche.sdk.optimization.CheckedPolicy;
import de.regelsuche.sdk.optimization.ComputationOptimizer;
import de.regelsuche.sdk.optimization.ComputationExplanations;
import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.OptimizationGoal;
import de.regelsuche.sdk.optimization.OptimizationBudget;
import de.regelsuche.sdk.optimization.OptimizationRequest;
import de.regelsuche.sdk.optimization.OptimizationResult;
import de.regelsuche.sdk.optimization.SafetyProfile;
import de.regelsuche.sdk.optimization.VerificationEvidence;
import de.regelsuche.sdk.optimization.OptimizationResult.BudgetExceeded;
import de.regelsuche.sdk.optimization.OptimizationResult.Candidate;
import de.regelsuche.sdk.optimization.OptimizationResult.CostAssessment;
import de.regelsuche.sdk.optimization.OptimizationResult.NoImprovement;
import de.regelsuche.sdk.optimization.RuntimeObligations.GuardKind;
import de.regelsuche.sdk.optimization.VerificationResult.Verified;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.stream.Collectors;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.ProgressMonitorWrapper;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.ASTMatcher;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.AbstractTypeDeclaration;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.NodeFinder;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.VariableDeclarationStatement;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.MultiTextEdit;
import org.eclipse.text.edits.ReplaceEdit;
import org.eclipse.text.edits.TextEdit;

public final class MathematicalAnalysis {
   private MathematicalAnalysis() {
   }

   /** Prepares source-proved ordered traces for measurement, including large expansions
    * rejected by automatic cleanup selection. This is not a performance recommendation.
    */
   public static Analysis prepareOrderedPowerCandidates(CompilationUnit ast, String source, MathCleanUpOptions options,
         IProgressMonitor monitor, SourceEnvironment environment) {
      Objects.requireNonNull(ast); Objects.requireNonNull(source); Objects.requireNonNull(options);
      Map<String,String> compiler = compilerOptions(ast, environment);
      var replacements = new ArrayList<Replacement>(); var evidence = new ArrayList<VerifiedRegion>();
      var diagnostics = new ArrayList<Diagnostic>();
      if (!options.enabled()) return new Analysis(replacements, diagnostics, digest(source), compiler, evidence);
      var work = new JavaValueSourceSummary.Work(options.workBudget(), options, () -> monitor != null && monitor.isCanceled());
      try (var context = JavaSourceContext.open(ast, source, environment, monitor, options)) {
         if (!matchesAstSource(ast, source, compiler, options.targetJava(), work::charge, monitor))
            throw new IllegalArgumentException("STALE_AST_SOURCE"); //$NON-NLS-1$
         JavaOrderedPowerOptimizer.optimize(ast, source, options, monitor, -1, 0, compiler, environment,
               replacements, evidence, diagnostics, work, true);
         var dependencies = context.checkpoint(); dependencies.requireCurrent(); work.check();
         var result = new Analysis(replacements, diagnostics, digest(source), compiler, evidence, List.of(), dependencies);
         if (!replacements.isEmpty()) {
            var document = new Document(source); var edit = result.newEdit();
            var changes = GeneratedSourceDiagnostics.edits(edit);
            try { edit.apply(document); } catch (BadLocationException failure) { throw new IllegalArgumentException(failure); }
            work.charge(4L * source.length() + 4L * document.getLength());
            var after = checkGeneratedSource(ast, source, document.get(), compiler, options.targetJava(), monitor, environment, changes);
            for (var region : evidence)
               JavaOrderedPowerOptimizer.verifyCombined(ast, after, document.get(), region, replacements, options, work);
         }
         dependencies.requireCurrent(); work.check(); return result;
      }
   }

   /**
    * One constrained fresh pass for whole primitive sums exposed by a preceding
    * verified stream fusion. Never revisits scalar expressions or generated loops.
    * The caller reserves this entire allowance from its transaction budget.
    */
   public static Analysis analyzeFreshSums(CompilationUnit ast, String source, MathCleanUpOptions options,
         IProgressMonitor monitor, List<? extends org.eclipse.jdt.core.ISourceRange> envelopes) {
      return analyzeFreshIterations(ast, source, options, monitor, envelopes, false);
   }

   /** Only independently replayed tail-loop envelopes enter the existing iteration proofs. */
   public static Analysis analyzeTailLoops(CompilationUnit ast, String source, MathCleanUpOptions options,
         IProgressMonitor monitor, List<? extends org.eclipse.jdt.core.ISourceRange> envelopes) {
      if (!options.enabled() || !options.tailRecursion() || options.safety() != SafetyProfile.PRESERVE_JAVA
            || options.mathematicalOptIn() || options.goal() != OptimizationGoal.LOWER_ESTIMATED_RUNTIME)
         throw new IllegalArgumentException("TAIL_ITERATION_PROFILE_REQUIRED"); //$NON-NLS-1$
      return analyzeFreshIterations(ast, source, options, monitor, envelopes, true);
   }

   private static Analysis analyzeFreshIterations(CompilationUnit ast, String source, MathCleanUpOptions options,
         IProgressMonitor monitor, List<? extends org.eclipse.jdt.core.ISourceRange> envelopes, boolean loops) {
      if (envelopes.size() > 8) throw new IllegalArgumentException("TOO_MANY_FRESH_SUMS"); //$NON-NLS-1$
      Map<String,String> compiler = ast.getJavaElement() == null ? Map.of() : ast.getJavaElement().getJavaProject().getOptions(true);
      var replacements = new ArrayList<Replacement>(); var evidence = new ArrayList<VerifiedRegion>();
      var diagnostics = new ArrayList<Diagnostic>(); long remaining = options.workBudget();
      CancellationToken token = cancellation(monitor, options);
      try (var context = JavaSourceContext.open(ast, source, null, monitor, options)) {
         var preparation = new JavaLoopInvariantAnalysis.Work(remaining, token);
         if (!matchesAstSource(ast, source, compiler, options.targetJava(), loops ? preparation::charge : null, monitor))
            throw new IllegalArgumentException("STALE_AST_SOURCE"); //$NON-NLS-1$
         remaining -= preparation.used;
         for (var envelope : envelopes) {
            if (token.isCancelled()) throw new OperationCanceledException();
            var node = NodeFinder.perform(ast, envelope.getOffset(), envelope.getLength());
            boolean admitted = loops ? node instanceof org.eclipse.jdt.core.dom.ForStatement || node instanceof org.eclipse.jdt.core.dom.WhileStatement
                  : node instanceof MethodInvocation call && call.getName().getIdentifier().equals("sum") && call.arguments().isEmpty(); //$NON-NLS-1$
            if (!admitted || node.getStartPosition() != envelope.getOffset() || node.getLength() != envelope.getLength())
               throw new IllegalArgumentException("FRESH_SUM_ENVELOPE_DIFFERS"); //$NON-NLS-1$
            remaining = JavaFiniteSumOptimizer.optimize(ast, source, options, monitor, envelope.getOffset(), envelope.getLength(),
                  compiler, null, replacements, evidence, diagnostics, remaining - context.takeWork());
            remaining = JavaRuntimeIterationOptimizer.optimize(ast, source, options, monitor, envelope.getOffset(), envelope.getLength(),
                  compiler, null, replacements, evidence, diagnostics, remaining - context.takeWork());
         }
         if (replacements.stream().anyMatch(edit -> envelopes.stream().noneMatch(range ->
               range.getOffset() == edit.offset() && range.getLength() == edit.length())))
            throw new IllegalArgumentException("FRESH_SUM_ESCAPED_ENVELOPE"); //$NON-NLS-1$
         var result = new Analysis(replacements, diagnostics, digest(source), compiler, evidence);
         if (replacements.size() > 1) {
            var document = new Document(source);
            var combinedEdit = result.newEdit();
            var diagnosticEdits = GeneratedSourceDiagnostics.edits(combinedEdit);
            try { combinedEdit.apply(document); }
            catch (BadLocationException failure) { throw new IllegalArgumentException(failure); }
            long replayPreparation = 4L * source.length() + 4L * document.getLength();
            if (replayPreparation > remaining) throw new IllegalArgumentException("FRESH_SUM_BUDGET_EXCEEDED"); //$NON-NLS-1$
            remaining -= replayPreparation;
            String generated = document.get();
            var after = checkGeneratedSource(ast, source, generated, compiler, options.targetJava(), monitor, null, diagnosticEdits);
            for (var receipt : evidence) {
               if (remaining < 1) throw new IllegalArgumentException("FRESH_SUM_BUDGET_EXCEEDED"); //$NON-NLS-1$
               if (receipt.finiteSum() != null) {
                  long allowance = Math.min(40000, remaining / 2); remaining -= 2 * allowance;
                  JavaFiniteSumOptimizer.verify(ast, after, source, generated, receipt, replacements, options, allowance, token);
               } else remaining -= JavaRuntimeIterationOptimizer.verify(ast, after, source, generated, receipt,
                     replacements, options, remaining, token);
            }
         }
         if (token.isCancelled()) throw new OperationCanceledException();
         var dependencies = context.checkpoint(); dependencies.requireCurrent();
         return new Analysis(replacements, diagnostics, digest(source), compiler, evidence, List.of(), dependencies);
      } catch (JavaLoopInvariantAnalysis.Limit exhausted) {
         if (token.isCancelled()) throw new OperationCanceledException();
         throw new IllegalArgumentException("FRESH_SUM_BUDGET_EXCEEDED", exhausted); //$NON-NLS-1$
      }
   }

   public static MathematicalAnalysis.Analysis analyze(CompilationUnit ast, String source, MathCleanUpOptions options, IProgressMonitor progress, int selectionOffset, int selectionLength) {
      return analyze(ast, source, options, progress, selectionOffset, selectionLength, null);
   }

   public static MathematicalAnalysis.Analysis analyze(
      CompilationUnit ast, String source, MathCleanUpOptions options, IProgressMonitor progress, int selectionOffset, int selectionLength, MathematicalAnalysis.SourceEnvironment environment
   ) {
      return analyze(ast, source, options, progress, selectionOffset, selectionLength, environment, List.of());
   }

   /** Protected source envelopes are admission barriers, never proposed edits or proof receipts. */
   public static Analysis analyze(CompilationUnit ast, String source, MathCleanUpOptions options,
         IProgressMonitor progress, int selectionOffset, int selectionLength, SourceEnvironment environment,
         List<? extends org.eclipse.jdt.core.ISourceRange> protectedRegions) {
      Objects.requireNonNull(ast);
      Objects.requireNonNull(source);
      Objects.requireNonNull(options);
      IProgressMonitor original = progress == null ? new NullProgressMonitor() : progress;
      var work = new JavaValueSourceSummary.Work(options.workBudget(), options, () -> isCancelled(original));
      var monitor = new RequestMonitor(original, work);
      try (var context = JavaSourceContext.open(ast, source, environment, monitor, options)) {
         context.deferPrimitiveGuards(selectionOffset < 0);
         Analysis result = analyzeWithin(ast, source, options, monitor, selectionOffset, selectionLength, environment, context, protectedRegions, work);
         if (work.isCancelled()) return cancelled(result.sourceDigest(), result.compilerOptions());
         var dependencies = context.checkpoint();
         boolean current = dependencies.current();
         if (work.isCancelled()) return cancelled(result.sourceDigest(), result.compilerOptions());
         if (!current) {
            var diagnostics = new ArrayList<>(result.diagnostics());
            diagnostics.add(new Diagnostic("SOURCE_DEPENDENCY_CHANGED", "Referenced source changed during analysis", 0, 0, Stage.SOURCE)); //$NON-NLS-1$ //$NON-NLS-2$
            return new Analysis(List.of(), diagnostics, result.sourceDigest(), result.compilerOptions(),
                  List.of(), List.of(), dependencies);
         }
         return new Analysis(result.replacements(), result.diagnostics(), result.sourceDigest(), result.compilerOptions(),
               result.evidence(), result.documentation(), dependencies, dependencies.receipts(), result.byteTableAccumulations());
      } catch (JavaValueSourceSummary.WorkLimitExceeded exhausted) {
         var diagnostic = new Diagnostic("BUDGET_EXCEEDED", "Source analysis exceeds the configured work budget", //$NON-NLS-1$ //$NON-NLS-2$
               0, source.length(), Stage.BUDGET);
         return new Analysis(List.of(), List.of(diagnostic), digest(source), compilerOptions(ast,environment));
      } catch (JavaValueSourceSummary.DeadlineExceeded expired) {
         return cancelled(digest(source), compilerOptions(ast,environment));
      } catch (OperationCanceledException cancelled) {
         if (Thread.currentThread().isInterrupted() || !work.isCancelled()) throw cancelled;
         return cancelled(digest(source), compilerOptions(ast,environment));
      }
   }

   private static Analysis analyzeWithin(CompilationUnit ast, String source, MathCleanUpOptions options,
         IProgressMonitor progress, int selectionOffset, int selectionLength, SourceEnvironment environment, JavaSourceContext sourceContext,
         List<? extends org.eclipse.jdt.core.ISourceRange> protectedRegions, JavaValueSourceSummary.Work valueWork) {
      IProgressMonitor monitor = progress == null ? new NullProgressMonitor() : progress;
      Map<String, String> compilerOptions = compilerOptions(ast,environment);
      String sourceDigest = digest(source);
      ArrayList<Replacement> replacements = new ArrayList<>();
      ArrayList<Diagnostic> diagnostics = new ArrayList<>();
      ArrayList<VerifiedRegion> evidence = new ArrayList<>();
      final HashSet<String> generatedNames = new HashSet<>();
      if (!options.enabled()) {
         return new MathematicalAnalysis.Analysis(replacements, diagnostics, sourceDigest, compilerOptions);
      }

      if (isCancelled(monitor)) {
         return cancelled(sourceDigest, compilerOptions);
      }

      var residueCalls = new ArrayList<MethodInvocation>();
      var powerCalls = new ArrayList<MethodInvocation>();
      Consumer<MethodInvocation> collectValueCalls = options.mathematicalOptIn() && options.kinds().contains(NumericKind.BIG_INTEGER)
            ? call -> {
               boolean power = JavaFixedPowerOptimizer.possibleCall(call) && powerCalls.size() < options.maxStates();
               boolean residue = selectionOffset >= 0;
               if (!power && !residue) return;
               try { if (residue) valueWork.charge(1); }
               catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
               catch (IllegalArgumentException exhausted) { throw new SourceDiscoveryLimit(exhausted); }
               if (residue) residueCalls.add(call);
               if (power) powerCalls.add(call);
            } : null;
      boolean currentSource;
      boolean[] runtimeTemplates = {false};
      var byteTableCandidates = new JavaByteTableAccumulation.Candidates(options);
      try {
         currentSource = matchesAstSource(ast, source, compilerOptions, options.targetJava(), collectValueCalls,
               declaration -> {
                  if (declaration.getName().getIdentifier().startsWith("$series")) runtimeTemplates[0] = true; //$NON-NLS-1$
                  byteTableCandidates.consider(declaration);
               });
         // Whole-file candidate retention must not preempt the established stale-source diagnosis.
         if (currentSource && !powerCalls.isEmpty()) {
            try { valueWork.charge(powerCalls.size()); }
            catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
            catch (IllegalArgumentException exhausted) { throw new SourceDiscoveryLimit(exhausted); }
         }
      } catch (SourceDiscoveryLimit exhausted) {
         diagnostics.add(new Diagnostic("BUDGET_EXCEEDED", "Source call discovery exceeds the analysis budget", 0, source.length(), Stage.BUDGET)); //$NON-NLS-1$ //$NON-NLS-2$
         return new Analysis(List.of(), diagnostics, sourceDigest, compilerOptions);
      }
      if (!currentSource) {
         diagnostics.add(new MathematicalAnalysis.Diagnostic("STALE_AST_SOURCE", "Resolved AST does not match the current source snapshot", 0, 0));
         return new MathematicalAnalysis.Analysis(replacements, diagnostics, sourceDigest, compilerOptions);
      }

      if (!options.exclusions().isEmpty()) {
         if (ast.getJavaElement() == null) {
            diagnostics.add(new MathematicalAnalysis.Diagnostic("EXCLUSION_REQUIRES_FILE_CONTEXT", "Exclusions require the actual project file path", 0, 0));
            return new MathematicalAnalysis.Analysis(replacements, diagnostics, sourceDigest, compilerOptions);
         }

         Path path = Path.of(ast.getJavaElement().getPath().toPortableString());

         if (options.excludes(path)) {
            diagnostics.add(new MathematicalAnalysis.Diagnostic("EXCLUDED_FILE", "File excluded by mathematics profile", 0, 0));
            return new MathematicalAnalysis.Analysis(replacements, diagnostics, sourceDigest, compilerOptions);
         }
      }

      var protectedReservations = new ArrayList<Replacement>();
      var protectedAll = new ArrayList<org.eclipse.jdt.core.ISourceRange>(protectedRegions);
      try {
         if (runtimeTemplates[0]) protectedAll.addAll(JavaRuntimeIterationTemplates.ranges(ast, valueWork::charge));
      } catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
      catch (IllegalArgumentException exhausted) {
         diagnostics.add(new Diagnostic("BUDGET_EXCEEDED", "Runtime template discovery exceeds the analysis budget", 0, source.length(), Stage.BUDGET)); //$NON-NLS-1$ //$NON-NLS-2$
         return new Analysis(List.of(), diagnostics, sourceDigest, compilerOptions);
      }
      protectedAll.sort(Comparator.comparingInt(org.eclipse.jdt.core.ISourceRange::getOffset));
      var mergedProtection = new ArrayList<org.eclipse.jdt.core.ISourceRange>();
      long reservationWork = 0;
      for (var range : protectedAll) {
         int start = range.getOffset(), length = range.getLength();
         if (start < 0 || length < 1 || (long) start + length > source.length())
            throw new IllegalArgumentException("INVALID_PROTECTED_SOURCE_RANGE"); //$NON-NLS-1$
         if (!mergedProtection.isEmpty()) {
            var previous = mergedProtection.getLast();
            if (start <= previous.getOffset() + previous.getLength()) {
               mergedProtection.removeLast();reservationWork -= previous.getLength();
               length = Math.max(start + length, previous.getOffset() + previous.getLength()) - previous.getOffset();start = previous.getOffset();
            }
         }
         mergedProtection.add(new org.eclipse.jdt.core.SourceRange(start, length));
         reservationWork += length;
      }
      if (reservationWork > valueWork.remaining()) {
         diagnostics.add(new Diagnostic("BUDGET_EXCEEDED", "Protected source envelopes exceed the analysis budget", 0, source.length(), Stage.BUDGET)); //$NON-NLS-1$ //$NON-NLS-2$
         return new Analysis(List.of(), diagnostics, sourceDigest, compilerOptions);
      }
      valueWork.charge(reservationWork);
      for (var range : mergedProtection) protectedReservations.add(new Replacement(range.getOffset(), range.getLength(),
            source.substring(range.getOffset(), range.getOffset()+range.getLength()), "Protected source envelope")); //$NON-NLS-1$
      // Existing specialized passes already reject collisions with this list.
      // Remove reservations before any final source/binding replay or public result.
      replacements.addAll(protectedReservations);
      var byteTables = byteTableCandidates.find(ast, sourceDigest, selectionOffset, selectionLength, mergedProtection, valueWork);
      var splitTables = byteTableCandidates.findSplit(ast, sourceDigest, selectionOffset, selectionLength, mergedProtection, valueWork);
      var allTables = new ArrayList<>(byteTables);
      for (var split : splitTables) {
         var region = split.evidence();
         allTables.add(region);
         diagnostics.add(new Diagnostic("BYTE_TABLE_XOR_REDUCTION", //$NON-NLS-1$
               "Recognized a byte-table store for input zero followed by XOR updates", region.sourceStart(), region.sourceLength(), Stage.SOURCE)); //$NON-NLS-1$
      }
      for (var region : byteTables) diagnostics.add(new Diagnostic("BYTE_TABLE_XOR_REDUCTION", //$NON-NLS-1$
            "Recognized byte-table XOR reduction with ordered array accesses and a final byte store", //$NON-NLS-1$
            region.sourceStart(), region.sourceLength(), Stage.SOURCE));
      if (options.tableLoopInterchange()) {
         JavaTableLoopInterchange.optimize(ast, source, options, monitor, selectionOffset, selectionLength, compilerOptions,
               environment, allTables, replacements, evidence, diagnostics, valueWork);
      }
      JavaOrderedInputPrefix.optimize(ast, source, options, monitor, selectionOffset, selectionLength, compilerOptions,
            environment, byteTables, replacements, evidence, diagnostics, valueWork);
      MathematicalJavadoc documentation = new MathematicalJavadoc();
      JavaByteFieldPowerOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, valueWork);
      JavaComputedBytePacking.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, valueWork);
      JavaByteArrayPrefixOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, valueWork);
      sourceContext.takeWork(); // Source dependencies were charged through valueWork.
      if (options.fieldInversions()) {
         JavaFieldInversionOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
               compilerOptions, environment, replacements, evidence, diagnostics, valueWork);
         sourceContext.takeWork(); // Source dependencies were charged through valueWork.
      }
      JavaRationalDenominatorOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, valueWork);
      JavaValueDenominatorOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, valueWork, documentation);
      // Retain the separately qualified legacy projection until its reduction source laws are generic.
      JavaQuadraticDenominatorOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, valueWork);
      JavaGuardedFieldOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, valueWork);
      sourceContext.takeWork();
      JavaFixedPowerOptimizer.optimize(ast,source,options,monitor,selectionOffset,selectionLength,compilerOptions,environment,replacements,evidence,diagnostics,valueWork,powerCalls);
      JavaOrderedPowerOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, valueWork);
      if (selectionOffset >= 0)
         JavaValueResidueOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
               compilerOptions, environment, replacements, evidence, diagnostics, valueWork, documentation, residueCalls);
      JavaValueReuseOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, valueWork, documentation);
      JavaValueInverseOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, valueWork, documentation);
      JavaValueCallOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, valueWork, documentation);
      JavaImmutableValueOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, valueWork, documentation);
      long valueSpent = valueWork.used; // Includes reservations even when the value pass is disabled.
      if (options.mathematicalOptIn() && options.kinds().contains(NumericKind.BIG_INTEGER)) sourceContext.takeWork(); // Already charged through the common value work meter.
      var valueRanges = new ArrayList<>(replacements);
      valueRanges.removeAll(protectedReservations);
      var extractor = new JavaComputationExtractor();
      JavaComputationExtractor.Extraction extraction = selectionOffset < 0
            ? extractor.extractRuntimeWithoutStores(ast, source, options) : extractor.extractRuntime(ast, source, options);

      for (JavaComputationExtractor.Diagnostic diagnostic : extraction.diagnostics()) {
         diagnostics.add(new MathematicalAnalysis.Diagnostic(diagnostic.code(), diagnostic.message(), diagnostic.offset(), diagnostic.length(), Stage.SOURCE));
      }

      monitor.beginTask("Verify mathematics regions", extraction.regions().size());
      ComputationOptimizer optimizer = new ComputationOptimizer();
      JavaComputationEmitter emitter = new JavaComputationEmitter();
      CancellationToken cancellation = valueWork.token();
      // New singleton assignments must not dilute the established regions' work shares.
      // Explicit selections still receive the whole available file budget immediately.
      var deferredAssignments = new ArrayList<JavaComputationRegion>();
      var primaryRegions = new ArrayList<JavaComputationRegion>();
      for (var region : extraction.regions()) {
         if (protectedReservations.stream().anyMatch(r -> region.start() < r.offset() + r.length() && r.offset() < region.start() + region.length())) continue;
         if (selectionOffset < 0 && incomingIntegralAssignment(region)) deferredAssignments.add(region);
         else primaryRegions.add(region);
      }
      var connections = selectionOffset >= 0
            ? new JavaComputationSlices.Discovery(primaryRegions, Map.of(), List.of(), 0)
            : JavaComputationSlices.discover(ast, primaryRegions, options, cancellation);
      var pinnedOffsets = connections.slices().values().stream().flatMap(slice -> slice.pinned().stream())
            .map(ASTNode::getStartPosition).collect(Collectors.toSet());
      diagnostics.removeIf(diagnostic -> diagnostic.code().equals("SIDE_EFFECT_BOUNDARY") && pinnedOffsets.contains(diagnostic.offset())); //$NON-NLS-1$
      connections.slices().values().forEach(slice -> slice.pinned().forEach(node -> diagnostics.add(new Diagnostic(
            "PINNED_SOURCE_EFFECT", "Call retained in its original order; only total local arithmetic crosses it", //$NON-NLS-1$ //$NON-NLS-2$
            node.getStartPosition(), node.getLength(), Stage.SOURCE))));
      diagnostics.addAll(connections.diagnostics());
      long remainingWork = options.workBudget() - connections.work() - sourceContext.takeWork() - valueSpent;
      var iterationPreflight = JavaRuntimeIterationOptimizer.preflight(ast, options, remainingWork, cancellation, protectedReservations);
      remainingWork -= iterationPreflight.work();
      long iterationReserve = iterationPreflight.admitted() ? Math.max(0, remainingWork / 3) : 0;
      remainingWork -= iterationReserve;
      List<JavaComputationRegion> pending = new ArrayList<>(connections.regions());
      List<JavaComputationRegion> fragments = null;
      List<JavaComputationRegion> statements = null;
      List<JavaComputationRegion> scalarAlternatives = null;
      // Only retries receive a minimum fair share; primary region weighting is unchanged.
      var scalarRetries = java.util.Collections.newSetFromMap(
            new java.util.IdentityHashMap<JavaComputationRegion, Boolean>());
      boolean storesScheduled = selectionOffset >= 0;
      boolean contextsScheduled = false;
      boolean extendedReadsScheduled = selectionOffset >= 0;
      boolean primitiveGuardsScheduled = selectionOffset >= 0;
      var primitiveVariants = new java.util.IdentityHashMap<JavaComputationRegion, JavaComputationRegion>();
      var contextRegions = java.util.Collections.newSetFromMap(
            new java.util.IdentityHashMap<JavaComputationRegion, Boolean>());
      var extendedReadRegions = java.util.Collections.newSetFromMap(
            new java.util.IdentityHashMap<JavaComputationRegion, Boolean>());
      var acceptedContexts = new ArrayList<JavaComputationRegion>();
      var acceptedReceiverGuards = new ArrayList<ReceiverGuard>();
      long receiverGuardReplayBudget = 0;

      try {
         for (int regionIndex = 0; regionIndex < pending.size() || !deferredAssignments.isEmpty() || !storesScheduled
               || !contextsScheduled || !extendedReadsScheduled || !primitiveGuardsScheduled; regionIndex++) {
            if (regionIndex == pending.size()) {
               if (!deferredAssignments.isEmpty()) {
                  pending.addAll(deferredAssignments);
                  deferredAssignments.clear();
               } else if (!storesScheduled && remainingWork > 0) {
                  storesScheduled = true;
                  // New store regions only use the remainder; they must never overlap accepted edits.
                  pending.addAll(extractor.extractRuntime(ast, source, options).regions().stream()
                        .filter(part -> part.outputs().stream().anyMatch(JavaComputationRegion.OutputBinding::arrayStore))
                        .filter(part -> replacements.stream().noneMatch(other -> overlaps(part.start(), part.length(), other.offset(), other.length())))
                        .toList());
               }
               if (regionIndex == pending.size() && !extendedReadsScheduled && remainingWork > 0) {
                  extendedReadsScheduled = true;
                  // Original regions, assignments and stores keep their existing shares.
                  // Richer reads use only the actual remaining allowance.
                  var expanded = extractor.extractRuntimeExtendedReads(ast, source, options).regions().stream()
                        .filter(part -> JavaSourceReadShape.hasExtendedReads(ast, part))
                        .filter(part -> replacements.stream().noneMatch(other -> overlaps(part.start(), part.length(), other.offset(), other.length())))
                        .toList();
                  extendedReadRegions.addAll(expanded);
                  pending.addAll(expanded);
               }
               if (regionIndex == pending.size() && !contextsScheduled && remainingWork > 0) {
                  contextsScheduled = true;
                  remainingWork = optimizeSourceTasks(ast, source, options, monitor, selectionOffset, selectionLength,
                        environment, compilerOptions, sourceContext, replacements, evidence, diagnostics, remainingWork);
                  var contexts = extractor.extractRuntimeContexts(ast, source, options);
                  contexts.diagnostics().forEach(part -> diagnostics.add(new Diagnostic(part.code(), part.message(), part.offset(), part.length(), Stage.SOURCE)));
                  contextRegions.addAll(contexts.regions());
                  pending.addAll(contexts.regions());
               }
               if (regionIndex == pending.size() && !primitiveGuardsScheduled) {
                  primitiveGuardsScheduled = true;
                  remainingWork -= sourceContext.takeWork();
                  var refinedOrigins = new ArrayList<JavaComputationRegion>();
                  for (var originalRegion : pending) {
                     if (remainingWork <= 0 || isCancelled(monitor)) break;
                     if (primitiveVariants.containsKey(originalRegion) || replacements.stream().anyMatch(other ->
                           overlaps(originalRegion.start(), originalRegion.length(), other.offset(), other.length()))) continue;
                     var refined = sourceContext.refinePrimitives(originalRegion, remainingWork);
                     remainingWork -= sourceContext.takeWork();
                     if (!refined.assumptions().equals(originalRegion.assumptions())) {
                        primitiveVariants.put(originalRegion, refined);
                        refinedOrigins.add(originalRegion);
                     }
                  }
                  // Keep the original identities for context, slice and retry metadata.
                  scalarRetries.addAll(refinedOrigins);
                  pending.addAll(refinedOrigins);
               }
               if (regionIndex == pending.size()) break;
            }
            remainingWork -= sourceContext.takeWork();
            JavaComputationRegion originalRegion = pending.get(regionIndex);
            JavaComputationRegion region = primitiveVariants.getOrDefault(originalRegion, originalRegion);
            if (valueRanges.stream().anyMatch(range -> overlaps(region.start(), region.length(), range.offset(), range.length()))) continue;
            if (protectedReservations.stream().anyMatch(range -> overlaps(region.start(), region.length(), range.offset(), range.length()))) continue;
            boolean contextRegion = contextRegions.contains(originalRegion);
            boolean expressionOnly = contextRegion && JavaExpressionContexts.expressionOnly(ast, region);
            if ((contextRegion || extendedReadRegions.contains(originalRegion) || primitiveVariants.containsKey(originalRegion))
                  && replacements.stream().anyMatch(other -> overlaps(region.start(), region.length(), other.offset(), other.length()))) continue;
            boolean scalarRetry = scalarRetries.remove(originalRegion);
            var slice = connections.slices().get(originalRegion);
            if (isCancelled(monitor)) {
               return cancelled(sourceDigest, compilerOptions);
            }

            if (selectionOffset < 0 || selectionOffset < region.start() + region.length() && (long)selectionOffset + Math.max(1, selectionLength) > region.start()) {
               if (remainingWork <= 0L) {
                  diagnostics.add(diagnostic("BUDGET_EXCEEDED", "Analysis budget exhausted", region));
                  break;
               }

               // Larger source traces need more search, while every later region retains a share.
               long regionWork = selectionOffset >= 0 ? remainingWork : regionAllowance(pending, regionIndex, remainingWork);
               // A small fallback still has fixed preparation, proof and replay costs.
               // Reserve at least an equal share of the actual remainder, never a new budget.
               if (selectionOffset < 0 && scalarRetry)
                  regionWork = Math.max(regionWork, remainingWork / (pending.size() - regionIndex));
               boolean mathematicalIntegral = false;
               boolean canTryMathematical = !contextRegion && options.mathematicalOptIn()
                     && region.outputs().stream().noneMatch(JavaComputationRegion.OutputBinding::arrayStore)
                     && IntegralMathematicalDomain.supports(region, cancellation);
               boolean mathematicalBigInteger = !contextRegion && options.mathematicalOptIn()
                     && region.trace().occurrences().stream().anyMatch(o -> o.evaluatedKind() == NumericKind.BIG_INTEGER);
               boolean canRetryBigInteger = mathematicalBigInteger && region.outputs().size() + region.internalBindings().size() > 1;
               // Alternate domains share the allocation equally. Keep a quarter for smaller
               // BigInteger requests: an Unsupported result with unknown work costs its full allowance.
               long ordinaryWork = canTryMathematical || slice != null ? Math.max(1L, regionWork / 2)
                     : canRetryBigInteger ? Math.max(1L, regionWork - Math.max(1L, regionWork / 4)) : regionWork;
               // Memory candidates require source-aware ranking and an independent explanation replay.
               // Reserve part of this region's existing share; never enlarge the file budget.
               if (!region.arrayReads().isEmpty()) ordinaryWork = Math.max(1L, ordinaryWork - ordinaryWork / 3);
               OptimizationRequest request = new OptimizationRequest(
                  region.plan(),
                  region.trace(),
                  options.kinds(),
                  "java25-numeric/v1",
                  region.assumptions(),
                  options.safety(),
                  options.goal(),
                  optimizationBudget(options, ordinaryWork, cancellation),
                  options.safety() == SafetyProfile.CHECKED_THROW ? CheckedPolicy.EXPLICIT_DEFAULT : CheckedPolicy.NONE
               );

               boolean retryArrayScalars = false;
               int replacementsBefore = replacements.size();
               Stage failureStage = Stage.SEARCH_OR_PROOF;
               try {
                  boolean sourceRanked = request.safetyProfile() == SafetyProfile.PRESERVE_JAVA
                        && (!region.arrayReads().isEmpty() || region.trace().occurrences().stream().anyMatch(o -> o.evaluatedKind() == NumericKind.BIG_INTEGER));
                  OptimizationResult result = optimizeRegion(optimizer, request, cancellation,
                        sourceRanked ? new JavaCandidateRanking(request, region, options, source) : null);
                  // Keep ordinary Java sharing improvements. A different overflow contract is
                  // only needed after that search fails, and both attempts share one work budget.
                  long ordinarySpent = consumedWork(result, ordinaryWork);
                  if (canTryMathematical && (result instanceof NoImprovement || result instanceof OptimizationResult.Inconclusive)
                        && ordinarySpent < regionWork) {
                     remainingWork -= ordinarySpent;
                     mathematicalIntegral = true;
                     sourceRanked = false;
                     request = new OptimizationRequest(region.plan(), region.trace(), options.kinds(), "java25-numeric/v1",
                           region.assumptions(), SafetyProfile.CHECKED_THROW, OptimizationGoal.READABILITY,
                           optimizationBudget(options, regionWork - ordinarySpent, cancellation), CheckedPolicy.EXPLICIT_DEFAULT);
                     result = optimizer.optimize(request, cancellation);
                  }
                  if (!(result instanceof Candidate candidate)) {
                     if (sourceRanked && result instanceof NoImprovement && options.goal() == OptimizationGoal.READABILITY
                           && !region.receiverGuards().isEmpty()) diagnostics.add(diagnostic("PATCH_READABILITY_COST", //$NON-NLS-1$
                                 "Readability selection retains the original instead of adding receiver-guard branches", region)); //$NON-NLS-1$
                     if (sourceRanked && result instanceof NoImprovement && options.goal() != OptimizationGoal.READABILITY) {
                        if (!region.arrayReads().isEmpty()) diagnostics.add(diagnostic("ARRAY_CAPTURE_COST_EXCEEDS_BENEFIT", //$NON-NLS-1$
                              "No improvement after emitted capture costs participate in candidate selection", region)); //$NON-NLS-1$
                        if (!region.receiverGuards().isEmpty()) diagnostics.add(diagnostic("GUARD_COST_EXCEEDS_BENEFIT", //$NON-NLS-1$
                              "RECEIVER_GUARD_RUNTIME_COST_UNQUALIFIED: no improvement after receiver checks participate in candidate selection", region)); //$NON-NLS-1$
                     }
                     boolean preparationLimit = result instanceof OptimizationResult.Unsupported unsupported
                           && unsupported.toString().contains("plan preparation work bound exceeded");
                     long attemptSpent = preparationLimit && ((OptimizationResult.Unsupported) result).work() < 0
                           ? failedPreparationWork(request.budget().maximumWork(), remainingWork)
                           : consumedWork(result, request.budget().maximumWork());
                     if (preparationLimit && slice == null) {
                        if (fragments == null) fragments = new JavaComputationExtractor().extractRuntimeFragments(ast, source, options).regions();
                        var smaller = fragments.stream().filter(part -> part.start() >= region.start()
                              && part.start() + part.length() <= region.start() + region.length() && part.length() < region.length()).toList();
                        if (!smaller.isEmpty()) {
                           // Reported work includes earlier trace checks and the failed
                           // preparation. Unknown legacy work keeps a conservative reserve.
                           remainingWork -= attemptSpent;
                           scheduleRetries(pending, regionIndex + 1, smaller, deferredAssignments, selectionOffset < 0);
                           diagnostics.add(diagnostic("REGION_PREPARATION_SPLIT", "Preparation limit reached; retrying " + smaller.size()
                                 + " smaller source regions within the remaining file budget", region));
                           continue;
                        }
                     }
                     if (mathematicalBigInteger && (result instanceof NoImprovement || result instanceof OptimizationResult.Inconclusive
                           || result instanceof OptimizationResult.Unsupported || result instanceof BudgetExceeded) && remainingWork > attemptSpent) {
                        if (fragments == null) fragments = new JavaComputationExtractor().extractRuntimeFragments(ast, source, options).regions();
                        var windows = fragments.stream().filter(part -> part.start() >= region.start()
                              && part.start() + part.length() <= region.start() + region.length() && part.length() < region.length()).toList();
                        if (windows.stream().anyMatch(part -> part.outputs().size() + part.internalBindings().size() > 1)) {
                           remainingWork -= attemptSpent;
                           scheduleRetries(pending, regionIndex + 1, windows, deferredAssignments, selectionOffset < 0);
                           diagnostics.add(diagnostic("MODULAR_WINDOW_RETRY", //$NON-NLS-1$
                                 "Retrying connected modular windows within the remaining file budget", region)); //$NON-NLS-1$
                           continue;
                        }
                        if (statements == null) statements = new JavaComputationExtractor().extractRuntimeStatements(ast, source, options).regions();
                        var smaller = statements.stream().filter(part -> part.start() >= region.start()
                              && part.start() + part.length() <= region.start() + region.length() && part.length() < region.length()).toList();
                        if (!smaller.isEmpty()) {
                           // Debit reported work, or the full allocation when it is unknown.
                           remainingWork -= attemptSpent;
                           scheduleRetries(pending, regionIndex + 1, smaller, deferredAssignments, selectionOffset < 0);
                           diagnostics.add(diagnostic("MODULAR_STATEMENT_RETRY", "Retrying supported statements within the remaining file budget", region));
                           continue;
                        }
                     }
                     diagnostics.add(diagnostic(result.getClass().getSimpleName().toUpperCase(Locale.ROOT), result.toString(), region));
                     if (result instanceof NoImprovement noImprovement) {
                        remainingWork -= noImprovement.work();
                     }
                     if (result instanceof OptimizationResult.Inconclusive || result instanceof OptimizationResult.Unsupported)
                        remainingWork -= attemptSpent;

                     if (result instanceof BudgetExceeded exceeded) {
                        // Charge this attempt, including any reported overshoot. A preceding
                        // ordinary attempt was already charged before the retry.
                        remainingWork -= consumedWork(exceeded, request.budget().maximumWork());
                     }
                     retryArrayScalars = result instanceof NoImprovement || result instanceof OptimizationResult.Inconclusive
                           || result instanceof BudgetExceeded;
                     continue;
                  }

                  remainingWork -= candidate.work();
                  failureStage = Stage.PROOF;
                  request = remainingTime(request, cancellation);
                  var explained = ComputationExplanations.describe(request, candidate, Math.max(0, remainingWork), cancellation);
                  remainingWork -= explained.work() >= 0 ? explained.work() : Math.max(0, remainingWork);
                  if (!(explained.verification() instanceof Verified) || explained.explanation().isEmpty()) {
                     diagnostics.add(diagnostic("REVERIFICATION_FAILED", explained.verification().toString(), region));
                     continue;
                  }
                  retryArrayScalars = true;

                  String contract = mathematicalIntegral ? IntegralMathematicalDomain.verify(region, candidate.plan(), cancellation)
                        : mathematicalBigInteger ? "BigInteger numerical values are preserved; result reference identity may change. "
                              + "Where receivers are unproved, the optimized branch requires exact BigInteger instances "
                              + "with bitLength() below 4096 and positive guarded moduli or exponents; signed bases are allowed. "
                              + "Otherwise the original calculation executes. "
                              + "No extension of the BigInteger value range or constant-time execution is claimed." : null;

                  if (options.goal() == OptimizationGoal.LOWER_ESTIMATED_RUNTIME && !mathematicalIntegral
                        && !candidate.cost().estimatedRuntimeImprovement()) {
                     diagnostics.add(diagnostic("NO_RUNTIME_IMPROVEMENT", "Candidate improves storage or ordering only, not estimated runtime", region));
                     continue;
                  }
                  if (mathematicalIntegral && options.goal() == OptimizationGoal.LOWER_ESTIMATED_RUNTIME
                        && candidate.cost().candidateCost().operationWork() >= candidate.cost().sourceCost().operationWork()) {
                     diagnostics.add(diagnostic("NO_RUNTIME_IMPROVEMENT", "Mathematical candidate does not reduce operation work", region));
                     continue;
                  }

                  failureStage = Stage.EMISSION;
                  HashSet<String> reserved = new HashSet<>(region.reservedNames());
                  reserved.addAll(generatedNames);
                  if (region.outputs().stream().anyMatch(JavaComputationRegion.OutputBinding::arrayStore)
                        && candidate.obligations().guard() != GuardKind.NONE)
                     throw new IllegalArgumentException("ARRAY_STORE_GUARD_UNSUPPORTED"); //$NON-NLS-1$
                  JavaComputationEmitter.Emission plain = emitter.emit(candidate.prepared(), region.inputNames(), reserved, options.targetJava(),
                        options.safety() == SafetyProfile.PRESERVE_JAVA && region.receiverGuards().isEmpty()
                              ? JavaComputationEmitter.outputLocals(region) : Map.of(),
                        expressionOnly ? Map.of() : JavaExpressionContexts.fixedOutputKinds(ast, region));
                  if (mathematicalBigInteger) plain = JavaOriginalExpressions.restore(ast, source, region, plain);
                  if (expressionOnly) {
                     if (candidate.obligations().guard() != GuardKind.NONE)
                        throw new IllegalArgumentException("EXPRESSION_CONTEXT_REQUIRES_GUARD"); //$NON-NLS-1$
                     plain = JavaExpressionContexts.typedExpression(plain, region, candidate.prepared());
                  }
                  failureStage = Stage.PROOF;
                  JavaEmissionVerifier.verify(request, candidate, plain, region, options, cancellation);
                  failureStage = Stage.EMISSION;
                  MathExplanation explanationText = MathExplanation.render(explained.explanation().orElseThrow(),
                     request, candidate, region, plain, options, contract, cancellation);
                  String replacement;
                  String receiverGuard = null;
                  if (mathematicalIntegral) {
                     replacement = indentGenerated(plain.statements(), source, region.start()) + rewriteValues(ast, source, region, plain.outputValues(), compilerOptions);
                  } else if (options.safety() == SafetyProfile.CHECKED_THROW) {
                     JavaComputationEmitter.Emission checked = emitter.emitChecked(request, candidate, region.inputNames(), reserved, options.targetJava());
                     replacement = indentGenerated(checked.statements(), source, region.start()) + rewriteValues(ast, source, region, checked.outputValues(), compilerOptions);
                  } else if (!region.receiverGuards().isEmpty()) {
                     if (candidate.obligations().guard() != GuardKind.NONE) {
                        throw new IllegalArgumentException("MIXED_RECEIVER_NUMERIC_GUARD_UNSUPPORTED");
                     }

                     if (options.goal() == OptimizationGoal.LOWER_ESTIMATED_RUNTIME && (!mathematicalBigInteger
                           || (sourceRanked ? 10L * (candidate.cost().sourceCost().operationWork() - candidate.cost().candidateCost().operationWork())
                                 : candidate.cost().sourceScore() - candidate.cost().candidateScore()) <= 70L * region.receiverGuards().size())) {
                        throw new IllegalArgumentException("RECEIVER_GUARD_RUNTIME_COST_UNQUALIFIED");
                     }

                     receiverGuard = region.receiverGuards()
                        .stream()
                        .sorted()
                        // The original fallback deliberately retains null-receiver behavior.
                        // A predicate keeps that unchanged path free of flow facts introduced only by this guard.
                        .map(receiver -> "(java.util.Objects.nonNull(" + receiver + ") && " + receiver + ".getClass() == java.math.BigInteger.class && " + receiver + ".bitLength() < 4096"
                              + (mathematicalBigInteger && region.assumptions().stream().anyMatch(a -> a.kind() == de.regelsuche.sdk.optimization.SemanticAssumption.Kind.POSITIVE
                                    && receiver.equals(region.inputNames().get(a.subject()))) ? " && " + receiver + ".signum() > 0" : "") + ")")
                        .collect(Collectors.joining(" && "));
                     replacement = guardedSource(ast, source, region, "", receiverGuard, plain);
                  } else if (candidate.obligations().guard() != GuardKind.NONE) {
                     JavaComputationEmitter.GuardEmission guarded = emitter.emitGuard(request, candidate, region.inputNames(), reserved, options.targetJava());
                     replacement = guardedSource(ast, source, region, guarded.statements(), guarded.guardJava(), guarded.replacement());
                  } else {
                     replacement = indentGenerated(plain.statements(), source, region.start()) + rewriteValues(ast, source, region, plain.outputValues(), compilerOptions);
                  }

                  replacement = indentGenerated(JavaRegionSourceRewriter.arrayCaptures(ast, source, region), source, region.start()) + replacement;
                  // Explicit checked/fallback profiles require their policy control flow.
                  if (options.goal() == OptimizationGoal.READABILITY && options.safety() == SafetyProfile.PRESERVE_JAVA) {
                     var patch = MathCandidateReview.assess(source.substring(region.start(), region.start() + region.length()),
                           replacement, candidate.cost().sourceScore(), candidate.cost().candidateScore(),
                           candidate.cost().estimatedRuntimeImprovement(), mathematicalBigInteger || mathematicalIntegral,
                           region.receiverGuards().size(), options.targetJava());
                     if (patch.addedBranches() > 0 || patch.cautions().contains("LARGE_REWRITE")) { //$NON-NLS-1$
                        diagnostics.add(diagnostic("PATCH_READABILITY_COST", //$NON-NLS-1$
                              "Readability selection retains the original instead of adding control flow or a large rewrite", region)); //$NON-NLS-1$
                        continue;
                     }
                  }
                  if (!expressionOnly && explanationText.emitted(options.explanations())) {
                     replacement = indentGenerated(explanationText.sourceComment(), source, region.start()) + replacement;
                  }
                  JavaSourceRewritePlan sourcePlan = null;
                  if (slice != null) {
                     String prefix = indentGenerated(plain.statements(), source, region.start());
                     if (explanationText.emitted(options.explanations()))
                        prefix = indentGenerated(explanationText.sourceComment(), source, region.start()) + prefix;
                     String unitName = ast.getJavaElement() != null ? ast.getJavaElement().getPath().toPortableString()
                           : environment != null ? environment.unitName() : "source@" + sourceDigest; //$NON-NLS-1$
                     sourcePlan = JavaSourceRewritePlan.capture(ast, source, unitName, region, slice.pinned(),
                           JavaRegionSourceRewriter.edits(ast, source, region, plain.outputValues(), compilerOptions), prefix);
                     if (!replacement.equals(sourcePlan.replacement(source)))
                        throw new IllegalArgumentException("SOURCE_PLAN_REPLACEMENT_DIFFERS"); //$NON-NLS-1$
                  } else if (!region.arrayReads().isEmpty()) {
                     sourcePlan = JavaSourceRewritePlan.captureReads(ast, source, region, replacement);
                  }
                  CompilationUnit generatedAst = checkGeneratedSource(
                     ast, source,
                     source.substring(0, region.start()) + replacement + source.substring(region.start() + region.length()),
                     compilerOptions,
                     options.targetJava(),
                     monitor,
                     environment, sourcePlan == null
                           ? List.of(new GeneratedSourceDiagnostics.Edit(region.start(),region.length(),replacement.length()))
                           : GeneratedSourceDiagnostics.edits(sourcePlan)
                  );
                  ReceiverGuard checkedReceiverGuard = null;
                  long checkedReceiverGuardWork = 0;
                  if (receiverGuard != null) {
                     String emittedGuard = indentGenerated(receiverGuard, source, region.start());
                     int conditionStart = replacement.indexOf("if (" + emittedGuard + ")"); //$NON-NLS-1$ //$NON-NLS-2$
                     if (conditionStart < 0) throw new IllegalArgumentException("RECEIVER_GUARD_RANGE"); //$NON-NLS-1$
                     checkedReceiverGuard = new ReceiverGuard(region.start(), conditionStart + 4, emittedGuard.length());
                     var guardWork = new JavaValueSourceSummary.Work(Math.max(0, remainingWork), options, cancellation);
                     try { checkedReceiverGuard.verify(generatedAst, region.start(), guardWork); }
                     finally {
                        checkedReceiverGuardWork = guardWork.used;
                        remainingWork -= checkedReceiverGuardWork;
                     }
                  }
                  if (contextRegion) JavaExpressionContexts.verifyBoundary(ast, generatedAst, region, replacement.length());
                  if (isCancelled(monitor)) {
                     return cancelled(sourceDigest, compilerOptions);
                  }

                  failureStage = Stage.COST;
                  if (incomingIntegralAssignment(region) && options.goal() == OptimizationGoal.LOWER_ESTIMATED_RUNTIME
                        && RuntimeCalculationPolicy.arithmeticOperations(replacement)
                              >= RuntimeCalculationPolicy.arithmeticOperations(source.substring(region.start(), region.start() + region.length()))) {
                     diagnostics.add(diagnostic("NO_RUNTIME_IMPROVEMENT", //$NON-NLS-1$
                           "Incoming assignment does not reduce source arithmetic; helper expansion or cast sharing alone is insufficient", region)); //$NON-NLS-1$
                     continue;
                  }
                  CostAssessment cost = candidate.cost();
                  if (mathematicalIntegral) {
                     long workWeight = options.goal() == OptimizationGoal.LOWER_ESTIMATED_RUNTIME ? 10 : 1;
                     long storageWeight = options.goal() == OptimizationGoal.READABILITY ? 0
                           : options.goal() == OptimizationGoal.LOWER_ALLOCATION ? 10 : 1;
                     long sourceWork = Math.max(region.trace().occurrences().size(), cost.sourceCost().operationWork());
                     cost = new CostAssessment(cost.sourceCost().weighted(workWeight, storageWeight, storageWeight, 1)
                           + (sourceWork - cost.sourceCost().operationWork()) * workWeight,
                           cost.candidateCost().weighted(workWeight, storageWeight, storageWeight, 1),
                           0, 0, cost.sourceCost(), cost.candidateCost(), cost.candidateCost().operationWork() < sourceWork);
                  }
                  if (!region.receiverGuards().isEmpty()) {
                     long receiverCheckCost = (mathematicalBigInteger ? 7L : 5L) * region.receiverGuards().size();
                     long weightedChecks = receiverCheckCost * (options.goal() == OptimizationGoal.LOWER_ESTIMATED_RUNTIME ? 10 : 1);
                     cost = new CostAssessment(
                        cost.sourceScore(),
                        cost.candidateScore() + (sourceRanked ? 0 : weightedChecks),
                        cost.checkWork() + receiverCheckCost,
                        region.trace().occurrences().size(),
                        cost.sourceCost(),
                        cost.candidateCost(),
                        mathematicalBigInteger && cost.estimatedRuntimeImprovement() && cost.sourceScore() > cost.candidateScore() + (sourceRanked ? 0 : weightedChecks)
                     );
                  }
                  if (mathematicalBigInteger && cost.candidateScore() >= cost.sourceScore()) {
                     diagnostics.add(diagnostic("GUARD_COST_EXCEEDS_BENEFIT", "Receiver checks erase the estimated improvement", region));
                     continue;
                  }
                  long arithmeticWork = cost.candidateCost().operationWork();
                  long rankedScore = cost.candidateScore();
                  cost = JavaArrayCaptureCost.assess(region, plain, cost, options.goal());
                  if (sourceRanked && options.goal() != OptimizationGoal.READABILITY) cost = new CostAssessment(cost.sourceScore(), rankedScore, cost.checkWork(), cost.fallbackOperations(),
                        cost.sourceCost(), cost.candidateCost(), cost.estimatedRuntimeImprovement());
                  if (!region.arrayReads().isEmpty() && options.goal() != OptimizationGoal.READABILITY
                        && (cost.candidateScore() >= cost.sourceScore()
                              || options.goal() == OptimizationGoal.LOWER_ESTIMATED_RUNTIME && !cost.estimatedRuntimeImprovement())) {
                     diagnostics.add(diagnostic("ARRAY_CAPTURE_COST_EXCEEDS_BENEFIT", //$NON-NLS-1$
                           "Capture stores, references and retained values erase the estimated benefit", region)); //$NON-NLS-1$
                     continue;
                  }

                  failureStage = Stage.EMISSION;
                  if (checkedReceiverGuard != null) {
                     // Fund mandatory replay before later search can consume the file's remainder.
                     long replayWork = checkedReceiverGuardWork + (acceptedReceiverGuards.isEmpty() ? source.length() : 0);
                     if (replayWork > remainingWork) throw new IllegalArgumentException("VALUE_WORK_LIMIT"); //$NON-NLS-1$
                     valueWork.charge(replayWork);
                     remainingWork -= replayWork;
                     receiverGuardReplayBudget += replayWork;
                  }
                  ComputationExplanation explanation = ComputationExplanation.from(region, explained.explanation().orElseThrow());
                  String description = "Mathematics "
                     + (contract == null ? options.safety() : "MATHEMATICAL")
                     + "; estimated operation work "
                     + cost.sourceCost().operationWork()
                     + " -> "
                     + cost.candidateCost().operationWork()
                     + "; check work "
                     + cost.checkWork()
                     + "; proof "
                     + candidate.evidence().checkerRevision()
                     + "; assumptions "
                     + region.assumptions();
                  description += "; estimated score " + cost.sourceScore() + " -> " + cost.candidateScore()
                        + "; measured speedup: not assessed";
                  if (!region.arrayReads().isEmpty()) description += "; array capture work " //$NON-NLS-1$
                        + (cost.candidateCost().operationWork() - arithmeticWork)
                        + "; additional peak storage " + region.arrayReads().size() + " primitive values"; //$NON-NLS-1$ //$NON-NLS-2$
                  if (contract != null) {
                     description += "; " + contract;
                     documentation.add(ast, region, contract);
                  }
                  if (options.safety() == SafetyProfile.CHECKED_THROW) {
                     description = description
                        + "; CHECKED_THROW changes the Java contract: numerical violations may throw ArithmeticException. Both the original and replacement operations must be checked.";
                  }

                  description += "\n" + explanationText.detail();
                  replacements.add(new MathematicalAnalysis.Replacement(region.start(), region.length(), replacement, description));
                  if (checkedReceiverGuard != null) acceptedReceiverGuards.add(checkedReceiverGuard);
                  if (contextRegion) acceptedContexts.add(region);
                  ASTParser declarationParser = ASTParser.newParser(ast.getAST().apiLevel());
                  declarationParser.setKind(2);
                  declarationParser.setSource(replacement.toCharArray());
                  declarationParser.createAST(null).accept(new ASTVisitor() {
                     public boolean visit(SimpleName name) {
                        if (name.isDeclaration()) {
                           generatedNames.add(name.getIdentifier());
                        }

                        return true;
                     }
                  });
                  evidence.add(
                     new MathematicalAnalysis.VerifiedRegion(
                        region.start(), region.length(), candidate.evidence(), cost, source.substring(region.start(), region.start() + region.length()), replacement, explanation, sourcePlan
                     )
                  );
                  diagnostics.add(diagnostic("VERIFIED_CANDIDATE", description, region));
               } catch (IllegalArgumentException | UnsupportedOperationException unsupported) {
                  diagnostics.add(new Diagnostic("UNSUPPORTED_OR_UNPROVED", unsupported.getMessage(), region.start(), region.length(), failureStage));
               } finally {
                  if (slice != null && remainingWork > 0 && replacements.size() == replacementsBefore && !isCancelled(monitor)) {
                     pending.addAll(regionIndex + 1, slice.parts());
                     diagnostics.add(diagnostic("SOURCE_SLICE_LOCAL_RETRY", //$NON-NLS-1$
                           "Joint search produced no applicable edit; retrying the original regions within the file budget", region)); //$NON-NLS-1$
                  }
                  // A connected memory region must not hide a useful scalar calculation.
                  // Both search and presentation have already consumed their file budget.
                  if (retryArrayScalars && !region.arrayReads().isEmpty() && remainingWork > 0
                        && replacements.size() == replacementsBefore && !isCancelled(monitor)) {
                     if (scalarAlternatives == null)
                        scalarAlternatives = new JavaComputationExtractor().extractRuntimeScalars(ast, source, options).regions();
                     var future = pending.subList(regionIndex + 1, pending.size());
                     var smaller = scalarAlternatives.stream().filter(part -> part.arrayReads().isEmpty()
                           && part.start() >= region.start() && part.start() + part.length() <= region.start() + region.length()
                           && part.length() < region.length()
                           && future.stream().noneMatch(other -> overlaps(part.start(), part.length(), other.start(), other.length()))
                           && deferredAssignments.stream().noneMatch(other -> overlaps(part.start(), part.length(), other.start(), other.length()))
                           && replacements.stream().noneMatch(other -> overlaps(part.start(), part.length(), other.offset(), other.length())))
                           .toList();
                     if (!smaller.isEmpty()) {
                        scalarRetries.addAll(smaller);
                        scheduleRetries(pending, regionIndex + 1, smaller, deferredAssignments, selectionOffset < 0);
                        diagnostics.add(diagnostic("ARRAY_SCALAR_RETRY", //$NON-NLS-1$
                              "Retrying contained scalar regions within the remaining file budget", region)); //$NON-NLS-1$
                     }
                  }
               }

               monitor.worked(1);
            }
         }
      } finally {
         monitor.done();
      }
      sourceContext.deferPrimitiveGuards(false);

      if (isCancelled(monitor)) {
         return cancelled(sourceDigest, compilerOptions);
      }

      remainingWork += iterationReserve;
      remainingWork = JavaSourceNumericBranches.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, acceptedContexts, diagnostics, remainingWork - sourceContext.takeWork());
      if (isCancelled(monitor)) return cancelled(sourceDigest, compilerOptions);
      var acceptedStreamPairs = new ArrayList<JavaNumericIterationContexts.Pair>();
      remainingWork = JavaNumericStreamOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength, compilerOptions,
            environment, replacements, evidence, diagnostics, acceptedStreamPairs, remainingWork - sourceContext.takeWork());
      if (isCancelled(monitor)) return cancelled(sourceDigest, compilerOptions);
      remainingWork = JavaFiniteSumOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, remainingWork - sourceContext.takeWork());
      if (isCancelled(monitor)) return cancelled(sourceDigest, compilerOptions);

      remainingWork = JavaRuntimeIterationOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, remainingWork - sourceContext.takeWork());
      if (isCancelled(monitor)) return cancelled(sourceDigest, compilerOptions);

      remainingWork = JavaLoopInvariantOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, remainingWork - sourceContext.takeWork());
      if (isCancelled(monitor)) return cancelled(sourceDigest, compilerOptions);

      if (selectionOffset < 0 && options.mathematicalOptIn() && options.kinds().contains(NumericKind.BIG_INTEGER)) {
         // Established whole-file regions keep their shares; residue discovery uses only the real remainder.
         remainingWork -= sourceContext.takeWork();
         if (remainingWork > 0) {
            valueWork.charge(Math.max(0, valueWork.remaining() - remainingWork));
            long beforeResidue = valueWork.used;
            if (valueWork.remaining() > 0)
               JavaValueResidueOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
                     compilerOptions, environment, replacements, evidence, diagnostics, valueWork, documentation);
            remainingWork -= valueWork.used - beforeResidue;
            sourceContext.takeWork(); // This phase's source lookups are already charged through valueWork.
         }
         if (isCancelled(monitor)) return cancelled(sourceDigest, compilerOptions);
      }

      remainingWork = JavaConstructorGuardOptimizer.optimize(ast, source, options, monitor, selectionOffset, selectionLength,
            compilerOptions, environment, replacements, evidence, diagnostics, remainingWork);

      replacements.removeAll(protectedReservations);
      MathematicalAnalysis.Analysis analysis = new MathematicalAnalysis.Analysis(replacements, diagnostics, sourceDigest, compilerOptions, evidence, documentation.edits(source),
            JavaSourceContext.Checkpoint.EMPTY, List.of(), allTables);
      if (replacements.size() > 1 || !analysis.documentation().isEmpty()) {
         try {
            Document combined = new Document(source);
            var combinedEdit = analysis.newEdit();
            var diagnosticEdits = GeneratedSourceDiagnostics.edits(combinedEdit);
            combinedEdit.apply(combined);
            CompilationUnit combinedAst = checkGeneratedSource(ast, source, combined.get(), compilerOptions, options.targetJava(), monitor, environment, diagnosticEdits);
            if (!acceptedReceiverGuards.isEmpty()) {
               var receiverGuardEdits = new ArrayList<>(replacements); receiverGuardEdits.addAll(analysis.documentation());
               if (receiverGuardEdits.size() > source.length()) throw new IllegalArgumentException("VALUE_WORK_LIMIT"); //$NON-NLS-1$
               receiverGuardEdits.sort(Comparator.comparingInt(Replacement::offset).thenComparingInt(Replacement::length));
               acceptedReceiverGuards.sort(Comparator.comparingInt(ReceiverGuard::originalOffset));
               var replayWork = new JavaValueSourceSummary.Work(receiverGuardReplayBudget, options, cancellation);
               int nextEdit = 0, shift = 0;
               for (var guard : acceptedReceiverGuards) {
                  while (nextEdit < receiverGuardEdits.size()) {
                     var edit = receiverGuardEdits.get(nextEdit);
                     if (edit.offset() > guard.originalOffset() || edit.offset() == guard.originalOffset() && edit.length() != 0) break;
                     replayWork.charge(1);
                     shift += edit.replacement().length() - edit.length();
                     nextEdit++;
                  }
                  guard.verify(combinedAst, guard.originalOffset() + shift, replayWork);
               }
            }
             if (evidence.stream().anyMatch(region -> region.fieldInversion() != null)) {
                valueWork.charge(Math.max(0, valueWork.remaining() - Math.max(0, remainingWork)));
                long beforeFieldReplay = valueWork.used;
                var allEdits = new ArrayList<>(replacements); allEdits.addAll(analysis.documentation());
                for (var region : evidence) if (region.fieldInversion() != null)
                   JavaFieldInversionOptimizer.verifyCombined(combinedAst, combined.get(), region, allEdits, valueWork);
                remainingWork -= valueWork.used - beforeFieldReplay;
             }
            if(evidence.stream().anyMatch(region->region.fixedPower()!=null)) {
               valueWork.charge(Math.max(0,valueWork.remaining()-Math.max(0,remainingWork)));
               long beforePowerReplay=valueWork.used;
               for (var region : evidence) if(region.fixedPower()!=null)
                  JavaFixedPowerOptimizer.verifyCombined(combinedAst,combined.get(),region,options,valueWork);
               remainingWork-=valueWork.used-beforePowerReplay;
            }
            if (evidence.stream().anyMatch(JavaOrderedPowerOptimizer::isRegion)) {
               valueWork.charge(Math.max(0, valueWork.remaining() - Math.max(0, remainingWork)));
               long beforeOrderedReplay = valueWork.used;
               var allEdits = new ArrayList<>(replacements);
               allEdits.addAll(analysis.documentation());
               for (var region : evidence) if (JavaOrderedPowerOptimizer.isRegion(region))
                  JavaOrderedPowerOptimizer.verifyCombined(ast, combinedAst, combined.get(), region, allEdits, options, valueWork);
               remainingWork -= valueWork.used - beforeOrderedReplay;
            }
            if (evidence.stream().anyMatch(region -> region.fieldRoot() != null)) {
               valueWork.charge(Math.max(0, valueWork.remaining() - Math.max(0, remainingWork)));
               long before = valueWork.used;
               var allEdits = new ArrayList<>(replacements);
               allEdits.addAll(analysis.documentation());
               for (var region : evidence) if (region.fieldRoot() != null)
                  JavaGuardedFieldOptimizer.verify(combinedAst, combined.get(), region, allEdits, options, environment, monitor, valueWork);
               remainingWork -= valueWork.used - before;
            }
            if (evidence.stream().anyMatch(region -> JavaRationalDenominatorOptimizer.isRegion(region)
                  || JavaQuadraticDenominatorOptimizer.isRegion(region) || JavaValueDenominatorOptimizer.isRegion(region) || JavaByteFieldPowerOptimizer.isRegion(region)
                  || JavaComputedBytePacking.isRegion(region))) {
               valueWork.charge(Math.max(0, valueWork.remaining() - Math.max(0, remainingWork)));
               long beforeDenominatorReplay = valueWork.used;
               var allEdits = new ArrayList<>(replacements);
               allEdits.addAll(analysis.documentation());
               for (var region : evidence) {
                  if (JavaByteFieldPowerOptimizer.isRegion(region))
                     JavaByteFieldPowerOptimizer.verifyCombined(ast, source, combinedAst, combined.get(), region, allEdits, options, valueWork);
                  if (JavaComputedBytePacking.isRegion(region))
                     JavaComputedBytePacking.verifyCombined(ast, source, combinedAst, combined.get(), region, allEdits, options, valueWork);
                  if (JavaRationalDenominatorOptimizer.isRegion(region))
                     JavaRationalDenominatorOptimizer.verifyCombined(combinedAst, combined.get(), region, allEdits, options, valueWork);
                  if (JavaQuadraticDenominatorOptimizer.isRegion(region))
                     JavaQuadraticDenominatorOptimizer.verifyCombined(combinedAst, combined.get(), region, allEdits, valueWork);
                  if (JavaValueDenominatorOptimizer.isRegion(region))
                     JavaValueDenominatorOptimizer.verifyCombined(combinedAst, combined.get(), region, allEdits, options, environment, monitor, valueWork);
               }
               remainingWork -= valueWork.used - beforeDenominatorReplay;
            }
            if (evidence.stream().anyMatch(region -> region.orderedInputPrefix() != null || region.tableLoopInterchange() != null)) {
               valueWork.charge(Math.max(0, valueWork.remaining() - Math.max(0, remainingWork)));
               long previous = valueWork.used;
               var edits = new ArrayList<>(replacements);
               edits.addAll(analysis.documentation());
               for (var region : evidence) if (region.orderedInputPrefix() != null || region.tableLoopInterchange() != null) {
                  int start = region.offset();
                  for (var edit : edits) if (edit.offset() + edit.length() <= region.offset()) {
                     start += edit.replacement().length() - edit.length();
                  }
                  if (region.tableLoopInterchange() != null)
                     JavaTableLoopInterchange.replay(ast, combinedAst, region.tableLoopInterchange(), start, region.replacement().length(), valueWork);
                  else JavaOrderedInputPrefix.replay(ast, combinedAst, region.orderedInputPrefix(), start, region.replacement().length(), valueWork);
               }
               remainingWork -= valueWork.used - previous;
            }
            for (var region : acceptedContexts) JavaExpressionContexts.verifyBoundary(ast, combinedAst, region, replacements);
            for (var pair : acceptedStreamPairs) JavaNumericStreamOptimizer.verifyBoundary(ast, combinedAst, pair, replacements);
            var scheduleWork = new JavaLoopInvariantAnalysis.Work(Math.max(0, remainingWork), cancellation);
            for (var region : evidence) if (region.scheduling() != null)
               JavaLoopInvariantOptimizer.verifySchedule(ast, combinedAst, source, combined.get(), region, replacements,
                     options, scheduleWork);
            remainingWork -= scheduleWork.used;
            for (var region : evidence) if (region.finiteSum() != null) {
               long allowance = Math.min(40000, remainingWork / 2);
               if (allowance < 10000) throw new JavaLoopInvariantAnalysis.Limit();
               remainingWork -= 2 * allowance;
               var allEdits = new ArrayList<>(replacements); allEdits.addAll(analysis.documentation());
               JavaFiniteSumOptimizer.verify(ast, combinedAst, source, combined.get(), region, allEdits,
                     options, allowance, cancellation);
            }
            var constructorWork = new JavaLoopInvariantAnalysis.Work(Math.max(0, remainingWork), cancellation);
            for (var region : evidence) if (region.constructorGuard() != null) {
               var allEdits = new ArrayList<>(replacements);
               allEdits.addAll(analysis.documentation());
               JavaConstructorGuardOptimizer.verify(combinedAst, combined.get(), region, allEdits, constructorWork);
            }
            remainingWork -= constructorWork.used;
            for (var region : evidence) if (region.runtimeIteration() != null) {
               var allEdits = new ArrayList<>(replacements); allEdits.addAll(analysis.documentation());
               remainingWork -= JavaRuntimeIterationOptimizer.verify(ast, combinedAst, source, combined.get(), region,
                     allEdits, options, remainingWork, cancellation);
            }
         } catch (IllegalArgumentException | BadLocationException | JavaLoopInvariantAnalysis.Limit invalidEdits) {
            diagnostics.add(new MathematicalAnalysis.Diagnostic("COMBINED_EDITS_INVALID", invalidEdits.getMessage(), 0, source.length()));
            return new MathematicalAnalysis.Analysis(List.of(), diagnostics, sourceDigest, compilerOptions);
         }
      }

      return isCancelled(monitor) ? cancelled(sourceDigest, compilerOptions) : analysis;
   }

   /** Preserve the existing task allocation before spending the remainder on new contexts. */
   private static long optimizeSourceTasks(CompilationUnit ast, String source, MathCleanUpOptions options, IProgressMonitor monitor,
         int selectionOffset, int selectionLength, SourceEnvironment environment, Map<String, String> compilerOptions,
         JavaSourceContext sourceContext, List<Replacement> replacements, List<VerifiedRegion> evidence,
         List<Diagnostic> diagnostics, long remainingWork) {
      if (options.safety() != SafetyProfile.PRESERVE_JAVA || remainingWork < 6000) return remainingWork;
      var tasks = new JavaComputationExtractor().extractTasks(ast, source, options).tasks().stream()
            .filter(task -> task.plan().outputs().size() > 1)
            .filter(task -> selectionOffset < 0 || overlaps(task.start(), task.length(), selectionOffset, Math.max(1, selectionLength)))
            .filter(task -> replacements.stream().noneMatch(edit -> overlaps(task.start(), task.length(), edit.offset(), edit.length())))
            .toList();
      remainingWork -= sourceContext.takeWork();
      for (int i = 0; i < tasks.size() && remainingWork >= 6000 && !isCancelled(monitor); i++) {
         var task = tasks.get(i);
         long allowance = remainingWork / (tasks.size() - i);
         if (allowance < 6000) continue;
         remainingWork -= allowance;
         try {
            var attempt = JavaTaskSourceRewriter.optimizeWithRemaining(ast, source, task, options, allowance, monitor, compilerOptions, environment);
            remainingWork += attempt.remaining();
            attempt.applied().ifPresent(applied -> {
               replacements.add(applied.replacement()); evidence.add(applied.evidence());
               diagnostics.add(new Diagnostic("VERIFIED_SOURCE_TASK", applied.replacement().description(), task.start(), task.length(), Stage.PROOF)); //$NON-NLS-1$
            });
         } catch (JavaTaskSourceRewriter.BudgetOverrun exceeded) {
            remainingWork -= exceeded.additional;
            diagnostics.add(new Diagnostic("BUDGET_EXCEEDED", exceeded.getMessage(), task.start(), task.length(), Stage.BUDGET)); //$NON-NLS-1$
         } catch (IllegalArgumentException | UnsupportedOperationException unavailable) {
            diagnostics.add(new Diagnostic("SOURCE_TASK_NOT_REALIZED", unavailable.getMessage(), task.start(), task.length(), Stage.EMISSION)); //$NON-NLS-1$
         }
      }
      return remainingWork;
   }

   /** Carries one request deadline through every source pass and parser callback. */
   private static final class RequestMonitor extends ProgressMonitorWrapper {
      private final JavaValueSourceSummary.Work work;
      RequestMonitor(IProgressMonitor parent, JavaValueSourceSummary.Work work) { super(parent); this.work = work; }
      @Override public boolean isCanceled() { return work.isCancelled(); }
   }

   static CancellationToken cancellation(IProgressMonitor monitor, MathCleanUpOptions options) {
      return monitor instanceof RequestMonitor request ? request.work
            : new JavaValueSourceSummary.Work(options.workBudget(), options, () -> isCancelled(monitor));
   }

   static CancellationToken deadline(CancellationToken parent, MathCleanUpOptions options) {
      return parent instanceof JavaValueSourceSummary.Work ? parent
            : new JavaValueSourceSummary.Work(options.workBudget(), options, parent);
   }

   static OptimizationBudget optimizationBudget(MathCleanUpOptions options, long amount, CancellationToken token) {
      return token instanceof JavaValueSourceSummary.Work work ? work.budget(amount, options) : options.optimizationBudget(amount);
   }

   static OptimizationRequest remainingTime(OptimizationRequest request, CancellationToken token) {
      if (!(token instanceof JavaValueSourceSummary.Work work)) return request;
      return new OptimizationRequest(request.plan(), request.sourceTrace(), request.selectedKinds(), request.semanticsRevision(),
            request.assumptions(), request.safetyProfile(), request.goal(), work.remainingTime(request.budget()), request.checkedPolicy());
   }

   /** Interrupts abort the entire invocation, never just the current candidate. */
   static boolean isCancelled(IProgressMonitor monitor) {
      if (Thread.currentThread().isInterrupted()) {
         throw new OperationCanceledException("Mathematics analysis interrupted");
      }
      return monitor.isCanceled();
   }

   private static OptimizationResult optimizeRegion(ComputationOptimizer optimizer, OptimizationRequest request,
         CancellationToken cancellation, CandidateRanking ranking) {
      // The SDK checks this same bounded DAG envelope when it starts the search.
      // Reject an unrepresentable source before preparing proof evidence for its expanded trace.
      try {
         request.plan().searchExpression();
      } catch (IllegalArgumentException invalid) {
         if ("expanded frontier AST exceeds transport bound".equals(invalid.getMessage())) //$NON-NLS-1$
            return new OptimizationResult.Unsupported(invalid.getMessage());
         // Keep the SDK's original diagnostics and work accounting for other preparation failures.
      }
      return optimizer.optimize(request, cancellation, ranking);
   }

   private static long failedPreparationWork(long allocation, long remainingWork) {
      long unreported = Math.min(remainingWork,
            de.regelsuche.search.program.JointComputationPlan.MAX_RESOLUTION_WORK
                  + de.regelsuche.search.program.JointComputationPlan.MAX_NODES);
      // Unknown/legacy Unsupported has no work counter: earlier trace checks may already have
      // spent the request allowance before this last bounded preparation failed.
      return unreported + Math.min(remainingWork - unreported, allocation);
   }

   static long consumedWork(OptimizationResult result, long allocation) {
      if (result instanceof NoImprovement ordinary) return ordinary.work();
      if (result instanceof OptimizationResult.Inconclusive inconclusive && inconclusive.work() >= 0) return inconclusive.work();
      if (result instanceof OptimizationResult.Unsupported unsupported && unsupported.work() >= 0) return unsupported.work();
      if (result instanceof BudgetExceeded exceeded)
         return exceeded.hasCompleteWorkAccounting() ? exceeded.work() : Math.max(allocation, exceeded.work());
      return allocation;
   }

   private static long regionAllowance(List<JavaComputationRegion> pending, int index, long remainingWork) {
      long total = 0;
      for (int i = index; i < pending.size(); i++) total += regionWeight(pending.get(i));
      return Math.max(1L, remainingWork * regionWeight(pending.get(index)) / total);
   }

   private static void scheduleRetries(List<JavaComputationRegion> pending, int index, List<JavaComputationRegion> retries,
         List<JavaComputationRegion> deferredAssignments, boolean wholeFile) {
      var immediate = new ArrayList<JavaComputationRegion>();
      for (var retry : retries) {
         if (wholeFile && incomingIntegralAssignment(retry)) deferredAssignments.add(retry);
         else immediate.add(retry);
      }
      pending.addAll(index, immediate);
   }

   private static boolean incomingIntegralAssignment(JavaComputationRegion region) {
      if (region.outputs().size() != 1 || !region.internalBindings().isEmpty()) return false;
      var output = region.outputs().getFirst();
      return !output.declaration() && !output.returnValue() && !output.arrayStore() && output.declaredKind().integral()
            && output.declaredKind() != NumericKind.BIG_INTEGER;
   }

   private static int regionWeight(JavaComputationRegion region) {
      return Math.clamp(region.trace().occurrences().size(), 1, 64);
   }

   private static boolean overlaps(int leftStart, int leftLength, int rightStart, int rightLength) {
      return leftStart < (long) rightStart + rightLength && rightStart < (long) leftStart + leftLength;
   }

   private static String rewriteValues(CompilationUnit ast, String source, JavaComputationRegion region, Map<String, String> values, Map<String, String> compilerOptions) {
      return JavaRegionSourceRewriter.rewrite(ast, source, region, values, compilerOptions);
   }

   /** The first statement's indentation is outside the edit; only generated continuation lines need it. */
   private static String indentGenerated(String generated, String source, int offset) {
      int lineStart = Math.max(source.lastIndexOf('\n', offset - 1), source.lastIndexOf('\r', offset - 1)) + 1;
      int indentationEnd = lineStart;
      while (indentationEnd < offset && (source.charAt(indentationEnd) == ' ' || source.charAt(indentationEnd) == '\t')) indentationEnd++;
      String indentation = source.substring(lineStart, indentationEnd);
      int newline = source.indexOf('\n', offset);
      if (newline < 0) newline = source.indexOf('\n');
      String delimiter = newline >= 0 && newline > 0 && source.charAt(newline - 1) == '\r' ? "\r\n"
            : newline < 0 && source.indexOf('\r') >= 0 ? "\r" : "\n";
      return generated.replace("\n", delimiter + indentation);
   }

   private static boolean matchesAstSource(CompilationUnit original, String source, Map<String, String> options, int targetJava,
         Consumer<MethodInvocation> originalCalls, Consumer<VariableDeclarationFragment> originalDeclarations) {
      return matchesAstSource(original, source, options, targetJava, originalCalls, originalDeclarations, null, null);
   }

   static boolean matchesAstSource(CompilationUnit original, String source, Map<String,String> options, int targetJava,
         LongConsumer charge, IProgressMonitor monitor) {
      return matchesAstSource(original, source, options, targetJava, null, null, charge, monitor);
   }

   private static boolean matchesAstSource(CompilationUnit original, String source, Map<String,String> options, int targetJava,
         Consumer<MethodInvocation> originalCalls, Consumer<VariableDeclarationFragment> originalDeclarations, LongConsumer charge, IProgressMonitor monitor) {
      if (original.getCommentList() == null) return false;
      var originalPositions = sourcePositions(original, originalCalls, originalDeclarations, charge);
      // Standalone clients can parse structured Javadoc with either setting.
      // Retry only that parser setting: syntax, documented text and source
      // positions must still match exactly; no stale-source guard is bypassed.
      for (String documentation : List.of(JavaCore.ENABLED, JavaCore.DISABLED)) {
         if (charge != null) charge.accept(4L * source.length());
         ASTParser parser = ASTParser.newParser(original.getAST().apiLevel());
         parser.setSource(source.toCharArray());
         HashMap<String, String> compilerOptions = new HashMap<>(options);
         if (compilerOptions.isEmpty()) {
            JavaCore.setComplianceOptions(targetJava == 8 ? "1.8" : Integer.toString(targetJava), compilerOptions);
         }
         compilerOptions.put(JavaCore.COMPILER_DOC_COMMENT_SUPPORT, documentation);
         parser.setCompilerOptions(compilerOptions);
         CompilationUnit parsed = (CompilationUnit) parser.createAST(monitor);
         var parsedPositions = sourcePositions(parsed, null, null, charge);
         if (charge != null) charge.accept(originalPositions.size() + (long)parsedPositions.size());
         if (originalPositions.equals(parsedPositions) && original.subtreeMatch(new ASTMatcher(true), parsed)) return true;
      }
      return false;
   }

   private static final class SourceDiscoveryLimit extends RuntimeException {
      private static final long serialVersionUID = 1L;
      SourceDiscoveryLimit(IllegalArgumentException cause) { super(cause); }
   }

   private static List<Integer> sourcePositions(CompilationUnit ast, Consumer<MethodInvocation> originalCalls,
         Consumer<VariableDeclarationFragment> originalDeclarations, LongConsumer charge) {
      final ArrayList<Integer> positions = new ArrayList<>();
      ast.accept(new ASTVisitor() {
         private int depth;
         public void preVisit(ASTNode node) {
            if (charge != null) {
               charge.accept(1);
               if (++depth > 128) throw new IllegalArgumentException("SOURCE_DEPTH_LIMIT"); //$NON-NLS-1$
            }
            positions.add(node.getStartPosition());
            positions.add(node.getLength());
         }
         @Override public void postVisit(ASTNode node) { if (charge != null) depth--; }
         @Override public boolean visit(MethodInvocation call) {
            // Share only the mandatory bound-original walk; reparsed comparison ASTs never populate this list.
            if (originalCalls != null) originalCalls.accept(call);
            return true;
         }
         @Override public boolean visit(VariableDeclarationFragment declaration) {
            // Candidate routing shares the mandatory walk; full structural discovery is separately charged.
            if (originalDeclarations != null) originalDeclarations.accept(declaration);
            return true;
         }
      });
      // Line/block comments are detached from the ordinary AST walk.
      for (Object entry : ast.getCommentList()) {
         if (charge != null) charge.accept(1);
         var comment = (org.eclipse.jdt.core.dom.Comment) entry;
         positions.add(comment.getNodeType());
         positions.add(comment.getStartPosition());
         positions.add(comment.getLength());
      }
      return positions;
   }

   private record ReceiverGuard(int originalOffset, int relativeOffset, int length) {
      void verify(CompilationUnit ast, int replacementStart, JavaValueSourceSummary.Work work) {
         work.charge(length);
         int start = replacementStart + relativeOffset;
         ASTNode node = NodeFinder.perform(ast, start, length);
         if (!(node instanceof org.eclipse.jdt.core.dom.Expression guard) || node.getStartPosition() != start || node.getLength() != length)
            throw new IllegalArgumentException("RECEIVER_GUARD_RANGE"); //$NON-NLS-1$
         JavaValueGuardBindings.verifyNonNullCalls(guard, work);
      }
   }

   private static String guardedSource(
      CompilationUnit ast, String source, JavaComputationRegion region, String prelude, String guard, JavaComputationEmitter.Emission emitted
   ) {
      StringBuilder declarations = new StringBuilder();
      String original = source.substring(region.start(), region.start() + region.length());
      StringBuilder fallback = new StringBuilder(original);

      var escaping = region.outputs().stream().filter(output -> !output.returnValue())
            .map(JavaComputationRegion.OutputBinding::bindingKey).collect(Collectors.toSet());
      var bindings = new ArrayList<>(region.outputs());
      bindings.addAll(region.internalBindings());
      bindings.sort(Comparator.comparingInt(JavaComputationRegion.OutputBinding::statementStart).reversed());
      for (JavaComputationRegion.OutputBinding output : bindings) {
         if (output.declaration() && escaping.contains(output.bindingKey())) {
            String declarationPrefix = source.substring(output.statementStart(), output.initializerStart());
            int equalsOffset = declarationPrefix.lastIndexOf(61);
            if (equalsOffset < 0) {
               throw new IllegalArgumentException("DECLARATION_SHAPE_CHANGED");
            }

            String declaration = declarationPrefix.substring(0, equalsOffset).stripTrailing();
            if (!(NodeFinder.perform(ast, output.statementStart(), output.statementLength()) instanceof VariableDeclarationStatement statement)) {
               throw new IllegalArgumentException("DECLARATION_SHAPE_CHANGED");
            }

            if (statement.getType().isVar()) {
               int typeOffset = statement.getType().getStartPosition() - output.statementStart();
               declaration = declaration.substring(0, typeOffset) + javaType(output.declaredKind()) + declaration.substring(typeOffset + statement.getType().getLength());
            }

            declarations.insert(0, declaration + ";\n");
            fallback.replace(output.statementStart() - region.start(), output.initializerStart() - region.start(), output.javaName() + " = ");
         }
      }

      StringBuilder branch = new StringBuilder(emitted.statements());

      for (JavaComputationRegion.OutputBinding output : region.outputs()) {
         branch.append(output.returnValue() ? "return " : output.javaName() + " = ")
               .append(emitted.outputValues().get(output.id())).append(";\n");
      }

      return indentGenerated(declarations + prelude + "if (" + guard + ") {\n" + branch + "} else {\n", source, region.start())
            + indentGenerated("// " + JavaComputationExtractor.ORIGINAL_FALLBACK_MARKER + "\n", source, region.start())
            + fallback + indentGenerated("\n}", source, region.start());
   }

   static CompilationUnit checkGeneratedSource(
      CompilationUnit original, String source, String generated, Map<String, String> compilerOptions, int targetJava, IProgressMonitor monitor, MathematicalAnalysis.SourceEnvironment environment,
      List<GeneratedSourceDiagnostics.Edit> edits
   ) {
      CompilationUnit generatedAst = parseSource(original, generated, compilerOptions, targetJava, monitor, environment);
      GeneratedSourceDiagnostics.verify(original, source, generatedAst, generated, edits, monitor);
      return generatedAst;
   }

   static CompilationUnit parseSource(CompilationUnit original, String generated, Map<String,String> compilerOptions,
         int targetJava, IProgressMonitor monitor, SourceEnvironment environment) {
      ASTParser parser = ASTParser.newParser(original.getAST().apiLevel());
      if (original.getJavaElement() != null) {
         parser.setProject(original.getJavaElement().getJavaProject());
         parser.setUnitName(original.getJavaElement().getPath().toPortableString());
      } else if (environment != null) {
         parser.setEnvironment(
            environment.classpath().toArray(String[]::new),
            environment.sourcepath().toArray(String[]::new),
            environment.encodings().isEmpty() ? null : environment.encodings().toArray(String[]::new),
            true
         );
         parser.setUnitName(environment.unitName());
      } else {
         parser.setEnvironment(new String[0], new String[0], null, true);
         String typeName = "Calculation";

         for (Object topLevel : original.types()) {
            if (topLevel instanceof AbstractTypeDeclaration type) {
               typeName = type.getName().getIdentifier();
               if (Modifier.isPublic(type.getModifiers())) {
                  break;
               }
            }
         }

         String packagePath = original.getPackage() == null ? "" : original.getPackage().getName().getFullyQualifiedName().replace('.', '/') + "/";
         parser.setUnitName(packagePath + typeName + ".java");
      }

      HashMap<String, String> effectiveOptions = new HashMap<>(compilerOptions);
      if (effectiveOptions.isEmpty()) {
         JavaCore.setComplianceOptions(targetJava == 8 ? "1.8" : Integer.toString(targetJava), effectiveOptions);
      }

      parser.setCompilerOptions(effectiveOptions);
      parser.setResolveBindings(true);
      parser.setSource(generated.toCharArray());
      return (CompilationUnit)parser.createAST(monitor);
   }

   static CompilationUnit checkGeneratedSource(CompilationUnit original, String source, String generated, Map<String,String> compilerOptions,
         int targetJava, IProgressMonitor monitor, SourceEnvironment environment, int offset, int length, int replacementLength) {
      return checkGeneratedSource(original, source, generated, compilerOptions, targetJava, monitor, environment,
            List.of(new GeneratedSourceDiagnostics.Edit(offset,length,replacementLength)));
   }

   static Map<String,String> compilerOptions(CompilationUnit ast, SourceEnvironment environment) {
      return ast.getJavaElement() != null ? Map.copyOf(ast.getJavaElement().getJavaProject().getOptions(true))
            : environment == null ? Map.of() : environment.compilerOptions();
   }

   static String javaType(NumericKind kind) {
      return kind == NumericKind.BIG_INTEGER ? "java.math.BigInteger" : kind.name().toLowerCase(Locale.ROOT);
   }

   private static MathematicalAnalysis.Diagnostic diagnostic(String code, String message, JavaComputationRegion region) {
      return new MathematicalAnalysis.Diagnostic(code, message, region.start(), region.length());
   }

   private static MathematicalAnalysis.Analysis cancelled(String sourceDigest, Map<String, String> compilerOptions) {
      return new MathematicalAnalysis.Analysis(
         List.of(), List.of(new MathematicalAnalysis.Diagnostic("CANCELLED", "Analysis cancelled; source unchanged", 0, 0)), sourceDigest, compilerOptions
      );
   }

   static String digest(String source) {
      try {
         return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8)));
      } catch (NoSuchAlgorithmException unavailable) {
         throw new IllegalStateException(unavailable);
      }
   }

   public record Analysis(
      List<MathematicalAnalysis.Replacement> replacements,
      List<MathematicalAnalysis.Diagnostic> diagnostics,
      String sourceDigest,
      Map<String, String> compilerOptions,
      List<MathematicalAnalysis.VerifiedRegion> evidence,
      List<MathematicalAnalysis.Replacement> documentation,
      @com.fasterxml.jackson.annotation.JsonIgnore JavaSourceContext.Checkpoint sourceDependencies,
      List<JavaSourceContext.Receipt> sourceDependencyReceipts,
      List<JavaByteTableAccumulation> byteTableAccumulations
   ) {
      public Analysis(
         List<MathematicalAnalysis.Replacement> replacements,
         List<MathematicalAnalysis.Diagnostic> diagnostics,
         String sourceDigest,
         Map<String, String> compilerOptions,
         List<MathematicalAnalysis.VerifiedRegion> evidence,
         List<MathematicalAnalysis.Replacement> documentation,
         JavaSourceContext.Checkpoint sourceDependencies,
         List<JavaSourceContext.Receipt> sourceDependencyReceipts,
         List<JavaByteTableAccumulation> byteTableAccumulations
      ) {
         replacements = List.copyOf(replacements);
         diagnostics = List.copyOf(diagnostics);
         compilerOptions = Map.copyOf(compilerOptions);
         evidence = List.copyOf(evidence);
         for (var region : evidence) if (region.tableLoopInterchange() != null && region.tableLoopInterchange().kernel() != null
               && !replacements.contains(region.tableLoopInterchange().kernel().member()))
            throw new IllegalArgumentException("TABLE_LOOP_INTERCHANGE_HELPER_MISSING"); //$NON-NLS-1$
         this.replacements = replacements;
         this.diagnostics = diagnostics;
         this.sourceDigest = sourceDigest;
         this.compilerOptions = compilerOptions;
         this.evidence = evidence;
         this.documentation = List.copyOf(documentation);
         sourceDependencyReceipts = sourceDependencyReceipts == null ? List.of() : List.copyOf(sourceDependencyReceipts);
         this.sourceDependencies = sourceDependencies == null
               ? (sourceDependencyReceipts.isEmpty() ? JavaSourceContext.Checkpoint.EMPTY
                     : JavaSourceContext.Checkpoint.detached(sourceDependencyReceipts)) : sourceDependencies;
         if (!sourceDependencyReceipts.equals(this.sourceDependencies.receipts()))
            throw new IllegalArgumentException("SOURCE_RECEIPTS_DIFFER_FROM_CONTEXT"); //$NON-NLS-1$
         this.sourceDependencyReceipts = sourceDependencyReceipts;
         this.byteTableAccumulations = byteTableAccumulations == null ? List.of() : List.copyOf(byteTableAccumulations);
      }

      public Analysis(List<Replacement> replacements, List<Diagnostic> diagnostics, String sourceDigest,
            Map<String, String> compilerOptions, List<VerifiedRegion> evidence, List<Replacement> documentation,
            JavaSourceContext.Checkpoint sourceDependencies, List<JavaSourceContext.Receipt> sourceDependencyReceipts) {
         this(replacements, diagnostics, sourceDigest, compilerOptions, evidence, documentation, sourceDependencies,
               sourceDependencyReceipts, List.of());
      }

      public Analysis(List<Replacement> replacements, List<Diagnostic> diagnostics, String sourceDigest,
            Map<String, String> compilerOptions, List<VerifiedRegion> evidence, List<Replacement> documentation,
            JavaSourceContext.Checkpoint sourceDependencies) {
         this(replacements, diagnostics, sourceDigest, compilerOptions, evidence, documentation, sourceDependencies,
               sourceDependencies == null ? List.of() : sourceDependencies.receipts());
      }

      public Analysis(List<Replacement> replacements, List<Diagnostic> diagnostics, String sourceDigest,
            Map<String, String> compilerOptions, List<VerifiedRegion> evidence, List<Replacement> documentation) {
         this(replacements, diagnostics, sourceDigest, compilerOptions, evidence, documentation, JavaSourceContext.Checkpoint.EMPTY);
      }

      public Analysis(List<Replacement> replacements, List<Diagnostic> diagnostics, String sourceDigest,
            Map<String, String> compilerOptions, List<VerifiedRegion> evidence) {
         this(replacements, diagnostics, sourceDigest, compilerOptions, evidence, List.of());
      }

      public Analysis(List<MathematicalAnalysis.Replacement> replacements, List<MathematicalAnalysis.Diagnostic> diagnostics, String sourceDigest, Map<String, String> compilerOptions) {
         this(replacements, diagnostics, sourceDigest, compilerOptions, List.of());
      }

      public boolean changed() {
         return !this.replacements.isEmpty();
      }

      public boolean matches(String source, Map<String, String> options) {
         return this.sourceDigest.equals(MathematicalAnalysis.digest(source)) && this.compilerOptions.equals(options) && sourceDependencies.current()
               && evidence.stream().allMatch(region->region.sourcePlan()==null || region.sourcePlan().valueRuntime()==null || region.sourcePlan().valueRuntime().current());
      }

      public TextEdit newEdit() {
         sourceDependencies.requireCurrent();
         MultiTextEdit edit = new MultiTextEdit();

         for (MathematicalAnalysis.Replacement replacement : this.replacements) {
            evidence.stream().filter(e -> e.offset() == replacement.offset() && e.sourceNumericBranch() != null)
                  .forEach(e -> {
                     if (!sourceDigest.equals(e.sourceNumericBranch().sourceSha256()))
                        throw new IllegalArgumentException("SOURCE_NUMERIC_BRANCH_VERSION_DIFFERS"); //$NON-NLS-1$
                  });
            var plan = evidence.stream().filter(e -> e.offset() == replacement.offset() && e.length() == replacement.length()
                  && e.replacement().equals(replacement.replacement())).map(VerifiedRegion::sourcePlan).filter(Objects::nonNull).findFirst();
            if (plan.isPresent()) {
               if (!plan.get().sourceSha256().equals(sourceDigest)) throw new IllegalArgumentException("SOURCE_PLAN_VERSION_DIFFERS"); //$NON-NLS-1$
               edit.addChild(plan.get().newEdit());
            } else edit.addChild(new ReplaceEdit(replacement.offset(), replacement.length(), replacement.replacement()));
         }
         for (MathematicalAnalysis.Replacement note : documentation) {
            edit.addChild(new ReplaceEdit(note.offset(), note.length(), note.replacement()));
         }

         return edit;
      }
   }

   public enum Stage { SOURCE, SEARCH, SEARCH_OR_PROOF, PROOF, EMISSION, COST, BUDGET, CANCELLATION, RESULT, UNKNOWN }

   public record Diagnostic(String code, String message, int offset, int length, Stage stage) {
      public Diagnostic {
         Objects.requireNonNull(code);
         if (stage == null) stage = stageFor(code);
      }
      /** Old reports and source clients remain readable; unknown categories are not guessed. */
      public Diagnostic(String code, String message, int offset, int length) {
         this(code, message, offset, length, stageFor(code));
      }
      private static Stage stageFor(String code) {
         return switch (code) {
            case "SIDE_EFFECT_BOUNDARY", "SOURCE_SLICE_CONNECTED", "SOURCE_SLICE_LIMIT", "SOURCE_SLICE_LOCAL_RETRY", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                 "PINNED_SOURCE_EFFECT", "STALE_AST_SOURCE", "EXCLUDED_FILE", "EXCLUSION_REQUIRES_FILE_CONTEXT" -> Stage.SOURCE; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            case "NOIMPROVEMENT" -> Stage.SEARCH; //$NON-NLS-1$
            case "INCONCLUSIVE", "UNSUPPORTED" -> Stage.SEARCH_OR_PROOF; //$NON-NLS-1$ //$NON-NLS-2$
            case "REVERIFICATION_FAILED" -> Stage.PROOF; //$NON-NLS-1$
            case "COMBINED_EDITS_INVALID" -> Stage.EMISSION; //$NON-NLS-1$
            case "NO_RUNTIME_IMPROVEMENT", "GUARD_COST_EXCEEDS_BENEFIT", "ARRAY_CAPTURE_COST_EXCEEDS_BENEFIT" -> Stage.COST; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            case "BUDGET_EXCEEDED", "BUDGETEXCEEDED" -> Stage.BUDGET; //$NON-NLS-1$ //$NON-NLS-2$
            case "CANCELLED" -> Stage.CANCELLATION; //$NON-NLS-1$
            case "VERIFIED_CANDIDATE" -> Stage.RESULT; //$NON-NLS-1$
            default -> Stage.UNKNOWN;
         };
      }
   }

   public record Replacement(int offset, int length, String replacement, String description) {
   }

   public record SourceEnvironment(String unitName, List<String> classpath, List<String> sourcepath, List<String> encodings,
         Map<String,String> compilerOptions) {
      public SourceEnvironment(String unitName, List<String> classpath, List<String> sourcepath, List<String> encodings) {
         this(unitName,classpath,sourcepath,encodings,Map.of());
      }
      public SourceEnvironment {
         Objects.requireNonNull(unitName);
         classpath = List.copyOf(classpath); sourcepath = List.copyOf(sourcepath); encodings = List.copyOf(encodings);
         compilerOptions = Map.copyOf(compilerOptions);
         if (unitName.isBlank() || !encodings.isEmpty() && encodings.size() != sourcepath.size())
            throw new IllegalArgumentException("INVALID_SOURCE_ENVIRONMENT"); //$NON-NLS-1$
      }
   }

   public record VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
      String original, String replacement, ComputationExplanation explanation, JavaSourceRewritePlan sourcePlan,
      LoopSchedulingEvidence scheduling, FiniteSumEvidence finiteSum, RuntimeIterationEvidence runtimeIteration,
      SourceNumericBranchEvidence sourceNumericBranch, FixedPowerEvidence fixedPower, ValueInverseEvidence valueInverse,
      FieldInversionEvidence fieldInversion, ConstructorGuardEvidence constructorGuard, FieldRootEvidence fieldRoot,
      JavaOrderedInputPrefix.Evidence orderedInputPrefix, JavaTableLoopInterchange.Evidence tableLoopInterchange) {
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement, ComputationExplanation explanation, JavaSourceRewritePlan sourcePlan,
            LoopSchedulingEvidence scheduling, FiniteSumEvidence finiteSum, RuntimeIterationEvidence runtimeIteration,
            SourceNumericBranchEvidence sourceNumericBranch, FixedPowerEvidence fixedPower, ValueInverseEvidence valueInverse,
            FieldInversionEvidence fieldInversion, ConstructorGuardEvidence constructorGuard, FieldRootEvidence fieldRoot,
            JavaOrderedInputPrefix.Evidence orderedInputPrefix) {
         this(offset, length, proof, cost, original, replacement, explanation, sourcePlan, scheduling, finiteSum, runtimeIteration,
               sourceNumericBranch, fixedPower, valueInverse, fieldInversion, constructorGuard, fieldRoot, orderedInputPrefix, null);
      }
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement, ComputationExplanation explanation, JavaSourceRewritePlan sourcePlan,
            LoopSchedulingEvidence scheduling, FiniteSumEvidence finiteSum, RuntimeIterationEvidence runtimeIteration,
            SourceNumericBranchEvidence sourceNumericBranch, FixedPowerEvidence fixedPower, ValueInverseEvidence valueInverse,
            FieldInversionEvidence fieldInversion, ConstructorGuardEvidence constructorGuard, FieldRootEvidence fieldRoot) {
         this(offset, length, proof, cost, original, replacement, explanation, sourcePlan, scheduling, finiteSum, runtimeIteration,
               sourceNumericBranch, fixedPower, valueInverse, fieldInversion, constructorGuard, fieldRoot, null);
      }
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement, ComputationExplanation explanation, JavaSourceRewritePlan sourcePlan,
            LoopSchedulingEvidence scheduling, FiniteSumEvidence finiteSum, RuntimeIterationEvidence runtimeIteration,
            SourceNumericBranchEvidence sourceNumericBranch, FixedPowerEvidence fixedPower, ValueInverseEvidence valueInverse,
            FieldInversionEvidence fieldInversion, ConstructorGuardEvidence constructorGuard) {
         this(offset, length, proof, cost, original, replacement, explanation, sourcePlan, scheduling, finiteSum,
               runtimeIteration, sourceNumericBranch, fixedPower, valueInverse, fieldInversion, constructorGuard, null);
      }
      public VerifiedRegion {
         if (tableLoopInterchange != null) {
            var region = tableLoopInterchange.source();
            if (sourcePlan == null || !sourcePlan.sourceSha256().equals(region.sourceSha256())
                  || offset != region.sourceStart() || length != region.sourceLength())
               throw new IllegalArgumentException("TABLE_LOOP_INTERCHANGE_SOURCE_DIFFERS"); //$NON-NLS-1$
         }
         if (orderedInputPrefix != null) {
            var inner = orderedInputPrefix.source().loops().getLast();
            if (sourcePlan == null || !sourcePlan.sourceSha256().equals(orderedInputPrefix.source().sourceSha256())
                  || offset != inner.sourceStart() || length != inner.sourceLength())
               throw new IllegalArgumentException("ORDERED_INPUT_PREFIX_SOURCE_DIFFERS"); //$NON-NLS-1$
         }
         if (sourcePlan != null) sourcePlan.requireEnvelope(offset, length, original, replacement);
         if (explanation != null && !proof.equals(explanation.verified().proof())) {
            throw new IllegalArgumentException("EXPLANATION_PROOF_BINDING_DIFFERS");
         }
      }
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement, ComputationExplanation explanation, JavaSourceRewritePlan sourcePlan,
            LoopSchedulingEvidence scheduling, FiniteSumEvidence finiteSum, RuntimeIterationEvidence runtimeIteration,
            SourceNumericBranchEvidence sourceNumericBranch, FixedPowerEvidence fixedPower, ValueInverseEvidence valueInverse,
            FieldInversionEvidence fieldInversion) {
         this(offset, length, proof, cost, original, replacement, explanation, sourcePlan, scheduling, finiteSum,
               runtimeIteration, sourceNumericBranch, fixedPower, valueInverse, fieldInversion, null);
      }
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement, ComputationExplanation explanation, JavaSourceRewritePlan sourcePlan,
            LoopSchedulingEvidence scheduling, FiniteSumEvidence finiteSum, RuntimeIterationEvidence runtimeIteration,
            SourceNumericBranchEvidence sourceNumericBranch, FixedPowerEvidence fixedPower, ValueInverseEvidence valueInverse) {
         this(offset,length,proof,cost,original,replacement,explanation,sourcePlan,scheduling,finiteSum,runtimeIteration,sourceNumericBranch,fixedPower,valueInverse,null);
      }
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement, ComputationExplanation explanation, JavaSourceRewritePlan sourcePlan,
            LoopSchedulingEvidence scheduling, FiniteSumEvidence finiteSum, RuntimeIterationEvidence runtimeIteration,
            SourceNumericBranchEvidence sourceNumericBranch, FixedPowerEvidence fixedPower) {
         this(offset,length,proof,cost,original,replacement,explanation,sourcePlan,scheduling,finiteSum,runtimeIteration,sourceNumericBranch,fixedPower,null);
      }
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement, ComputationExplanation explanation, JavaSourceRewritePlan sourcePlan,
            LoopSchedulingEvidence scheduling, FiniteSumEvidence finiteSum, RuntimeIterationEvidence runtimeIteration) {
         this(offset, length, proof, cost, original, replacement, explanation, sourcePlan, scheduling, finiteSum, runtimeIteration, null, null);
      }
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement, ComputationExplanation explanation, JavaSourceRewritePlan sourcePlan,
            LoopSchedulingEvidence scheduling, FiniteSumEvidence finiteSum, RuntimeIterationEvidence runtimeIteration,
            SourceNumericBranchEvidence sourceNumericBranch) {
         this(offset, length, proof, cost, original, replacement, explanation, sourcePlan, scheduling, finiteSum, runtimeIteration, sourceNumericBranch, null);
      }
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement, ComputationExplanation explanation, JavaSourceRewritePlan sourcePlan,
            LoopSchedulingEvidence scheduling, FiniteSumEvidence finiteSum) {
         this(offset, length, proof, cost, original, replacement, explanation, sourcePlan, scheduling, finiteSum, null);
      }
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement, ComputationExplanation explanation, JavaSourceRewritePlan sourcePlan,
            LoopSchedulingEvidence scheduling) {
         this(offset, length, proof, cost, original, replacement, explanation, sourcePlan, scheduling, null);
      }
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement, ComputationExplanation explanation, JavaSourceRewritePlan sourcePlan) {
         this(offset, length, proof, cost, original, replacement, explanation, sourcePlan, null);
      }
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement, ComputationExplanation explanation) {
         this(offset, length, proof, cost, original, replacement, explanation, null);
      }
      /** Compatibility for explicitly constructed historical report records. */
      public VerifiedRegion(int offset, int length, VerificationEvidence proof, CostAssessment cost,
            String original, String replacement) {
         this(offset, length, proof, cost, original, replacement, null);
      }
   }
}
