/* *****************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 at https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.internal.corext.fix.math;

import de.regelsuche.ast.Expr;
import de.regelsuche.ast.VariableExpr;
import de.regelsuche.sdk.optimization.JavaExpressions;
import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.NumericOperation;
import de.regelsuche.sdk.optimization.SafetyProfile;
import de.regelsuche.sdk.optimization.SemanticAssumption;
import de.regelsuche.sdk.optimization.SourceEvaluationTrace;
import de.regelsuche.sdk.optimization.SemanticAssumption.Kind;
import de.regelsuche.sdk.optimization.SourceEvaluationTrace.Occurrence;
import de.regelsuche.search.program.JointComputationPlan;
import de.regelsuche.search.program.ComputationBackend.Type;
import de.regelsuche.search.program.JointComputationPlan.Output;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.IntSummaryStatistics;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.AnonymousClassDeclaration;
import org.eclipse.jdt.core.dom.ArrayAccess;
import org.eclipse.jdt.core.dom.ArrayCreation;
import org.eclipse.jdt.core.dom.ArrayInitializer;
import org.eclipse.jdt.core.dom.Assignment;
import org.eclipse.jdt.core.dom.Block;
import org.eclipse.jdt.core.dom.CastExpression;
import org.eclipse.jdt.core.dom.CharacterLiteral;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.DoStatement;
import org.eclipse.jdt.core.dom.EnhancedForStatement;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ExpressionStatement;
import org.eclipse.jdt.core.dom.FieldAccess;
import org.eclipse.jdt.core.dom.ForStatement;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.IVariableBinding;
import org.eclipse.jdt.core.dom.IfStatement;
import org.eclipse.jdt.core.dom.InfixExpression;
import org.eclipse.jdt.core.dom.Initializer;
import org.eclipse.jdt.core.dom.LambdaExpression;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.NumberLiteral;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.eclipse.jdt.core.dom.PrefixExpression;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
import org.eclipse.jdt.core.dom.Statement;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.ThrowStatement;
import org.eclipse.jdt.core.dom.ThisExpression;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.VariableDeclarationStatement;
import org.eclipse.jdt.core.dom.WhileStatement;
import org.eclipse.jdt.core.dom.InfixExpression.Operator;

public final class JavaComputationExtractor {
   /** Reuses the scalar decoder after the value adapter has resolved receiver/local bindings. */
   static final class ScalarProjector {
      private final Builder builder;
      ScalarProjector(CompilationUnit unit, MathCleanUpOptions options) {
         builder = new Builder(unit, options, Map.of(), Set.of(), unit, true, false, false);
         builder.allowSourceHelpers = false; // The value session must admit every transitive helper itself.
      }
      Expr expression(Expression source, Map<Expression, Expr> substitutions) {
         builder.substitutions = substitutions;
         try { return builder.expression(source, false, 0); }
         catch (Rejected rejected) { throw new IllegalArgumentException(rejected.getMessage(), rejected); }
         finally { builder.substitutions = Map.of(); }
      }
      SourceEvaluationTrace trace() { return new SourceEvaluationTrace(builder.trace); }
      int tracePosition() { return builder.trace.size(); }
      void restoreTrace(int position) { builder.trace.subList(position, builder.trace.size()).clear(); }
      Expr literal(Expression source) {
         try { return JavaComputationExtractor.literal(source.resolveConstantExpressionValue(), source); }
         catch (Rejected rejected) { throw new IllegalArgumentException(rejected.getMessage(), rejected); }
      }
   }
   static final String ORIGINAL_FALLBACK_MARKER = "Mathematics fallback: unchanged original Java behavior.";
   public JavaComputationExtractor.Extraction extract(CompilationUnit unit, String source, MathCleanUpOptions options) {
      return this.extract(unit, source, options, false, false);
   }

   /** Production source policy excludes constant-only statements, but not runtime cancellations. */
   public JavaComputationExtractor.Extraction extractRuntime(CompilationUnit unit, String source, MathCleanUpOptions options) {
      return this.extract(unit, source, options, false, true);
   }

   /**
    * Export bounded straight-line value tasks across local commits and stores.
    * The resolved AST must describe the supplied source. Unlike edit extraction,
    * this preserves constant initializers and every intermediate output. Effects
    * remain ordered source obligations, never scalar equalities or edit permission.
    */
   public TaskExtraction extractTasks(CompilationUnit unit, String source, MathCleanUpOptions options) {
      var tasks = new ArrayList<JavaComputationTask>();
      var diagnostics = new ArrayList<Diagnostic>();
      if (!options.enabled() || options.safety() != SafetyProfile.PRESERVE_JAVA) return new TaskExtraction(tasks, diagnostics);
      if (unit.getLength() != source.length()) throw new IllegalArgumentException("TASK_SOURCE_LENGTH_DIFFERS"); //$NON-NLS-1$
      String digest = JavaComputationTask.hash(source);
      var declarations = new HashMap<String, VariableDeclarationFragment>();
      unit.accept(new ASTVisitor() {
         @Override public boolean visit(VariableDeclarationFragment declaration) {
            if (declaration.resolveBinding() != null) declarations.put(declaration.resolveBinding().getKey(), declaration);
            return true;
         }
      });
      unit.accept(new ASTVisitor() {
         @Override public boolean visit(Block block) {
            if (!eligibleBlock(block, true)) return false;
            Builder builder = fresh(block);
            for (Object child : block.statements()) {
               Statement statement = (Statement) child;
               try {
                  builder.statement(statement);
                  if (!JavaArrayReadInputs.totalPrefix(builder.trace, builder.outputs))
                     throw reject("TASK_NON_TOTAL_ARITHMETIC", statement); //$NON-NLS-1$
                  var output = builder.outputs.getLast();
                  ASTNode anchor = output.arrayStore() ? ((Assignment) ((ExpressionStatement) statement).getExpression()).getLeftHandSide() : statement;
                  var kind = output.arrayStore() ? JavaComputationTask.Kind.ARRAY_STORE
                        : output.returnValue() ? JavaComputationTask.Kind.RETURN : JavaComputationTask.Kind.LOCAL_COMMIT;
                  builder.taskSchedule.add(new JavaComputationTask.Event(kind, output.id(), output.bindingKey(),
                        anchor.getStartPosition(), anchor.getLength(), builder.trace.size()));
                  if (output.returnValue()) { finishTask(builder); builder = fresh(block); }
               } catch (Rejected rejected) {
                  finishTask(builder.prior);
                  diagnostics.add(diagnostic(rejected));
                  builder = fresh(block);
               }
            }
            finishTask(builder);
            return true;
         }

         private Builder fresh(Block block) { return new Builder(unit, options, declarations, Set.of(), block, true, false, true, true); }

         private void finishTask(Builder builder) {
            if (builder == null || builder.outputs.isEmpty()) return;
            try {
               var bindings = new LinkedHashMap<String, String>();
               builder.inputKeys.forEach((binding, id) -> bindings.put(id, binding));
               var plan = new JointComputationPlan(builder.inputTypes, Map.of(), builder.planOutputs);
               plan.searchExpression(); // Enforce the SDK's bounded DAG-to-search transport before exporting.
               tasks.add(new JavaComputationTask(plan,
                     new SourceEvaluationTrace(builder.trace), builder.taskSchedule, builder.inputNames, bindings,
                     options.kinds(), builder.assumptions, digest, source.length(), builder.first, builder.end - builder.first));
            } catch (IllegalArgumentException boundedGraph) {
               diagnostics.add(new Diagnostic("TASK_GRAPH_BOUNDARY", boundedGraph.getMessage(), builder.first, builder.end - builder.first)); //$NON-NLS-1$
            }
         }
      });
      return new TaskExtraction(tasks, diagnostics);
   }

   public record TaskExtraction(List<JavaComputationTask> tasks, List<Diagnostic> diagnostics) {
      public TaskExtraction { tasks = List.copyOf(tasks); diagnostics = List.copyOf(diagnostics); }
   }

   Extraction extractRuntimeFragments(CompilationUnit unit, String source, MathCleanUpOptions options) {
      return extract(unit, source, options, false, true, 4);
   }

   Extraction extractRuntimeStatements(CompilationUnit unit, String source, MathCleanUpOptions options) {
      return extract(unit, source, options, false, true, 1);
   }

   /** Retains the scalar regions available when memory reads were statement boundaries. */
   Extraction extractRuntimeScalars(CompilationUnit unit, String source, MathCleanUpOptions options) {
      return extract(unit, source, options, false, true, Integer.MAX_VALUE, false);
   }

   /** Preserve the established regions and their budget shares before trying richer reads or stores. */
   Extraction extractRuntimeWithoutStores(CompilationUnit unit, String source, MathCleanUpOptions options) {
      return extract(unit, source, options, false, true, Integer.MAX_VALUE, true, false, false, false);
   }

   Extraction extractRuntimeExtendedReads(CompilationUnit unit, String source, MathCleanUpOptions options) {
      return extract(unit, source, options, false, true, Integer.MAX_VALUE, true, false);
   }

   JavaComputationExtractor.Extraction extractForVerification(CompilationUnit unit, String source, MathCleanUpOptions options) {
      return this.extract(unit, source, options, true, false);
   }

   /** Decode exactly the emitted declarations; helper bodies are independently bound at each call. */
   Extraction extractForVerification(CompilationUnit unit, String source, MathCleanUpOptions options, Block body) {
      var bindings = sourceBindings(unit, amount -> {
         if (!JavaSourceContext.chargeSourceWork(unit, amount)) throw new IllegalArgumentException("FIELD_REPLAY_WORK_LIMIT"); //$NON-NLS-1$
      }, false);
      var regions = new ArrayList<JavaComputationRegion>();
      var diagnostics = new ArrayList<Diagnostic>();
      try {
         var builder = new Builder(unit, options, bindings.declarations(), bindings.reserved(), body, true, false, false);
         builder.fieldBindings.addAll(JavaBinaryFieldSource.replayFields(unit));
         for (Object statement : body.statements()) builder.statement((Statement) statement);
         finish(builder, regions, diagnostics, bindings.uses());
      } catch (Rejected rejected) { diagnostics.add(diagnostic(rejected)); }
      return new Extraction(regions, diagnostics);
   }

   private JavaComputationExtractor.Extraction extract(final CompilationUnit unit, String source, final MathCleanUpOptions options, final boolean includeValues, final boolean runtimeOnly) {
      return extract(unit, source, options, includeValues, runtimeOnly, Integer.MAX_VALUE);
   }

   private JavaComputationExtractor.Extraction extract(final CompilationUnit unit, String source, final MathCleanUpOptions options,
         final boolean includeValues, final boolean runtimeOnly, int maximumOutputs) {
      return extract(unit, source, options, includeValues, runtimeOnly, maximumOutputs, true);
   }

   private JavaComputationExtractor.Extraction extract(final CompilationUnit unit, String source, final MathCleanUpOptions options,
         final boolean includeValues, final boolean runtimeOnly, int maximumOutputs, boolean arrayInputs) {
      return extract(unit, source, options, includeValues, runtimeOnly, maximumOutputs, arrayInputs, arrayInputs);
   }

   private JavaComputationExtractor.Extraction extract(final CompilationUnit unit, String source, final MathCleanUpOptions options,
         final boolean includeValues, final boolean runtimeOnly, int maximumOutputs, boolean arrayInputs, boolean arrayStores) {
      return extract(unit, source, options, includeValues, runtimeOnly, maximumOutputs, arrayInputs, arrayStores, false);
   }

   /** New contexts run after established regions, using only the remaining file budget. */
   Extraction extractRuntimeContexts(CompilationUnit unit, String source, MathCleanUpOptions options) {
      if (options.safety() != SafetyProfile.PRESERVE_JAVA || options.mathematicalOptIn()) return new Extraction(List.of(), List.of());
      return extract(unit, source, options, false, true, Integer.MAX_VALUE, true, false, true);
   }

   /** Decode one resolved expression for callers composing existing Java source contexts. */
   Extraction extractForSourceProof(CompilationUnit unit, String source, Expression expression, MathCleanUpOptions options,
         java.util.function.LongConsumer charge) {
      var regions = new ArrayList<JavaComputationRegion>();
      var diagnostics = new ArrayList<Diagnostic>();
      var bindings = sourceBindings(unit, charge, false);
      charge.accept(expression.getLength());
      // Numerical equality cannot authorize deleting an authored constant formula.
      if (expression.getParent() instanceof Assignment assignment && assignment.getRightHandSide() == expression
            && assignment.getParent() instanceof ExpressionStatement statement
            && RuntimeCalculationPolicy.preserve(statement, bindings.declarations()))
         return new Extraction(regions, diagnostics);
      if (RuntimeCalculationPolicy.containsComputedConstant(expression, bindings.declarations())) return new Extraction(regions, diagnostics);
      try {
         Builder builder = new Builder(unit, options, bindings.declarations(), bindings.reserved(), expression, true, false, false);
         builder.expressionOutput(expression);
         finish(builder, regions, diagnostics, bindings.uses());
      } catch (Rejected rejected) { diagnostics.add(diagnostic(rejected)); }
      return new Extraction(regions, diagnostics);
   }

   /** Decode one resolved expression for callers composing existing Java source contexts. */
   Extraction extractRuntimeExpression(CompilationUnit unit, String source, Expression expression, MathCleanUpOptions options) {
      var regions = new ArrayList<JavaComputationRegion>();
      var diagnostics = new ArrayList<Diagnostic>();
      if (!options.enabled() || options.safety() != SafetyProfile.PRESERVE_JAVA || options.mathematicalOptIn())
         return new Extraction(regions, diagnostics);
      if (expression.getRoot() != unit || expression.getStartPosition() < 0
            || (long)expression.getStartPosition() + expression.getLength() > source.length())
         throw new IllegalArgumentException("STALE_EXPRESSION_CONTEXT"); //$NON-NLS-1$
      Block block = JavaExpressionContexts.enclosingBlock(expression);
      if (!JavaExpressionContexts.executable(expression)) return new Extraction(regions, diagnostics);
      var bindings = sourceBindings(unit, false);
      if (RuntimeCalculationPolicy.containsComputedConstant(expression, bindings.declarations())) return new Extraction(regions, diagnostics);
      try {
         Builder builder = new Builder(unit, options, bindings.declarations(), bindings.reserved(), block == null ? expression : block, false, true, true);
         builder.expressionOutput(expression);
         finish(builder, regions, diagnostics, bindings.uses());
      } catch (Rejected rejected) {
         diagnostics.add(diagnostic(rejected));
      }
      return new Extraction(regions, diagnostics);
   }

   private JavaComputationExtractor.Extraction extract(final CompilationUnit unit, String source, final MathCleanUpOptions options,
         final boolean includeValues, final boolean runtimeOnly, int maximumOutputs, boolean arrayInputs, boolean arrayStores, boolean contexts) {
      return extract(unit, source, options, includeValues, runtimeOnly, maximumOutputs, arrayInputs, arrayStores, contexts, true);
   }

   private JavaComputationExtractor.Extraction extract(final CompilationUnit unit, String source, final MathCleanUpOptions options,
         final boolean includeValues, final boolean runtimeOnly, int maximumOutputs, boolean arrayInputs, boolean arrayStores, boolean contexts, boolean extendedReads) {
      final ArrayList<JavaComputationRegion> regions = new ArrayList<>();
      final ArrayList<Diagnostic> diagnostics = new ArrayList<>();
      if (!options.enabled()) {
         return new JavaComputationExtractor.Extraction(regions, diagnostics);
      }

      var bindings = sourceBindings(unit, !includeValues);
      var reserved = bindings.reserved();
      var declarations = bindings.declarations();
      unit.accept(new ASTVisitor() {
         public boolean visit(Block block) {
            if (!block.statements().isEmpty()) {
               int firstStatement = ((ASTNode) block.statements().getFirst()).getStartPosition();
               if (source.substring(block.getStartPosition(), firstStatement).contains(ORIGINAL_FALLBACK_MARKER)) return false;
            }
            if (!JavaComputationExtractor.eligibleBlock(block, runtimeOnly, contexts)) {
               return contexts;
            }
            if (contexts && !JavaExpressionContexts.inLambda(block)) return true;

            JavaComputationExtractor.Builder builder = new JavaComputationExtractor.Builder(unit, options, declarations, reserved, block, includeValues, runtimeOnly, arrayInputs, false, extendedReads);

            for (Object child : block.statements()) {
               Statement statement = (Statement)child;
               if (JavaSourceReadShape.requiresBoundary(statement, builder.values.keySet(),
                     JavaArrayReadInputs.totalPrefix(builder.trace, builder.outputs), extendedReads)) {
                  finish(builder, regions, diagnostics, bindings.uses());
                  builder = new Builder(unit, options, declarations, reserved, block, includeValues, runtimeOnly, arrayInputs, false, extendedReads);
               }
               if (builder.outputs.size() >= maximumOutputs) {
                  JavaComputationExtractor.finish(builder, regions, diagnostics, bindings.uses());
                  builder = new JavaComputationExtractor.Builder(unit, options, declarations, reserved, block, includeValues, runtimeOnly, arrayInputs, false, extendedReads);
               }
               boolean incomingAssignment = externalValueAssignment(statement, options)
                     && !builder.values.containsKey(((IVariableBinding) ((SimpleName) ((Assignment)
                           ((ExpressionStatement) statement).getExpression()).getLeftHandSide()).resolveBinding()).getKey());
               if (incomingAssignment) {
                  finish(builder, regions, diagnostics, bindings.uses());
                  builder = new Builder(unit, options, declarations, reserved, block, includeValues, runtimeOnly, arrayInputs, false, extendedReads);
               }
               if (runtimeOnly && RuntimeCalculationPolicy.preserve(statement, declarations)) {
                  JavaComputationExtractor.finish(builder, regions, diagnostics, bindings.uses());
                  diagnostics.add(new Diagnostic("CONSTANT_EXPRESSION_PRESERVED", "Intentional constant source is outside runtime cleanup", statement.getStartPosition(), statement.getLength()));
                  builder = new JavaComputationExtractor.Builder(unit, options, declarations, reserved, block, includeValues, runtimeOnly, arrayInputs, false, extendedReads);
               } else if (!arrayStores && statement instanceof ExpressionStatement expression
                     && expression.getExpression() instanceof Assignment assignment && assignment.getLeftHandSide() instanceof ArrayAccess) {
                  finish(builder, regions, diagnostics, bindings.uses());
                  builder = new Builder(unit, options, declarations, reserved, block, includeValues, runtimeOnly, arrayInputs, false, extendedReads);
               } else if (!(statement instanceof VariableDeclarationStatement) && !(statement instanceof ExpressionStatement)
                     && !(statement instanceof ReturnStatement)) {
                  JavaComputationExtractor.finish(builder, regions, diagnostics, bindings.uses());
                  builder = new JavaComputationExtractor.Builder(unit, options, declarations, reserved, block, includeValues, runtimeOnly, arrayInputs, false, extendedReads);
               } else {
                  try {
                     builder.statement(statement);
                     if (incomingAssignment || builder.outputs.stream().anyMatch(JavaComputationRegion.OutputBinding::arrayStore)) {
                        finish(builder, regions, diagnostics, bindings.uses());
                        builder = new Builder(unit, options, declarations, reserved, block, includeValues, runtimeOnly, arrayInputs, false, extendedReads);
                     }
                  } catch (JavaComputationExtractor.Rejected rejected) {
                     JavaComputationExtractor.finish(builder.prior, regions, diagnostics, bindings.uses());
                     diagnostics.add(JavaComputationExtractor.diagnostic(rejected));
                     builder = new JavaComputationExtractor.Builder(unit, options, declarations, reserved, block, includeValues, runtimeOnly, arrayInputs, false, extendedReads);
                  }
               }
            }

            JavaComputationExtractor.finish(builder, regions, diagnostics, bindings.uses());
            return true;
         }

         @Override public void preVisit(ASTNode node) {
            if (!contexts || !(node instanceof Expression expression) || !JavaExpressionContexts.expressionAnchor(expression)) return;
            Block block = JavaExpressionContexts.enclosingBlock(expression);
            // Initializers, anonymous bodies and unresolved/void lambda returns are boundaries.
            if (!JavaExpressionContexts.executable(expression)) return;
            if (RuntimeCalculationPolicy.containsComputedConstant(expression, declarations)) return;
            Builder builder = new Builder(unit, options, declarations, reserved, block == null ? expression : block, false, true, true);
            try {
               builder.expressionOutput(expression);
               finish(builder, regions, diagnostics, bindings.uses());
            } catch (Rejected rejected) {
               diagnostics.add(diagnostic(rejected));
            }
         }
      });
      return new JavaComputationExtractor.Extraction(regions, diagnostics);
   }

   private record SourceBindings(Set<String> reserved, Map<String, VariableDeclarationFragment> declarations,
         Map<String, IntSummaryStatistics> uses) { }

   private static SourceBindings sourceBindings(CompilationUnit unit, boolean trackOutputUses) {
      return sourceBindings(unit, amount -> { }, trackOutputUses);
   }

   private static SourceBindings sourceBindings(CompilationUnit unit, java.util.function.LongConsumer charge,
         boolean trackOutputUses) {
      var uses = new HashMap<String, IntSummaryStatistics>();
      var reserved = new HashSet<String>();
      var declarations = new HashMap<String, VariableDeclarationFragment>();
      unit.accept(new ASTVisitor() {
         @Override public boolean preVisit2(ASTNode node) { charge.accept(1); return true; }
         @Override public boolean visit(SimpleName name) {
            if (name.isDeclaration() && !trackOutputUses) {
               reserved.add(name.getIdentifier());
               return true;
            }
            var binding = name.resolveBinding();
            if (trackOutputUses && binding instanceof IVariableBinding variable) {
               uses.computeIfAbsent(variable.getKey(), key -> new IntSummaryStatistics()).accept(name.getStartPosition());
            }
            if (name.isDeclaration() || binding instanceof IVariableBinding
                  || name.getIdentifier().equals("java") && binding instanceof ITypeBinding) //$NON-NLS-1$
               reserved.add(name.getIdentifier());
            return true;
         }
         @Override public boolean visit(VariableDeclarationFragment fragment) {
            if (fragment.resolveBinding() != null) declarations.put(fragment.resolveBinding().getKey(), fragment);
            return true;
         }
      });
      return new SourceBindings(reserved, declarations, uses);
   }

   /** Each incoming assignment stays isolated so prior writes and the incoming value keep their order. */
   private static boolean externalValueAssignment(Statement statement, MathCleanUpOptions options) {
      if (!(statement instanceof ExpressionStatement expression
            && expression.getExpression() instanceof Assignment assignment
            && assignment.getLeftHandSide() instanceof SimpleName name
            && name.resolveBinding() instanceof IVariableBinding binding && !binding.isRecovered() && !binding.isField())) return false;
      NumericKind kind = JavaOperationRegistry.kind(binding.getType()).orElse(null);
      if (assignment.getOperator() != Assignment.Operator.ASSIGN) {
         NumericKind right = JavaOperationRegistry.kind(assignment.getRightHandSide().resolveTypeBinding()).orElse(null);
         // The old local value is an input, not a declaration in this region.
         // Restrict new compound admission to primitive integral Java arithmetic.
         return JavaArrayReadInputs.integral(kind) && JavaArrayReadInputs.integral(right)
               && options.safety() == SafetyProfile.PRESERVE_JAVA;
      }
      return kind == NumericKind.BIG_INTEGER ? options.mathematicalOptIn()
            : kind != null && kind.integral() && options.safety() == SafetyProfile.PRESERVE_JAVA;
   }

   private static boolean eligibleBlock(Block block, boolean runtimeOnly) {
      return eligibleBlock(block, runtimeOnly, false);
   }

   private static boolean eligibleBlock(Block block, boolean runtimeOnly, boolean lambdas) {
      for (ASTNode ancestor = block.getParent(); ancestor != null; ancestor = ancestor.getParent()) {
         if (ancestor instanceof MethodDeclaration) {
            return true;
         }

         if (ancestor instanceof LambdaExpression) return lambdas;
         if (ancestor instanceof AnonymousClassDeclaration
            || !runtimeOnly && (ancestor instanceof ForStatement
               || ancestor instanceof EnhancedForStatement
               || ancestor instanceof WhileStatement
               || ancestor instanceof DoStatement)
            || ancestor instanceof Initializer) {
            return false;
         }
      }

      return false;
   }

   private static JavaComputationExtractor.Diagnostic diagnostic(JavaComputationExtractor.Rejected rejected) {
      return new JavaComputationExtractor.Diagnostic(rejected.getMessage(), rejected.getMessage(), rejected.offset, rejected.length);
   }

   private static void finish(JavaComputationExtractor.Builder builder, List<JavaComputationRegion> regions,
         List<JavaComputationExtractor.Diagnostic> diagnostics, Map<String, IntSummaryStatistics> uses) {
      if (builder != null && !builder.outputs.isEmpty() && (builder.includeValues || !builder.trace.isEmpty())) {
         try {
            JavaComputationRegion region = builder.finish();
            if (!builder.includeValues) region = JavaRegionLiveness.project(region, builder.unit, uses);
            if (region != null) regions.add(region);
         } catch (JavaComputationExtractor.Rejected rejected) {
            diagnostics.add(diagnostic(rejected));
         }
      }
   }

   private static Expression unparenthesized(Expression expression) {
      while (expression instanceof ParenthesizedExpression) {
         ParenthesizedExpression parenthesized = (ParenthesizedExpression)expression;
         expression = parenthesized.getExpression();
      }

      return expression;
   }

   private static boolean valueMethod(IMethodBinding method) {
      return method != null && method.getDeclaringClass().getQualifiedName().equals("java.math.BigInteger")
         ? JavaOperationRegistry.method(method).isPresent()
            || Set.of(
                  "equals",
                  "compareTo",
                  "signum",
                  "bitLength",
                  "bitCount",
                  "intValue",
                  "longValue",
                  "floatValue",
                  "doubleValue",
                  "toString",
                  "intValueExact",
                  "longValueExact"
               )
               .contains(method.getName())
         : false;
   }

   private static boolean valueOnlyReceiverUse(Expression expression) {
      ASTNode receiver = expression;

      while (receiver.getParent() instanceof ParenthesizedExpression) {
         receiver = receiver.getParent();
      }

      if (receiver.getParent() instanceof MethodInvocation invocation && invocation.getExpression() == receiver && valueMethod(invocation.resolveMethodBinding())) {
         ITypeBinding returnType = invocation.resolveMethodBinding().getReturnType();
         return returnType.isPrimitive() ? true : returnType.getQualifiedName().equals("java.math.BigInteger") && valueOnlyReceiverUse(invocation);
      } else {
         return false;
      }
   }

   private static boolean canonicalFloatingObservation(SimpleName name) {
      ASTNode value = name;

      while (value.getParent() instanceof ParenthesizedExpression) {
         value = value.getParent();
      }

      ASTNode parent = value.getParent();
      if (parent instanceof CastExpression cast) {
         NumericKind targetKind = JavaOperationRegistry.kind(cast.resolveTypeBinding()).orElse(null);
         return targetKind != null && targetKind.integral() && targetKind != NumericKind.BIG_INTEGER;
      } else if (parent instanceof InfixExpression comparison) {
         return Set.of(Operator.EQUALS, Operator.NOT_EQUALS, Operator.LESS, Operator.LESS_EQUALS, Operator.GREATER, Operator.GREATER_EQUALS)
            .contains(comparison.getOperator());
      } else if (!(parent instanceof MethodInvocation invocation)) {
         return false;
      } else {
         IMethodBinding method = invocation.resolveMethodBinding();
         return method != null
            && Set.of("java.lang.Float", "java.lang.Double").contains(method.getDeclaringClass().getQualifiedName())
            && Set.of("doubleToLongBits", "floatToIntBits", "isNaN", "isFinite", "isInfinite", "compare").contains(method.getName());
      }
   }

   private static NumericOperation compoundOperator(Assignment assignment) {
      return switch (assignment.getOperator().toString()) {
         case "+=" -> NumericOperation.ADD;
         case "-=" -> NumericOperation.SUBTRACT;
         case "*=" -> NumericOperation.MULTIPLY;
         case "/=" -> NumericOperation.DIVIDE;
         case "%=" -> NumericOperation.REMAINDER;
         case "&=" -> NumericOperation.AND;
         case "|=" -> NumericOperation.OR;
         case "^=" -> NumericOperation.XOR;
         case "<<=" -> NumericOperation.SHIFT_LEFT;
         case ">>=" -> NumericOperation.SHIFT_RIGHT;
         case ">>>=" -> NumericOperation.UNSIGNED_SHIFT_RIGHT;
         default -> throw reject("UNSUPPORTED_COMPOUND_OPERATOR", assignment);
      };
   }

   private static NumericKind promote(NumericKind kind) {
      return kind != NumericKind.BYTE && kind != NumericKind.SHORT && kind != NumericKind.CHAR ? kind : NumericKind.INT;
   }

   private static NumericKind promote(NumericKind left, NumericKind right) {
      if (left == NumericKind.DOUBLE || right == NumericKind.DOUBLE) {
         return NumericKind.DOUBLE;
      } else if (left == NumericKind.FLOAT || right == NumericKind.FLOAT) {
         return NumericKind.FLOAT;
      } else {
         return left != NumericKind.LONG && right != NumericKind.LONG ? NumericKind.INT : NumericKind.LONG;
      }
   }

   private static Expr literal(Object value, ASTNode node) {
      return switch (value) {
         case Integer integer -> JavaExpressions.literal(integer);
         case Long longValue -> JavaExpressions.literal(longValue);
         case Float floatValue -> JavaExpressions.literal(floatValue);
         case Double doubleValue -> JavaExpressions.literal(doubleValue);
         case Byte byteValue -> JavaExpressions.literal(byteValue);
         case Short shortValue -> JavaExpressions.literal(shortValue);
         case Character character -> JavaExpressions.literal(character);
         case null, default -> throw reject("UNSUPPORTED_LITERAL", node);
      };
   }

   private static JavaComputationExtractor.Rejected reject(String diagnostic, ASTNode node) {
      return new JavaComputationExtractor.Rejected(diagnostic, node);
   }

   private static final class Builder {
      final CompilationUnit unit;
      final MathCleanUpOptions options;
      final Map<String, VariableDeclarationFragment> declarations;
      final Set<String> reserved;
      final ASTNode scope;
      final boolean includeValues;
      final boolean runtimeOnly;
      final boolean arrayInputs;
      final boolean taskMode;
      final boolean extendedReads;
      final List<JavaComputationTask.Event> taskSchedule = new ArrayList<>();
      final Map<String, Expr> values = new HashMap<>();
      final Map<String, String> inputKeys = new HashMap<>();
      final Map<String, String> inputNames = new LinkedHashMap<>();
      final Map<String, Type> inputTypes = new LinkedHashMap<>();
      final List<Output> planOutputs = new ArrayList<>();
      final List<JavaComputationRegion.OutputBinding> outputs = new ArrayList<>();
      final List<Occurrence> trace = new ArrayList<>();
      final List<JavaComputationRegion.ArrayRead> arrayReads = new ArrayList<>();
      final List<JavaComputationRegion.FieldBinding> fieldBindings = new ArrayList<>();
      final Set<SemanticAssumption> assumptions = new LinkedHashSet<>();
      final Set<String> receiverGuards = new LinkedHashSet<>();
      Map<Expression, Expr> substitutions = Map.of();
      boolean allowSourceHelpers = true;
      // Per-call Java frames. Never bind a helper's locals as caller inputs.
      final Deque<Map<String, Expr>> methodFrames = new ArrayDeque<>();
      final Set<String> activeMethods = new HashSet<>();
      int expandedMethodStatements;
      int retainedArgumentDepth;
      JavaComputationExtractor.Builder prior;
      int first = -1;
      int end;

      Builder(CompilationUnit unit, MathCleanUpOptions options, Map<String, VariableDeclarationFragment> declarations, Set<String> reserved, ASTNode scope, boolean includeValues, boolean runtimeOnly, boolean arrayInputs) {
         this(unit, options, declarations, reserved, scope, includeValues, runtimeOnly, arrayInputs, false);
      }

      Builder(CompilationUnit unit, MathCleanUpOptions options, Map<String, VariableDeclarationFragment> declarations, Set<String> reserved, ASTNode scope, boolean includeValues, boolean runtimeOnly, boolean arrayInputs, boolean taskMode) {
         this(unit, options, declarations, reserved, scope, includeValues, runtimeOnly, arrayInputs, taskMode, true);
      }

      Builder(CompilationUnit unit, MathCleanUpOptions options, Map<String, VariableDeclarationFragment> declarations, Set<String> reserved, ASTNode scope, boolean includeValues, boolean runtimeOnly, boolean arrayInputs, boolean taskMode, boolean extendedReads) {
         this.unit = unit;
         this.options = options;
         this.declarations = declarations;
         this.reserved = reserved;
         this.scope = scope;
         this.includeValues = includeValues;
         this.runtimeOnly = runtimeOnly;
         this.arrayInputs = arrayInputs;
         this.taskMode = taskMode;
         this.extendedReads = extendedReads;
      }

      JavaComputationExtractor.Builder snapshot() {
         JavaComputationExtractor.Builder copy = new JavaComputationExtractor.Builder(
            this.unit, this.options, this.declarations, this.reserved, this.scope, this.includeValues, this.runtimeOnly, this.arrayInputs, this.taskMode, this.extendedReads
         );
         copy.values.putAll(this.values);
         copy.allowSourceHelpers = this.allowSourceHelpers;
         copy.inputKeys.putAll(this.inputKeys);
         copy.inputNames.putAll(this.inputNames);
         copy.inputTypes.putAll(this.inputTypes);
         copy.planOutputs.addAll(this.planOutputs);
         copy.outputs.addAll(this.outputs);
         copy.trace.addAll(this.trace);
         copy.arrayReads.addAll(this.arrayReads);
         copy.fieldBindings.addAll(this.fieldBindings);
         copy.taskSchedule.addAll(this.taskSchedule);
         copy.assumptions.addAll(this.assumptions);
         copy.receiverGuards.addAll(this.receiverGuards);
         copy.expandedMethodStatements = this.expandedMethodStatements;
         copy.first = this.first;
         copy.end = this.end;
         return copy;
      }

      void statement(Statement statement) {
         this.prior = this.snapshot();
         if (statement instanceof ExpressionStatement expression && expression.getExpression() instanceof Assignment store
               && store.getLeftHandSide() instanceof ArrayAccess array) {
            arrayStore(statement, store, array);
            return;
         }
         if (statement instanceof ReturnStatement returned) {
            returnStatement(returned);
            return;
         }
         if (this.outputs.size() >= 64) {
            throw JavaComputationExtractor.reject("REGION_SIZE_LIMIT", statement);
         }

         IVariableBinding binding;
         Expression initializer;
         boolean declaration;
         if (statement instanceof VariableDeclarationStatement declarationStatement) {
            if (declarationStatement.fragments().size() != 1) {
               throw JavaComputationExtractor.reject("MULTIPLE_DECLARATORS", statement);
            }

            VariableDeclarationFragment fragment = (VariableDeclarationFragment)declarationStatement.fragments().getFirst();
            binding = fragment.resolveBinding();
            initializer = fragment.getInitializer();
            declaration = true;
         } else {
            if (!(statement instanceof ExpressionStatement expressionStatement)
               || !(expressionStatement.getExpression() instanceof Assignment assignment)
               || !(assignment.getLeftHandSide() instanceof SimpleName assignedName)) {
               throw JavaComputationExtractor.reject("SIDE_EFFECT_BOUNDARY", statement);
            }

            binding = assignedName.resolveBinding() instanceof IVariableBinding local ? local : null;
            if (binding == null || !this.values.containsKey(binding.getKey()) && !externalValueAssignment(statement, options)) {
               throw JavaComputationExtractor.reject("PARTIAL_OUTPUT_OR_EXTERNAL_WRITE", statement);
            }

            initializer = assignment;
            declaration = false;
         }

         if (binding != null && !binding.isRecovered() && !binding.isField() && initializer != null) {
            NumericKind declaredKind = this.kind(binding.getType(), statement);
            this.selected(declaredKind, statement);
            if (this.first < 0) {
               this.first = statement.getStartPosition();
            }

            for (Object commentNode : this.unit.getCommentList()) {
               ASTNode comment = (ASTNode)commentNode;
               if (comment.getStartPosition() >= initializer.getStartPosition() && comment.getStartPosition() < initializer.getStartPosition() + initializer.getLength()) {
                  throw JavaComputationExtractor.reject("COMMENT_IN_EXPRESSION", (ASTNode)initializer);
               }
            }

            Expr value = assignedValue(binding, initializer, 0);

            this.values.put(binding.getKey(), value);
            String outputId = "output" + this.outputs.size();
            this.planOutputs.add(new Output(outputId, declaredKind.type(), value));
            this.outputs
               .add(
                  new JavaComputationRegion.OutputBinding(
                     outputId, binding.getName(), declaredKind, initializer.getStartPosition(), initializer.getLength(), statement.getStartPosition(), statement.getLength(), declaration, binding.getKey()
                  )
               );
            this.end = statement.getStartPosition() + statement.getLength();
         } else {
            throw JavaComputationExtractor.reject("UNRESOLVED_OR_NONLOCAL_BINDING", statement);
         }
      }

      /** One ordered store closes the region; no heap equality is assumed across it. */
      private void arrayStore(Statement statement, Assignment store, ArrayAccess array) {
         if (options.safety() != SafetyProfile.PRESERVE_JAVA || store.getOperator() != Assignment.Operator.ASSIGN
               || !(array.getArray() instanceof SimpleName name)
               || !(name.resolveBinding() instanceof IVariableBinding binding) || binding.isField() || binding.isRecovered()
               || !JavaSourceReadShape.supported(array, values.keySet())
               || !JavaArrayReadInputs.totalPrefix(trace, outputs) || outputs.size() >= 64)
            throw reject("ARRAY_STORE_EFFECT_BOUNDARY", statement); //$NON-NLS-1$
         Expression right = store.getRightHandSide();
         for (Object value : unit.getCommentList()) {
            ASTNode comment = (ASTNode) value;
            if (comment.getStartPosition() >= right.getStartPosition()
                  && comment.getStartPosition() < right.getStartPosition() + right.getLength())
               throw reject("COMMENT_IN_EXPRESSION", right); //$NON-NLS-1$
         }
         NumericKind declared = kind(array.resolveTypeBinding(), array), evaluated = kind(right.resolveTypeBinding(), right);
         if (!JavaArrayReadInputs.integral(declared) || !JavaArrayReadInputs.integral(evaluated))
            throw reject("ARRAY_STORE_EFFECT_BOUNDARY", statement); //$NON-NLS-1$
         selected(declared, array);
         Expr value = expression(right, false, 0);
         if (declared != evaluated) value = cast(value, evaluated, declared, right);
         if (!JavaArrayReadInputs.totalPrefix(trace, outputs)) throw reject("ARRAY_STORE_EFFECT_BOUNDARY", statement); //$NON-NLS-1$
         if (first < 0) first = statement.getStartPosition();
         String id = "output" + outputs.size(); //$NON-NLS-1$
         planOutputs.add(new Output(id, declared.type(), value));
         outputs.add(new JavaComputationRegion.OutputBinding(id, array.toString(), declared,
               right.getStartPosition(), right.getLength(), statement.getStartPosition(), statement.getLength(),
               false, "store@" + statement.getStartPosition(), false, true)); //$NON-NLS-1$
         end = statement.getStartPosition() + statement.getLength();
      }

      private Expr assignedValue(IVariableBinding binding, Expression initializer, int depth) {
         NumericKind declaredKind = this.kind(binding.getType(), initializer);
         this.selected(declaredKind, initializer);
         Expr value;
         NumericKind evaluatedKind;
         if (initializer instanceof Assignment assignment) {
            // Initializer assignments write a different source binding. They are not a local commit.
            if (!(assignment.getParent() instanceof ExpressionStatement))
               throw reject("ASSIGNMENT_EXPRESSION_EFFECT", assignment); //$NON-NLS-1$
            Expression right = assignment.getRightHandSide();
            evaluatedKind = this.kind(right.resolveTypeBinding(), right);
            if (assignment.getOperator() == org.eclipse.jdt.core.dom.Assignment.Operator.ASSIGN) {
               value = this.expression(right, false, depth);
            } else {
               // Read the previous local value before evaluating the right operand.
               // Existing locals use their graph; incoming locals become typed inputs.
               Expr oldValue = this.expression(assignment.getLeftHandSide(), false, depth);
               NumericOperation operation = JavaComputationExtractor.compoundOperator(assignment);
               boolean shift = operation == NumericOperation.SHIFT_LEFT
                  || operation == NumericOperation.SHIFT_RIGHT
                  || operation == NumericOperation.UNSIGNED_SHIFT_RIGHT;
               NumericKind promotedKind = shift ? JavaComputationExtractor.promote(declaredKind) : JavaComputationExtractor.promote(declaredKind, evaluatedKind);
               Expr left = this.cast(oldValue, declaredKind, promotedKind, assignment);
               value = this.expression(right, false, depth);
               value = this.cast(value, evaluatedKind, shift ? JavaComputationExtractor.promote(evaluatedKind) : promotedKind, right);
               value = this.operation(promotedKind, operation, assignment, left, value);
               evaluatedKind = promotedKind;
            }
         } else {
            value = this.expression(initializer, false, depth);
            evaluatedKind = this.kind(initializer.resolveTypeBinding(), (ASTNode)initializer);
         }

         if (declaredKind != evaluatedKind) {
            value = this.cast(value, evaluatedKind, declaredKind, (ASTNode)initializer);
         }

         return value;
      }

      private Expr localValue(IVariableBinding binding, ASTNode source) {
         Expr value = methodFrames.isEmpty() ? values.get(binding.getKey()) : methodFrames.peek().get(binding.getKey());
         if (value == null) throw reject("UNBOUND_METHOD_LOCAL", source);
         return value;
      }

      private Expr methodInvocation(MethodInvocation call, MethodDeclaration method, int depth) {
         String key = method.resolveBinding().getMethodDeclaration().getKey();
         if (activeMethods.contains(key) || methodFrames.size() >= 16)
            throw reject("METHOD_EXPANSION_CYCLE_OR_DEPTH", call);
         Map<String, Expr> frame = new HashMap<>();
         // Java evaluates every argument before entering the callee, even unused arguments.
         if (taskMode) retainedArgumentDepth++;
         try {
            for (int i = 0; i < call.arguments().size(); i++) {
               Expression argument = (Expression) call.arguments().get(i);
               SingleVariableDeclaration parameter = (SingleVariableDeclaration) method.parameters().get(i);
               IVariableBinding binding = parameter.resolveBinding();
               Expr value = expression(argument, false, depth + 1);
               value = cast(value, kind(argument.resolveTypeBinding(), argument), kind(binding.getType(), parameter), argument);
               frame.put(binding.getKey(), value);
            }
         } finally {
            if (taskMode) retainedArgumentDepth--;
         }
         activeMethods.add(key);
         methodFrames.push(frame);
         try {
            List<?> statements = method.getBody().statements();
            for (int index = 0; index < statements.size(); index++) {
               ASTNode node = (ASTNode) statements.get(index);
               if (++expandedMethodStatements > 256) throw reject("METHOD_EXPANSION_WORK_LIMIT", call);
               if (node instanceof ReturnStatement returned && index == statements.size() - 1
                     && returned.getExpression() != null) {
                  Expression expression = returned.getExpression();
                  preserveMethodConstants(expression, call);
                  Expr value = expression(expression, false, depth + 1);
                  return cast(value, kind(expression.resolveTypeBinding(), expression),
                        kind(method.resolveBinding().getReturnType(), returned), returned);
               }
               IVariableBinding binding;
               Expression initializer;
               if (node instanceof VariableDeclarationStatement declaration && declaration.fragments().size() == 1) {
                  VariableDeclarationFragment fragment = (VariableDeclarationFragment) declaration.fragments().getFirst();
                  binding = fragment.resolveBinding();
                  initializer = fragment.getInitializer();
               } else if (node instanceof ExpressionStatement statement && statement.getExpression() instanceof Assignment assignment
                     && assignment.getLeftHandSide() instanceof SimpleName name
                     && name.resolveBinding() instanceof IVariableBinding local && frame.containsKey(local.getKey())) {
                  binding = local;
                  initializer = assignment;
               } else throw reject("METHOD_CONTROL_FLOW_OR_EFFECT", call);
               if (binding == null || binding.isRecovered() || binding.isField() || initializer == null
                     || !JavaScalarMethodBody.scalar(binding.getType(), options.mathematicalOptIn())) throw reject("METHOD_NONSCALAR_LOCAL", call);
               preserveMethodConstants(initializer instanceof Assignment assignment ? assignment.getRightHandSide() : initializer, call);
               frame.put(binding.getKey(), assignedValue(binding, initializer, depth + 1));
            }
            throw reject("METHOD_MISSING_RETURN", call);
         } catch (Rejected unsupported) {
            throw reject("METHOD_BODY_" + unsupported.getMessage(), call);
         } finally {
            methodFrames.pop();
            activeMethods.remove(key);
         }
      }

      private void preserveMethodConstants(Expression expression, ASTNode call) {
         if (runtimeOnly && RuntimeCalculationPolicy.containsComputedConstant(expression, declarations))
            throw reject("METHOD_CONSTANT_EXPRESSION_PRESERVED", call);
      }

      private void returnStatement(ReturnStatement returned) {
         Expression expression = returned.getExpression();
         if (expression == null) throw JavaComputationExtractor.reject("VOID_RETURN_BOUNDARY", returned);
         IMethodBinding callable = JavaExpressionContexts.callable(returned);
         if (callable == null || callable.isRecovered()) {
            throw JavaComputationExtractor.reject("UNRESOLVED_RETURN_TYPE", returned);
         }
         NumericKind declared = kind(callable.getReturnType(), returned);
         selected(declared, returned);
         if (declared == NumericKind.BIG_INTEGER && !options.mathematicalOptIn()) {
            throw JavaComputationExtractor.reject("BIG_INTEGER_IDENTITY_OR_ESCAPE", returned);
         }
         if (outputs.size() >= 64) throw JavaComputationExtractor.reject("REGION_SIZE_LIMIT", returned);
         for (Object value : unit.getCommentList()) {
            ASTNode comment = (ASTNode) value;
            if (comment.getStartPosition() >= expression.getStartPosition()
                  && comment.getStartPosition() < expression.getStartPosition() + expression.getLength()) {
               throw JavaComputationExtractor.reject("COMMENT_IN_EXPRESSION", expression);
            }
         }
         if (first < 0) first = returned.getStartPosition();
         NumericKind evaluated = kind(expression.resolveTypeBinding(), expression);
         Expr value = expression(expression, false, 0);
         if (declared != evaluated) value = cast(value, evaluated, declared, expression);
         String id = "output" + outputs.size();
         planOutputs.add(new Output(id, declared.type(), value));
         outputs.add(new JavaComputationRegion.OutputBinding(id, "", declared,
               expression.getStartPosition(), expression.getLength(), returned.getStartPosition(),
               returned.getLength(), false, "return@" + returned.getStartPosition(), true));
         end = returned.getStartPosition() + returned.getLength();
      }

      /** An expression output preserves its own Java type, before contextual conversion. */
      private void expressionOutput(Expression expression) {
         NumericKind declared = kind(expression.resolveTypeBinding(), expression);
         if (!JavaArrayReadInputs.integral(declared)) throw reject("EXPRESSION_CONTEXT_INTEGRAL_ONLY", expression); //$NON-NLS-1$
         for (Object value : unit.getCommentList()) {
            ASTNode comment = (ASTNode) value;
            if (comment.getStartPosition() >= expression.getStartPosition()
                  && comment.getStartPosition() < expression.getStartPosition() + expression.getLength())
               throw reject("COMMENT_IN_EXPRESSION", expression); //$NON-NLS-1$
         }
         first = expression.getStartPosition();
         end = first + expression.getLength();
         Expr value = expression(expression, false, 0);
         if (inputTypes.values().stream().anyMatch(type -> !JavaArrayReadInputs.integral(NumericKind.fromType(type)))
               || trace.stream().anyMatch(occurrence -> !JavaArrayReadInputs.integral(occurrence.evaluatedKind())))
            throw reject("EXPRESSION_CONTEXT_INTEGRAL_ONLY", expression); //$NON-NLS-1$
         planOutputs.add(new Output("output0", declared.type(), value)); //$NON-NLS-1$
         outputs.add(new JavaComputationRegion.OutputBinding("output0", "", declared, first, expression.getLength(), //$NON-NLS-1$ //$NON-NLS-2$
               first, expression.getLength(), false, "expression@" + first, true)); //$NON-NLS-1$
      }

      Expr expression(Expression expression, boolean primitiveBoundary, int depth) {
         Expr projected = substitutions.get(expression);
         if (projected != null) return projected;
         if (depth > 64) {
            throw JavaComputationExtractor.reject("EXPRESSION_DEPTH_LIMIT", expression);
         }
         if (primitiveBoundary && expression.resolveUnboxing())
            throw reject("PRIMITIVE_PRECOMPUTATION_BOUNDARY", expression); //$NON-NLS-1$

         if (!methodFrames.isEmpty() && !JavaScalarMethodBody.scalar(expression.resolveTypeBinding(), options.mathematicalOptIn()))
            throw reject("METHOD_NONSCALAR_EXPRESSION", expression);
         NumericKind resultKind = this.kind(expression.resolveTypeBinding(), expression);
         if (!primitiveBoundary) {
            this.selected(resultKind, expression);
         }

         // An implicit unboxing conversion may belong to the complete parenthesized
         // expression. Capture it before dropping parentheses or reference type context.
         if (!primitiveBoundary && JavaSourceReadShape.additionalRead(expression))
            return sourceRead(expression, resultKind);
         if (expression instanceof ParenthesizedExpression parenthesized) {
            return this.expression(parenthesized.getExpression(), primitiveBoundary, depth + 1);
         } else {
            if (expression instanceof NumberLiteral || expression instanceof CharacterLiteral) {
               return JavaComputationExtractor.literal(expression.resolveConstantExpressionValue(), expression);
            }

            if (expression instanceof FieldAccess field && field.getExpression() instanceof ThisExpression receiver
                  && receiver.getQualifier() == null && field.resolveFieldBinding() != null
                  && mathematicalField(field.resolveFieldBinding()) && unshadowed(field.resolveFieldBinding())) {
               // The emitter uses identifiers. Elide this only when the same binding is
               // guaranteed throughout the method, including generated guards and locals.
               return expression(field.getName(), primitiveBoundary, depth + 1);
            }

            if (expression instanceof Name name) {
               if (!(name.resolveBinding() instanceof IVariableBinding binding && !binding.isRecovered())) {
                  throw JavaComputationExtractor.reject("UNRESOLVED_BINDING", expression);
               } else if (name instanceof QualifiedName qualifiedName && !(qualifiedName.getQualifier().resolveBinding() instanceof ITypeBinding)) {
                  throw JavaComputationExtractor.reject("EFFECTFUL_CONSTANT_QUALIFIER", expression);
               } else {
                  if (resultKind == NumericKind.BIG_INTEGER && binding.isField() && binding.getDeclaringClass().getQualifiedName().equals("java.math.BigInteger")) {
                     return switch (binding.getName()) {
                        case "ZERO" -> JavaExpressions.literal(BigInteger.ZERO);
                        case "ONE" -> JavaExpressions.literal(BigInteger.ONE);
                        case "TWO" -> JavaExpressions.literal(BigInteger.TWO);
                        case "TEN" -> JavaExpressions.literal(BigInteger.TEN);
                        default -> throw JavaComputationExtractor.reject("UNKNOWN_BIG_INTEGER_CONSTANT", expression);
                     };
                  }
                  if (!methodFrames.isEmpty()) {
                     // Callee locals already denote caller graphs. Never create caller
                     // input names or guards from the helper's parameter/field scope.
                     if (binding.isField()) throw reject("METHOD_FIELD_ACCESS", expression);
                     return localValue(binding, expression);
                  }
                  if (binding.getConstantValue() != null) {
                     if (this.runtimeOnly && name instanceof SimpleName) {
                        // Retain the programmer's symbolic name. The independent checker
                        // proves the rewrite for every value of this additional input.
                        this.validatedConstant(expression);
                        String inputId = this.inputKeys.computeIfAbsent(binding.getKey(), key -> "input" + this.inputKeys.size());
                        this.inputNames.put(inputId, binding.getName());
                        this.inputTypes.put(inputId, resultKind.type());
                        return new VariableExpr(inputId);
                     }
                     return JavaComputationExtractor.literal(this.validatedConstant(expression), expression);
                  }

                  if ((!binding.isField() || resultKind == NumericKind.BIG_INTEGER && mathematicalField(binding)) && name instanceof SimpleName) {
                     BigInteger fieldConstant = resultKind == NumericKind.BIG_INTEGER ? literalField(binding) : null;
                     if (fieldConstant != null) {
                        // A final field can still be null during recursive initialization.
                        // The exact-receiver guard retains that original exception path.
                        receiverGuards.add(binding.getName());
                        return JavaExpressions.literal(fieldConstant);
                     }
                     Expr localValue = this.values.get(binding.getKey());
                     if (localValue != null) {
                        return localValue;
                     }

                     if (resultKind == NumericKind.BIG_INTEGER && (binding.isField() || !this.exactBigInteger(binding) || this.knownMagnitudeBound(binding) == null)) {
                        if (this.options.safety() != SafetyProfile.GUARDED_FALLBACK && !options.mathematicalOptIn()) {
                           throw JavaComputationExtractor.reject("UNPROVED_BIG_INTEGER_RECEIVER_OR_MAGNITUDE", expression);
                        }

                        this.receiverGuards.add(binding.getName());
                     }

                     String inputId = this.inputKeys.computeIfAbsent(binding.getKey(), key -> "input" + this.inputKeys.size());
                     this.inputNames.put(inputId, binding.getName());
                     this.inputTypes.put(inputId, resultKind.type());
                     if (resultKind == NumericKind.BIG_INTEGER) {
                        this.assumptions
                           .add(
                              new SemanticAssumption(
                                 Kind.BIG_INTEGER_VALUE_SEMANTICS, inputId, "", "resolved exact BigInteger receiver and checked local value uses"
                              )
                           );
                        this.addBigIntegerRangeFacts(binding, inputId);
                     }

                     return new VariableExpr(inputId);
                  } else {
                     throw JavaComputationExtractor.reject("FIELD_OR_VOLATILE_INPUT", expression);
                  }
               }
            } else if (expression instanceof ArrayAccess read && !primitiveBoundary) {
               return sourceRead(read, resultKind);
            } else if (primitiveBoundary) {
               throw JavaComputationExtractor.reject("PRIMITIVE_PRECOMPUTATION_BOUNDARY", expression);
            } else if (expression instanceof CastExpression cast) {
               Expression operand = cast.getExpression();
               return this.cast(this.expression(operand, false, depth + 1), this.kind(operand.resolveTypeBinding(), operand), resultKind, expression);
            } else if (expression instanceof InfixExpression infix) {
               if (options.mathematicalOptIn() && !fieldBindings.isEmpty() && !taskMode
                     && (infix.getOperator() == InfixExpression.Operator.XOR || infix.getOperator() == InfixExpression.Operator.AND)) {
                  if (!JavaSourceContext.chargeSourceWork(unit, expression.getLength())) throw reject("FIELD_SOURCE_WORK_LIMIT", expression); //$NON-NLS-1$
                  boolean square = infix.getOperator() == InfixExpression.Operator.XOR;
                  var unary = JavaBinaryFieldSource.unary(expression, fieldBindings, square);
                  if (unary != null) {
                     Expr field = square ? de.regelsuche.sdk.optimization.BinaryFieldExpressions.square(unary.binding().field(),
                           expression(unary.value(), false, depth + 1))
                           : de.regelsuche.sdk.optimization.BinaryFieldExpressions.normalize(unary.binding().field(), expression(unary.value(), false, depth + 1));
                     return operation(NumericKind.INT, square ? NumericOperation.FIELD_SQUARE : NumericOperation.FIELD_NORMALIZE, expression,
                           JavaExpressions.operands(field).toArray(Expr[]::new));
                  }
               }
               NumericOperation operation = JavaOperationRegistry.infix(infix.getOperator())
                  .orElseThrow(() -> JavaComputationExtractor.reject("UNSUPPORTED_OPERATOR", expression));
               ArrayList<Expression> operands = new ArrayList<>();
               operands.add(infix.getLeftOperand());
               operands.add(infix.getRightOperand());

               for (Object extendedOperand : infix.extendedOperands()) {
                  operands.add((Expression)extendedOperand);
               }

               Expression left = operands.getFirst();
               NumericKind leftKind = this.kind(left.resolveTypeBinding(), left);
               Expr leftValue = this.expression(left, false, depth + 1);

               for (int index = 1; index < operands.size(); index++) {
                  Expression right = operands.get(index);
                  NumericKind rightKind = this.kind(right.resolveTypeBinding(), right);
                  boolean shift = operation == NumericOperation.SHIFT_LEFT
                     || operation == NumericOperation.SHIFT_RIGHT
                     || operation == NumericOperation.UNSIGNED_SHIFT_RIGHT;
                  NumericKind promotedKind = shift ? JavaComputationExtractor.promote(leftKind) : JavaComputationExtractor.promote(leftKind, rightKind);
                  this.selected(promotedKind, expression);
                  Expr promotedLeft = this.cast(leftValue, leftKind, promotedKind, expression);
                  Expr rightValue = this.expression(right, false, depth + 1);
                  NumericKind promotedRightKind = shift ? JavaComputationExtractor.promote(rightKind) : promotedKind;
                  rightValue = this.cast(rightValue, rightKind, promotedRightKind, right);
                  leftValue = this.operation(promotedKind, operation, expression, promotedLeft, rightValue);
                  leftKind = promotedKind;
               }

               return leftValue;
            } else if (expression instanceof PrefixExpression prefix) {
               if (prefix.getOperand() instanceof NumberLiteral && prefix.getOperator() == org.eclipse.jdt.core.dom.PrefixExpression.Operator.MINUS) {
                  return JavaComputationExtractor.literal(prefix.resolveConstantExpressionValue(), prefix);
               } else {
                  NumericKind promotedKind = JavaComputationExtractor.promote(this.kind(prefix.getOperand().resolveTypeBinding(), prefix.getOperand()));
                  Expr operandValue = this.cast(
                     this.expression(prefix.getOperand(), false, depth + 1), this.kind(prefix.getOperand().resolveTypeBinding(), prefix.getOperand()), promotedKind, prefix
                  );
                  if (prefix.getOperator() == org.eclipse.jdt.core.dom.PrefixExpression.Operator.PLUS) {
                     return operandValue;
                  } else if (prefix.getOperator() == org.eclipse.jdt.core.dom.PrefixExpression.Operator.MINUS) {
                     return this.operation(promotedKind, NumericOperation.NEGATE, prefix, operandValue);
                  } else if (prefix.getOperator() == org.eclipse.jdt.core.dom.PrefixExpression.Operator.COMPLEMENT) {
                     return this.operation(promotedKind, NumericOperation.NOT, prefix, operandValue);
                  } else {
                     throw JavaComputationExtractor.reject("MUTATING_UNARY_OPERATOR", prefix);
                  }
               }
            } else if (!(expression instanceof MethodInvocation invocation)) {
               if (expression instanceof ClassInstanceCreation construction
                  && construction.getAnonymousClassDeclaration() == null
                  && resultKind == NumericKind.BIG_INTEGER
                  && construction.arguments().size() == 1
                  && construction.arguments().getFirst() instanceof StringLiteral text) {
                  try {
                     return JavaExpressions.literal(new BigInteger(text.getLiteralValue()));
                  } catch (NumberFormatException invalidNumber) {
                     throw JavaComputationExtractor.reject("INVALID_BIG_INTEGER_LITERAL", construction);
                  }
               } else {
                  throw JavaComputationExtractor.reject("SIDE_EFFECT_OR_UNSUPPORTED_EXPRESSION", expression);
               }
            } else {
               IMethodBinding method = invocation.resolveMethodBinding();
               if (method == null || method.isRecovered()) {
                  throw JavaComputationExtractor.reject("UNRESOLVED_METHOD_BINDING", invocation);
               }
               if (Modifier.isStatic(method.getModifiers())
                  && invocation.getExpression() != null
                  && (!(invocation.getExpression() instanceof Name qualifier) || !(qualifier.resolveBinding() instanceof ITypeBinding))) {
                  throw JavaComputationExtractor.reject("STATIC_CALL_EFFECTFUL_QUALIFIER", invocation);
               }

               if (allowSourceHelpers && options.mathematicalOptIn() && !taskMode
                     && resultKind == NumericKind.INT && (options.safety() == SafetyProfile.PRESERVE_JAVA || includeValues)) {
                  var fieldCall = JavaBinaryFieldSource.resolve(unit, invocation);
                  if (fieldCall != null) {
                     var arguments = new ArrayList<Expr>();
                     int count = fieldCall.power() ? 1 : 2;
                     for (int index = 0; index < count; index++) {
                        Expression argument = (Expression) invocation.arguments().get(index);
                        Expr value = expression(argument, false, depth + 1);
                        arguments.add(cast(value, kind(argument.resolveTypeBinding(), argument), NumericKind.INT, argument));
                     }
                     if (!fieldBindings.contains(fieldCall.binding())) fieldBindings.add(fieldCall.binding());
                     Expr field = fieldCall.power()
                           ? de.regelsuche.sdk.optimization.BinaryFieldExpressions.power(fieldCall.binding().field(), arguments.getFirst(), fieldCall.exponent())
                           : de.regelsuche.sdk.optimization.BinaryFieldExpressions.multiply(fieldCall.binding().field(), arguments.getFirst(), arguments.get(1));
                     return operation(NumericKind.INT, JavaExpressions.operationOf(field).orElseThrow(), invocation,
                           JavaExpressions.operands(field).toArray(Expr[]::new));
                  }
               }

               if (allowSourceHelpers && options.mathematicalOptIn() && !taskMode
                     && resultKind == NumericKind.BIG_INTEGER) {
                  var kernel = JavaBarrettSource.resolve(unit, invocation);
                  if (kernel != null) {
                     for (var constant : kernel.constants()) {
                        if (!mathematicalField(constant) || !unshadowed(constant))
                           throw reject("BARRETT_CONSTANT_GUARD_NOT_BOUND", invocation); //$NON-NLS-1$
                        receiverGuards.add(constant.getName());
                     }
                     Expression argument = (Expression) invocation.arguments().getFirst();
                     Expr input = expression(argument, false, depth + 1);
                     if (!kernel.proves(unit, input, inputTypes)) throw reject("BARRETT_ARGUMENT_NOT_PROVED", invocation); //$NON-NLS-1$
                     return operation(NumericKind.BIG_INTEGER, NumericOperation.MOD, invocation,
                           input, JavaExpressions.literal(kernel.parameters().modulus()));
                  }
               }

               MethodDeclaration scalarMethod = allowSourceHelpers
                     ? JavaScalarMethodBody.resolve(this.unit, invocation, options.mathematicalOptIn(), taskMode) : null;
               if (scalarMethod != null) return methodInvocation(invocation, scalarMethod, depth + 1);

               if (method.getDeclaringClass().getQualifiedName().equals("java.math.BigInteger")
                  && method.getName().equals("valueOf")
                  && invocation.arguments().size() == 1) {
                  Expression argument = (Expression)invocation.arguments().getFirst();
                  Expr substituted = substitutions.get(argument);
                  if (substituted != null && JavaExpressions.isLiteral(substituted)
                        && JavaExpressions.literalValue(substituted) instanceof Number constant)
                     return JavaExpressions.literal(BigInteger.valueOf(constant.longValue()));
                  if ((argument instanceof NumberLiteral || argument instanceof PrefixExpression || argument instanceof Name)
                     && this.validatedConstant(argument) instanceof Number constant) {
                     return JavaExpressions.literal(BigInteger.valueOf(constant.longValue()));
                  } else {
                     throw JavaComputationExtractor.reject("PRIMITIVE_PRECOMPUTATION_BOUNDARY", invocation);
                  }
               } else {
                  if (invocation.arguments().size() == 1
                     && Set.of("java.lang.Float", "java.lang.Double").contains(method.getDeclaringClass().getQualifiedName())) {
                     Expression argument = (Expression)invocation.arguments().getFirst();
                     if (this.validatedConstant(argument) instanceof Number constant) {
                        if (method.getName().equals("intBitsToFloat")) {
                           return JavaExpressions.literal(Float.intBitsToFloat(constant.intValue()));
                        }

                        if (method.getName().equals("longBitsToDouble")) {
                           return JavaExpressions.literal(Double.longBitsToDouble(constant.longValue()));
                        }
                     }
                  }

                  NumericOperation operation = JavaOperationRegistry.method(method).orElse(null);
                  if (operation == null) {
                     if (JavaSourceReadShape.opaqueAccessor(invocation)) return sourceRead(invocation, resultKind);
                     throw JavaComputationExtractor.reject("UNSUPPORTED_METHOD_OR_DISPATCH", invocation);
                  }
                  ArrayList<Expr> arguments = new ArrayList<>();
                  if (!Modifier.isStatic(method.getModifiers())) {
                     if (invocation.getExpression() == null) {
                        throw JavaComputationExtractor.reject("IMPLICIT_RECEIVER", invocation);
                     }

                     arguments.add(this.expression(invocation.getExpression(), false, depth + 1));
                  } else if (invocation.getExpression() != null
                     && (!(invocation.getExpression() instanceof Name qualifier) || !(qualifier.resolveBinding() instanceof ITypeBinding))) {
                     throw JavaComputationExtractor.reject("STATIC_CALL_EFFECTFUL_QUALIFIER", invocation);
                  }

                  for (int index = 0; index < invocation.arguments().size(); index++) {
                     Expression argument = (Expression)invocation.arguments().get(index);
                     NumericKind parameterKind = this.kind(method.getParameterTypes()[index], argument);
                     boolean primitiveArgument = resultKind == NumericKind.BIG_INTEGER && parameterKind != NumericKind.BIG_INTEGER;
                     Expr argumentValue = this.expression(argument, primitiveArgument, depth + 1);
                     NumericKind argumentKind = this.kind(argument.resolveTypeBinding(), argument);
                     arguments.add(argumentKind == parameterKind ? argumentValue : this.cast(argumentValue, argumentKind, parameterKind, argument));
                  }

                  return this.operation(resultKind, operation, expression, arguments.toArray(Expr[]::new));
               }
            }
         }
      }

      Expr cast(Expr expression, NumericKind from, NumericKind to, ASTNode node) {
         if (from == to) {
            return expression;
         }

         this.selected(from, node);
         this.selected(to, node);
         Expr cast = JavaExpressions.cast(from, to, expression);
         if (!arrayReads.isEmpty() && !JavaArrayReadInputs.total(to, cast))
            throw reject("ARRAY_READ_ARITHMETIC_BOUNDARY", node); //$NON-NLS-1$
         this.trace.add(new Occurrence("cast@" + node.getStartPosition() + ":" + this.trace.size(), cast, to, to));
         return cast;
      }

      Expr operation(NumericKind kind, NumericOperation operation, ASTNode node, Expr... operands) {
         if (options.mathematicalOptIn() && kind == NumericKind.BIG_INTEGER) {
            if (operation == NumericOperation.MOD || operation == NumericOperation.MOD_INVERSE) requireGuardedPositive(operands[1], node);
            if (operation == NumericOperation.MOD_POW || operation == NumericOperation.MOD_MULTIPLY)
               requireGuardedPositive(operands[2], node);
            if (operation == NumericOperation.MOD_POW) requireGuardedPositive(operands[1], node);
         }
         Expr expression = JavaExpressions.operation(kind, operation, operands);
         if (!arrayReads.isEmpty() && !JavaArrayReadInputs.total(kind, expression))
            throw reject("ARRAY_READ_ARITHMETIC_BOUNDARY", node); //$NON-NLS-1$
         this.trace.add(new Occurrence("operation@" + node.getStartPosition() + ":" + this.trace.size(), expression, kind, kind));
         return expression;
      }

      private Expr sourceRead(Expression read, NumericKind kind) {
         if (retainedArgumentDepth != 0) throw reject("RETAINED_CALL_READ_ARGUMENT", read); //$NON-NLS-1$
         // Checked evaluation and fallback need a separate ordered memory trace contract.
         // Keep those profiles and helper memory access outside this initial admission.
         if (!arrayInputs || options.safety() != SafetyProfile.PRESERVE_JAVA || !methodFrames.isEmpty()
               || !JavaArrayReadInputs.integral(kind) || !(extendedReads ? JavaArrayReadInputs.supported(read, values.keySet())
                     : JavaSourceReadShape.established(read, values.keySet())))
            throw reject("ARRAY_READ_DEPENDENCY_BOUNDARY", read); //$NON-NLS-1$
         if (!JavaArrayReadInputs.totalPrefix(trace, outputs))
            throw reject("ARRAY_READ_ARITHMETIC_BOUNDARY", read); //$NON-NLS-1$
         if (arrayReads.size() >= 64) throw reject("ARRAY_READ_COUNT_LIMIT", read); //$NON-NLS-1$
         String inputId = "input" + inputKeys.size(); //$NON-NLS-1$
         inputKeys.put("array@" + read.getStartPosition() + ":" + arrayReads.size(), inputId); //$NON-NLS-1$ //$NON-NLS-2$
         String javaName = "_mathRead" + read.getStartPosition(); //$NON-NLS-1$
         while (reserved.contains(javaName)) javaName += "_"; //$NON-NLS-1$
         inputNames.put(inputId, javaName);
         inputTypes.put(inputId, kind.type());
         arrayReads.add(new JavaComputationRegion.ArrayRead(inputId, javaName, kind, read.getStartPosition(), read.getLength()));
         if (taskMode) taskSchedule.add(new JavaComputationTask.Event(JavaComputationTask.Kind.SOURCE_READ, inputId,
               "read@" + read.getStartPosition(), read.getStartPosition(), read.getLength(), trace.size())); //$NON-NLS-1$
         return new VariableExpr(inputId);
      }

      private void requireGuardedPositive(Expr expression, ASTNode source) {
         // Reused locals share expression nodes. Structural hashing or recursive
         // revisits can expand a short sequence of repeated doubling exponentially.
         Set<Expr> visited = Collections.newSetFromMap(new IdentityHashMap<>());
         Deque<Expr> pending = new ArrayDeque<>();
         pending.push(expression);
         while (!pending.isEmpty()) {
            Expr current = pending.pop();
            if (!visited.add(current)) continue;
            if (visited.size() > 4096) throw reject("GUARDED_POSITIVITY_SIZE_LIMIT", source);
            if (current instanceof VariableExpr input) {
               if (receiverGuards.contains(inputNames.get(input.name())))
                  assumptions.add(new SemanticAssumption(Kind.POSITIVE, input.name(), "", "explicit positive exact-receiver runtime guard"));
            } else if (!JavaExpressions.isLiteral(current)) {
               JavaExpressions.operands(current).forEach(pending::push);
            }
         }
      }

      NumericKind kind(ITypeBinding binding, ASTNode node) {
         var kind = JavaOperationRegistry.kind(binding);
         if (kind.isEmpty() && node instanceof Expression expression && binding != null
               && binding.isEqualTo(expression.resolveTypeBinding())) kind = JavaSourceReadShape.kind(expression);
         return kind.orElseThrow(() -> JavaComputationExtractor.reject("UNRESOLVED_OR_NONNUMERIC_TYPE", node));
      }

      void selected(NumericKind kind, ASTNode node) {
         if (JavaExpressionContexts.inLambda(node) && !JavaArrayReadInputs.integral(kind))
            throw reject("LAMBDA_CONTEXT_INTEGRAL_ONLY", node); //$NON-NLS-1$
         if (!arrayReads.isEmpty() && !JavaArrayReadInputs.integral(kind))
            throw reject("ARRAY_READ_ARITHMETIC_BOUNDARY", node); //$NON-NLS-1$
         if (!this.options.kinds().contains(kind)) {
            throw JavaComputationExtractor.reject("EXCLUDED_NUMERIC_KIND", node);
         }

         if (kind.floatingPoint() && this.options.targetJava() < 17) {
            throw JavaComputationExtractor.reject("PRE_JAVA_17_FLOATING_POINT", node);
         }
      }

      boolean exactBigInteger(IVariableBinding binding) {
         VariableDeclarationFragment declaration = this.declarations.get(binding.getKey());
         if (declaration != null && binding.isEffectivelyFinal() && declaration.getStartPosition() < this.first) {
            Expression initializer = declaration.getInitializer();
            if (initializer instanceof ClassInstanceCreation construction) {
               return construction.getAnonymousClassDeclaration() == null
                  && JavaOperationRegistry.kind(construction.resolveTypeBinding()).orElse(null) == NumericKind.BIG_INTEGER;
            } else if (initializer instanceof MethodInvocation factory) {
               IMethodBinding method = factory.resolveMethodBinding();
               return method != null
                  && method.getName().equals("valueOf")
                  && method.getDeclaringClass().getQualifiedName().equals("java.math.BigInteger")
                  && Modifier.isStatic(method.getModifiers());
            } else {
               return initializer instanceof Name name
                  && name.resolveBinding() instanceof IVariableBinding constant
                  && constant.isField()
                  && constant.getDeclaringClass().getQualifiedName().equals("java.math.BigInteger")
                  && Set.of("ZERO", "ONE", "TWO", "TEN").contains(constant.getName());
            }
         } else {
            return false;
         }
      }

      private boolean mathematicalField(IVariableBinding binding) {
         if (!options.mathematicalOptIn() || !Modifier.isFinal(binding.getModifiers())
               || !declarations.containsKey(binding.getKey())) return false;
         // Reading another class's static field can initialize it before a receiver's
         // original method invocation. Restrict new guarded inputs to the method's own class.
         for (ASTNode node = scope; node != null; node = node.getParent()) {
            if (node instanceof MethodDeclaration method && method.resolveBinding() != null) {
               return method.resolveBinding().getDeclaringClass().isEqualTo(binding.getDeclaringClass());
            }
         }
         return false;
      }

      private boolean unshadowed(IVariableBinding binding) {
         ASTNode enclosing = scope;
         while (enclosing != null && !(enclosing instanceof MethodDeclaration)) enclosing = enclosing.getParent();
         if (enclosing == null) return false;
         boolean[] shadowed = {false};
         enclosing.accept(new ASTVisitor() {
            @Override public boolean visit(SimpleName name) {
               if (name.isDeclaration() && name.getIdentifier().equals(binding.getName())
                     && name.resolveBinding() instanceof IVariableBinding other && !other.isField()) shadowed[0] = true;
               return !shadowed[0];
            }
         });
         return !shadowed[0];
      }

      private BigInteger literalField(IVariableBinding binding) {
         if (!binding.isField() || !Modifier.isStatic(binding.getModifiers()) || !mathematicalField(binding)) return null;
         Expression initializer = declarations.get(binding.getKey()).getInitializer();
         if (initializer instanceof MethodInvocation factory && factory.resolveMethodBinding() != null
               && factory.getName().getIdentifier().equals("valueOf") && factory.arguments().size() == 1
               && factory.resolveMethodBinding().getDeclaringClass().getQualifiedName().equals("java.math.BigInteger")
               && factory.getExpression() instanceof Name qualifier && qualifier.resolveBinding() instanceof ITypeBinding) {
            Expression argument = (Expression) factory.arguments().getFirst();
            if ((argument instanceof NumberLiteral || argument instanceof PrefixExpression prefix && prefix.getOperand() instanceof NumberLiteral)
                  && argument.resolveConstantExpressionValue() instanceof Number value)
               return BigInteger.valueOf(value.longValue());
         }
         if (initializer instanceof ClassInstanceCreation construction && construction.getAnonymousClassDeclaration() == null
               && construction.arguments().size() == 1 && construction.arguments().getFirst() instanceof StringLiteral text) {
            try {
               BigInteger value = new BigInteger(text.getLiteralValue());
               return value.abs().bitLength() <= 4096 ? value : null;
            } catch (NumberFormatException invalid) { return null; }
         }
         return null;
      }

      void addBigIntegerRangeFacts(IVariableBinding binding, String inputId) {
         Integer bound = binding.isField() ? null : this.knownMagnitudeBound(binding);
         if (bound != null || this.receiverGuards.contains(binding.getName())) {
            this.assumptions
               .add(
                  new SemanticAssumption(
                     Kind.BIG_INTEGER_BIT_LENGTH_BOUND,
                     inputId,
                     Integer.toString(bound == null ? 4096 : bound),
                     bound == null
                        ? "exact receiver guard and bitLength() < 4096 establish abs(value).bitLength <= 4096"
                        : "effectively final BigInteger factory magnitude bound"
                  )
               );
         }

         VariableDeclarationFragment declaration = this.declarations.get(binding.getKey());
         if (declaration != null && !binding.isField() && binding.isEffectivelyFinal() && declaration.getStartPosition() < this.first) {
            if (declaration.getInitializer() instanceof MethodInvocation factory) {
               IMethodBinding method = factory.resolveMethodBinding();
               if (method.getDeclaringClass().getQualifiedName().equals("java.math.BigInteger")
                  && method.getName().equals("valueOf")
                  && factory.arguments().size() == 1) {
                  Expression argument = (Expression)factory.arguments().getFirst();
                  if (this.validatedConstant(argument) instanceof Number constant && constant.longValue() > 0L) {
                     this.assumptions
                        .add(
                           new SemanticAssumption(
                              Kind.POSITIVE, inputId, "", "effectively final BigInteger.valueOf of positive integral constant at " + argument.getStartPosition()
                           )
                        );
                  } else if (this.nonnegativeIntegral(argument)) {
                     this.assumptions
                        .add(
                           new SemanticAssumption(
                              Kind.NON_NEGATIVE,
                              inputId,
                              "",
                              "effectively final BigInteger.valueOf of nonnegative integral expression at " + argument.getStartPosition()
                           )
                        );
                  }
               }
            }
         }
      }

      Integer knownMagnitudeBound(IVariableBinding binding) {
         VariableDeclarationFragment declaration = this.declarations.get(binding.getKey());
         if (declaration != null && binding.isEffectivelyFinal() && declaration.getStartPosition() < this.first) {
            Expression initializer = declaration.getInitializer();
            if (initializer instanceof MethodInvocation factory
               && factory.resolveMethodBinding() != null
               && factory.resolveMethodBinding().getDeclaringClass().getQualifiedName().equals("java.math.BigInteger")
               && factory.resolveMethodBinding().getName().equals("valueOf")) {
               return 64;
            } else if (initializer instanceof ClassInstanceCreation construction
               && construction.getAnonymousClassDeclaration() == null
               && construction.arguments().size() == 1
               && construction.arguments().getFirst() instanceof StringLiteral text) {
               try {
                  return new BigInteger(text.getLiteralValue()).abs().bitLength();
               } catch (NumberFormatException invalidNumber) {
                  return null;
               }
            } else if (initializer instanceof ClassInstanceCreation construction) {
               return byteArrayMagnitudeBound(construction);
            } else {
               return initializer instanceof Name name
                     && name.resolveBinding() instanceof IVariableBinding constant
                     && constant.isField()
                     && constant.getDeclaringClass().getQualifiedName().equals("java.math.BigInteger")
                     && Set.of("ZERO", "ONE", "TWO", "TEN").contains(constant.getName())
                  ? 4
                  : null;
            }
         } else {
            return null;
         }
      }

      /** Array contents may change, but a captured array's length bounds either byte-array constructor. */
      private Integer byteArrayMagnitudeBound(ClassInstanceCreation construction) {
         IMethodBinding constructor = construction.resolveConstructorBinding();
         if (construction.getAnonymousClassDeclaration() != null || constructor == null || constructor.isRecovered()
               || !constructor.getDeclaringClass().getQualifiedName().equals("java.math.BigInteger")) return null;
         ITypeBinding[] parameters = constructor.getParameterTypes();
         int magnitudeIndex = parameters.length == 1 ? 0
               : parameters.length == 2 && parameters[0].getQualifiedName().equals("int") ? 1 : -1;
         if (magnitudeIndex < 0 || !byteArray(parameters[magnitudeIndex])) return null;
         Expression magnitude = (Expression) construction.arguments().get(magnitudeIndex);
         while (magnitude instanceof ParenthesizedExpression parenthesized) magnitude = parenthesized.getExpression();
         if (magnitude instanceof Name name && name.resolveBinding() instanceof IVariableBinding array) {
            if (array.isRecovered() || array.isField() || !array.isEffectivelyFinal() || !byteArray(array.getType())) return null;
            VariableDeclarationFragment declaration = declarations.get(array.getKey());
            if (declaration == null || declaration.getStartPosition() >= construction.getStartPosition()) return null;
            magnitude = declaration.getInitializer();
            while (magnitude instanceof ParenthesizedExpression parenthesized) magnitude = parenthesized.getExpression();
         }
         long length;
         if (magnitude instanceof ArrayInitializer initializer) {
            length = initializer.expressions().size();
         } else if (magnitude instanceof ArrayCreation allocation && byteArray(allocation.resolveTypeBinding())) {
            if (allocation.getInitializer() != null) {
               length = allocation.getInitializer().expressions().size();
            } else if (allocation.dimensions().size() == 1) {
               Object constant;
               try {
                  constant = validatedConstant((Expression) allocation.dimensions().getFirst());
               } catch (Rejected unprovedOrigin) {
                  return null;
               }
               if (constant instanceof Number number) length = number.longValue();
               else if (constant instanceof Character character) length = character.charValue();
               else return null;
            } else return null;
         } else return null;
         return length >= 0 && length <= 512 ? (int) length * 8 : null;
      }

      private static boolean byteArray(ITypeBinding type) {
         return type != null && !type.isRecovered() && type.isArray() && type.getDimensions() == 1
               && type.getElementType().getQualifiedName().equals("byte");
      }

      boolean nonnegativeIntegral(Expression expression) {
         if (expression instanceof ParenthesizedExpression parenthesized) {
            return this.nonnegativeIntegral(parenthesized.getExpression());
         } else {
            NumericKind kind = JavaOperationRegistry.kind(expression.resolveTypeBinding()).orElse(null);
            if (kind != null && kind.integral() && kind != NumericKind.BIG_INTEGER) {
               Object constant = this.validatedConstant(expression);
               if (constant instanceof Number number) {
                  return number.longValue() >= 0L;
               } else if (!(constant instanceof Character) && kind != NumericKind.CHAR) {
                  if (expression instanceof InfixExpression infix && infix.getOperator() == Operator.AND) {
                     if (this.nonnegativeIntegral(infix.getLeftOperand()) || this.nonnegativeIntegral(infix.getRightOperand())) {
                        return true;
                     }

                     for (Object operand : infix.extendedOperands()) {
                        if (this.nonnegativeIntegral((Expression)operand)) {
                           return true;
                        }
                     }
                  }

                  return false;
               } else {
                  return true;
               }
            } else {
               return false;
            }
         }
      }

      Object validatedConstant(Expression expression) {
         Object constant = expression.resolveConstantExpressionValue();
         if (constant == null) {
            return null;
         }

         this.validateConstantOrigins(expression, new HashSet<>());
         return constant;
      }

      void validateConstantOrigins(Expression expression, final Set<String> visited) {
         if (visited.size() > 64) {
            throw JavaComputationExtractor.reject("CONSTANT_DEPENDENCY_DEPTH_LIMIT", expression);
         }

         expression.accept(
            new ASTVisitor() {
               public boolean visit(SimpleName expression) {
                  if (expression.resolveBinding() instanceof IVariableBinding binding && binding.getConstantValue() != null) {
                     if (!methodFrames.isEmpty() && binding.isField())
                        throw JavaComputationExtractor.reject("METHOD_FIELD_ACCESS", expression);
                     VariableDeclarationFragment declaration = Builder.this.declarations.get(binding.getKey());
                     if (declaration != null && declaration.getInitializer() != null) {
                        if (!visited.add(binding.getKey())) {
                           throw JavaComputationExtractor.reject("CYCLIC_CONSTANT_BINDING", expression);
                        }

                        Builder.this.validateConstantOrigins(declaration.getInitializer(), visited);
                        visited.remove(binding.getKey());
                     } else if (binding.isField()
                        && !Set.of(
                              "java.lang.Byte",
                              "java.lang.Short",
                              "java.lang.Character",
                              "java.lang.Integer",
                              "java.lang.Long",
                              "java.lang.Float",
                              "java.lang.Double",
                              "java.lang.Math"
                           )
                           .contains(binding.getDeclaringClass().getQualifiedName())) {
                        throw JavaComputationExtractor.reject("EXTERNAL_CONSTANT_BINDING", expression);
                     }
                  }

                  return true;
               }

               public boolean visit(QualifiedName expression) {
                  if (expression.resolveBinding() instanceof IVariableBinding && !(expression.getQualifier().resolveBinding() instanceof ITypeBinding)) {
                     throw JavaComputationExtractor.reject("EFFECTFUL_CONSTANT_QUALIFIER", expression);
                  } else {
                     return true;
                  }
               }

               public boolean visit(FieldAccess expression) {
                  throw JavaComputationExtractor.reject("EFFECTFUL_CONSTANT_QUALIFIER", expression);
               }
            }
         );
      }

      JavaComputationRegion finish() {
         if (this.options.safety() == SafetyProfile.CHECKED_THROW && this.followedByFloatingCheck()) {
            throw JavaComputationExtractor.reject("EXISTING_FLOATING_CHECK_MUST_REMAIN", this.scope);
         }

         final HashSet<String> bigIntegerOutputs = new HashSet<>();

         for (JavaComputationRegion.OutputBinding output : this.outputs) {
            if (output.declaredKind() == NumericKind.BIG_INTEGER) {
               bigIntegerOutputs.add(output.bindingKey());
            }
         }

         if (!bigIntegerOutputs.isEmpty() && !options.mathematicalOptIn()) {
            this.scope.accept(new ASTVisitor() {
               public boolean visit(SimpleName name) {
                  if (!(name.resolveBinding() instanceof IVariableBinding binding && bigIntegerOutputs.contains(binding.getKey()))) {
                     return true;
                  } else if (name.getStartPosition() >= Builder.this.first && name.getStartPosition() < Builder.this.end) {
                     return true;
                  } else if (JavaComputationExtractor.valueOnlyReceiverUse(name)) {
                     return true;
                  } else {
                     throw JavaComputationExtractor.reject("BIG_INTEGER_IDENTITY_OR_ESCAPE", name);
                  }
               }
            });
         }

         if (this.options.safety() == SafetyProfile.PRESERVE_JAVA && this.trace.stream().anyMatch(occurrence -> occurrence.evaluatedKind().floatingPoint())) {
            final HashSet<String> floatingOutputs = new HashSet<>();

            for (JavaComputationRegion.OutputBinding output : this.outputs) {
               if (output.declaredKind().floatingPoint()) {
                  floatingOutputs.add(output.bindingKey());
               }
            }

            final boolean[] canonicalOnly = new boolean[]{this.outputs.stream()
                  .noneMatch(output -> output.returnValue() && output.declaredKind().floatingPoint())};
            this.scope
               .accept(
                  new ASTVisitor() {
                     public boolean visit(SimpleName name) {
                        if (name.resolveBinding() instanceof IVariableBinding binding
                           && floatingOutputs.contains(binding.getKey())
                           && (name.getStartPosition() < Builder.this.first || name.getStartPosition() >= Builder.this.end)
                           && !JavaComputationExtractor.canonicalFloatingObservation(name)) {
                           canonicalOnly[0] = false;
                        }

                        return true;
                     }
                  }
               );
            if (canonicalOnly[0]) {
               this.assumptions
                  .add(
                     new SemanticAssumption(
                        Kind.NO_NAN_PAYLOAD_OBSERVATION, "region@" + this.first, "", "all floating outputs are confined to canonical bit/value observations"
                     )
                  );
            }
         }

         return new JavaComputationRegion(
            new JointComputationPlan(this.inputTypes, Map.of(), this.planOutputs),
            new SourceEvaluationTrace(this.trace),
            this.outputs,
            this.inputNames,
            this.assumptions,
            this.reserved,
            this.receiverGuards,
            this.first,
            this.end - this.first,
            List.of(),
            this.arrayReads,
            this.fieldBindings
         );
      }

      boolean followedByFloatingCheck() {
         if (!(scope instanceof Block body)) return false;
         for (Object child : body.statements()) {
            Statement statement = (Statement)child;
            if (statement.getStartPosition() >= this.end) {
               if (statement instanceof IfStatement check && check.getElseStatement() == null) {
                  if (JavaComputationExtractor.unparenthesized(check.getExpression()) instanceof PrefixExpression negation
                     && negation.getOperator() == org.eclipse.jdt.core.dom.PrefixExpression.Operator.NOT) {
                     if (!(JavaComputationExtractor.unparenthesized(negation.getOperand()) instanceof MethodInvocation finiteCall)) {
                        return false;
                     }

                     IMethodBinding method = finiteCall.resolveMethodBinding();
                     if (method != null
                        && method.getName().equals("isFinite")
                        && finiteCall.arguments().size() == 1
                        && Set.of("java.lang.Float", "java.lang.Double").contains(method.getDeclaringClass().getQualifiedName())) {
                        if (JavaComputationExtractor.unparenthesized((Expression)finiteCall.arguments().getFirst()) instanceof SimpleName name
                           && name.resolveBinding() instanceof IVariableBinding binding
                           && !this.outputs.stream().noneMatch(output -> output.bindingKey().equals(binding.getKey()) && output.declaredKind().floatingPoint())) {
                           Statement thenStatement = check.getThenStatement();
                           if (thenStatement instanceof Block block && block.statements().size() == 1) {
                              thenStatement = (Statement)block.statements().getFirst();
                           }

                           return thenStatement instanceof ThrowStatement throwStatement
                              && throwStatement.getExpression().resolveTypeBinding() != null
                              && throwStatement.getExpression().resolveTypeBinding().getQualifiedName().equals("java.lang.ArithmeticException");
                        }

                        return false;
                     }

                     return false;
                  }

                  return false;
               }

               return false;
            }
         }

         return false;
      }
   }

   public record Diagnostic(String code, String message, int offset, int length) {
   }

   public record Extraction(List<JavaComputationRegion> regions, List<JavaComputationExtractor.Diagnostic> diagnostics) {
      public Extraction(List<JavaComputationRegion> regions, List<JavaComputationExtractor.Diagnostic> diagnostics) {
         regions = List.copyOf(regions);
         diagnostics = List.copyOf(diagnostics);
         this.regions = regions;
         this.diagnostics = diagnostics;
      }
   }

   private static final class Rejected extends RuntimeException {
      private static final long serialVersionUID = 1L;
      final int offset;
      final int length;

      Rejected(String diagnostic, ASTNode node) {
         super(diagnostic);
         this.offset = node.getStartPosition();
         this.length = node.getLength();
      }
   }
}
