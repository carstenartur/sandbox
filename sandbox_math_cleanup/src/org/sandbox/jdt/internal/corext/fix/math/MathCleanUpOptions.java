/* ****************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 at https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.internal.corext.fix.math;

import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.OptimizationGoal;
import de.regelsuche.sdk.optimization.OptimizationBudget;
import de.regelsuche.sdk.optimization.SafetyProfile;

/** Immutable explicit numerical contract, independent of the host Java level. */
public record MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety,
        OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
        int targetJava, List<String> exclusions, boolean mathematicalOptIn, ExplanationMode explanations, int timeoutSeconds, boolean tailRecursion, ValueRuntime valueRuntime,
        boolean fieldInversions, boolean orderedInputPrefix, boolean tableLoopInterchange, boolean rootObserverGuard, boolean packedTableOutputs, boolean computedBytePacking) {
 public static final String COMPUTED_BYTE_PACKING = "cleanup.mathematics.computedBytePacking"; //$NON-NLS-1$
 public static final String COMPUTED_BYTE_PACKING_CONTRACT = "Compute up to eight byte-field products in one word without secret-indexed lookup tables. Allow private helpers and reordered accesses while inputs and coefficients stay stable and output arrays have exclusive access during the call. Benchmark the complete workload."; //$NON-NLS-1$
 public static final String PACKED_TABLE_OUTPUTS = "cleanup.mathematics.packedTableOutputs"; //$NON-NLS-1$
 public static final String PACKED_TABLE_CONTRACT = "Pack up to four table outputs using temporary lookup arrays (up to 256 KiB of entries plus a 2 KiB buffer; benchmark on your workload)."; //$NON-NLS-1$
 public static final String TABLE_LOOP_INTERCHANGE = "cleanup.mathematics.tableLoopInterchange"; //$NON-NLS-1$
 public static final String TABLE_LOOP_CONTRACT = "Allow a private static helper and reorder byte-table loops with stable inputs, coefficients and lookup arrays and exclusive access to output rows and their matrix during the call."; //$NON-NLS-1$
 public static final String ROOT_OBSERVER_GUARD = "cleanup.mathematics.rootObserverGuard"; //$NON-NLS-1$
 public static final String ORDERED_INPUT_PREFIX = "cleanup.mathematics.orderedInputPrefix"; //$NON-NLS-1$
 public static final String FIELD_INVERSIONS = "cleanup.mathematics.fieldInversions"; //$NON-NLS-1$
 public static final String TAIL_RECURSION = "cleanup.mathematics.tailRecursion";
 public static final String TAIL_WARNING = "Tail recursion conversion requires explicit ALLOW_FRAME_ELISION consent: removing recursive frames can change stack observation and StackOverflowError behavior. Numerical state transfer is verified independently.";
 public enum ValueRuntime { UNSPECIFIED, AUDITED_OPENJDK_25_0_5_8 }
 public static final String VALUE_RUNTIME = "cleanup.mathematics.valueRuntime";
 public static final String VALUE_RUNTIME_WARNING = "Value reuse requires deployment on the explicitly audited OpenJDK 25.0.5+8 scalar implementation. Analysis and Apply check its bytecode; Java source level is independent. Unmatched analysis/Apply runtimes reject reuse. Deployment elsewhere requires requalification.";
 public enum ExplanationMode { NONE, NONTRIVIAL, ALL }
 public static final String EXPLANATIONS = "cleanup.mathematics.explanations";
 public static final String CLEANUP = "cleanup.mathematics";
 public static final String KINDS = "cleanup.mathematics.numericKinds";
 public static final String SAFETY = "cleanup.mathematics.safetyProfile";
 public static final String GOAL = "cleanup.mathematics.goal";
 public static final String WORK_BUDGET = "cleanup.mathematics.workBudget";
 public static final String TIMEOUT_SECONDS = "cleanup.mathematics.timeoutSeconds";
 public static final int DEFAULT_TIMEOUT_SECONDS = 5;
 public static final int MAX_TIMEOUT_SECONDS = 300;
 public static final String MAX_STATES = "cleanup.mathematics.maxStates";
 public static final String CHECKED_OPT_IN = "cleanup.mathematics.checkedOptIn";
 public static final String EXCLUSIONS = "cleanup.mathematics.exclusions";
 public static final String UNDERFLOW = "cleanup.mathematics.underflowChecks";
 public static final String MATHEMATICAL_OPT_IN = "cleanup.mathematics.mathematicalOptIn";
 public static final String MATHEMATICAL_WARNING = "Mathematical mode may change overflow behavior, BigInteger result reference identity and allocation-failure timing. Proven local ranges and contract changes are documented in source.";
 public static final String CHECKED_WARNING = "CHECKED_THROW changes the Java contract: numerical violations may throw ArithmeticException. Both the original and replacement operations must be checked.";
 private static final Set<String> KEYS= Set.of(CLEANUP,KINDS,SAFETY,GOAL,WORK_BUDGET,MAX_STATES,CHECKED_OPT_IN,EXCLUSIONS,UNDERFLOW,MATHEMATICAL_OPT_IN,EXPLANATIONS,TIMEOUT_SECONDS,TAIL_RECURSION,VALUE_RUNTIME,FIELD_INVERSIONS,ORDERED_INPUT_PREFIX,TABLE_LOOP_INTERCHANGE,ROOT_OBSERVER_GUARD,PACKED_TABLE_OUTPUTS,COMPUTED_BYTE_PACKING);

 /** The same actual project path policy applies to ordinary and structural proposals. */
 public boolean excludes(Path path) {
  Objects.requireNonNull(path);
  return exclusions.stream().anyMatch(pattern -> FileSystems.getDefault().getPathMatcher("glob:" + pattern).matches(path)); //$NON-NLS-1$
 }

 /** Existing programmatic callers retain their explicitly comment-free output. */
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety,
   OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,false,ExplanationMode.NONE);
 }
 /** Existing mathematical-mode callers retain comment-free output. */
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety,
   OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions, boolean mathematicalOptIn) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,mathematicalOptIn,ExplanationMode.NONE);
 }
 /** Source-explanation callers do not implicitly opt into a different numerical contract. */
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety,
   OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions, ExplanationMode explanations) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,false,explanations);
 }
 /** Profiles and callers predating configurable timeouts keep the five-second bound. */
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety,
   OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions, boolean mathematicalOptIn, ExplanationMode explanations) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,
    mathematicalOptIn,explanations,DEFAULT_TIMEOUT_SECONDS);
 }
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety, OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions, boolean mathematicalOptIn, ExplanationMode explanations, int timeoutSeconds) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,mathematicalOptIn,explanations,timeoutSeconds,false,ValueRuntime.UNSPECIFIED);
 }
 /** Existing runtime choices never grant permission to remove recursive frames. */
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety, OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions, boolean mathematicalOptIn, ExplanationMode explanations, int timeoutSeconds, ValueRuntime valueRuntime) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,mathematicalOptIn,explanations,timeoutSeconds,false,valueRuntime);
 }
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety, OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions, boolean mathematicalOptIn, ExplanationMode explanations, int timeoutSeconds, boolean tailRecursion) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,mathematicalOptIn,explanations,timeoutSeconds,tailRecursion,ValueRuntime.UNSPECIFIED);
 }
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety, OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions, boolean mathematicalOptIn, ExplanationMode explanations, int timeoutSeconds, boolean tailRecursion, ValueRuntime valueRuntime) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,mathematicalOptIn,explanations,timeoutSeconds,tailRecursion,valueRuntime,false);
 }
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety, OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions, boolean mathematicalOptIn, ExplanationMode explanations, int timeoutSeconds, boolean tailRecursion, ValueRuntime valueRuntime, boolean fieldInversions) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,mathematicalOptIn,explanations,timeoutSeconds,tailRecursion,valueRuntime,fieldInversions,false);
 }
 /** Earlier profiles keep the source-order behavior of the prefix option. */
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety, OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions, boolean mathematicalOptIn, ExplanationMode explanations, int timeoutSeconds, boolean tailRecursion, ValueRuntime valueRuntime,
   boolean fieldInversions, boolean orderedInputPrefix) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,mathematicalOptIn,explanations,timeoutSeconds,tailRecursion,valueRuntime,fieldInversions,orderedInputPrefix,false);
 }
 /** Preserve the table-loop option in the 17-argument constructor used by existing callers. */
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety, OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions, boolean mathematicalOptIn, ExplanationMode explanations, int timeoutSeconds, boolean tailRecursion, ValueRuntime valueRuntime,
   boolean fieldInversions, boolean orderedInputPrefix, boolean tableLoopInterchange) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,mathematicalOptIn,explanations,timeoutSeconds,tailRecursion,valueRuntime,
    fieldInversions,orderedInputPrefix,tableLoopInterchange,false);
 }
 /** Existing profiles never opt into temporary table allocation implicitly. */
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety, OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions, boolean mathematicalOptIn, ExplanationMode explanations, int timeoutSeconds, boolean tailRecursion, ValueRuntime valueRuntime,
   boolean fieldInversions, boolean orderedInputPrefix, boolean tableLoopInterchange, boolean rootObserverGuard) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,mathematicalOptIn,explanations,timeoutSeconds,tailRecursion,valueRuntime,
    fieldInversions,orderedInputPrefix,tableLoopInterchange,rootObserverGuard,false);
 }
 public MathCleanUpOptions withValueRuntime(ValueRuntime runtime) {
  return new MathCleanUpOptions(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,mathematicalOptIn,explanations,timeoutSeconds,tailRecursion,runtime,fieldInversions,orderedInputPrefix,tableLoopInterchange,rootObserverGuard,packedTableOutputs,computedBytePacking);
 }
 /** Existing table-packing profiles do not authorize a different computed byte-field schedule. */
 public MathCleanUpOptions(boolean enabled, Set<NumericKind> kinds, SafetyProfile safety, OptimizationGoal goal, long workBudget, int maxStates, boolean checkedOptIn,
   int targetJava, List<String> exclusions, boolean mathematicalOptIn, ExplanationMode explanations, int timeoutSeconds, boolean tailRecursion, ValueRuntime valueRuntime,
   boolean fieldInversions, boolean orderedInputPrefix, boolean tableLoopInterchange, boolean rootObserverGuard, boolean packedTableOutputs) {
  this(enabled,kinds,safety,goal,workBudget,maxStates,checkedOptIn,targetJava,exclusions,mathematicalOptIn,explanations,timeoutSeconds,tailRecursion,valueRuntime,
    fieldInversions,orderedInputPrefix,tableLoopInterchange,rootObserverGuard,packedTableOutputs,false);
 }
 public MathCleanUpOptions {
  Objects.requireNonNull(valueRuntime,"valueRuntime");
  Objects.requireNonNull(explanations,"explanations");
  Objects.requireNonNull(kinds,"kinds"); Objects.requireNonNull(safety,"safety");
  Objects.requireNonNull(goal,"goal"); Objects.requireNonNull(exclusions,"exclusions");
  if(kinds.isEmpty()) throw new IllegalArgumentException("Select at least one numeric kind");
  kinds=Set.copyOf(kinds);
  if(workBudget<1 || workBudget>100_000_000 || maxStates<1 || maxStates>1_000_000)
   throw new IllegalArgumentException("Work budget must be 1..100000000; maximum states must be 1..1000000");
  if(timeoutSeconds<1 || timeoutSeconds>MAX_TIMEOUT_SECONDS)
   throw new IllegalArgumentException("Time limit must be 1..300 seconds per optimizer invocation");
  if(targetJava<8 || targetJava>25) throw new IllegalArgumentException("Unsupported target Java: "+targetJava);
  if(safety==SafetyProfile.CHECKED_THROW && !checkedOptIn) throw new IllegalArgumentException(CHECKED_WARNING);
  if(mathematicalOptIn && safety!=SafetyProfile.PRESERVE_JAVA)
   throw new IllegalArgumentException("Mathematical mode cannot be combined with checked or fallback safety profiles");
  if(rootObserverGuard && (safety != SafetyProfile.PRESERVE_JAVA || mathematicalOptIn || goal != OptimizationGoal.LOWER_ESTIMATED_RUNTIME))
   throw new IllegalArgumentException("Complete quadratic-root observations require Preserve Java behavior and Lower estimated runtime"); //$NON-NLS-1$
  if(orderedInputPrefix && (safety != SafetyProfile.PRESERVE_JAVA || goal != OptimizationGoal.LOWER_ESTIMATED_RUNTIME))
   throw new IllegalArgumentException("Ordered input prefix expansion requires preserve-Java safety and the runtime goal"); //$NON-NLS-1$
  if(tableLoopInterchange && (safety != SafetyProfile.PRESERVE_JAVA || goal != OptimizationGoal.LOWER_ESTIMATED_RUNTIME))
   throw new IllegalArgumentException("Byte-table loop interchange requires preserve-Java safety and the runtime goal"); //$NON-NLS-1$
  if(packedTableOutputs && !tableLoopInterchange)
   throw new IllegalArgumentException("Packed table outputs require the stable-array and exclusive-output table-loop contract"); //$NON-NLS-1$
  if(computedBytePacking && (safety != SafetyProfile.PRESERVE_JAVA || goal != OptimizationGoal.LOWER_ESTIMATED_RUNTIME))
   throw new IllegalArgumentException("Computed byte-field packing requires preserve-Java safety and the runtime goal"); //$NON-NLS-1$
  if(fieldInversions && (safety!=SafetyProfile.PRESERVE_JAVA || mathematicalOptIn || goal!=OptimizationGoal.LOWER_ESTIMATED_RUNTIME))
   throw new IllegalArgumentException("Byte-field inversion scheduling requires Preserve Java behavior and Lower estimated runtime"); //$NON-NLS-1$
  exclusions=List.copyOf(exclusions);
  for(String exclusion:exclusions) {
   if(exclusion.isBlank() || exclusion.indexOf(';')>=0 || exclusion.indexOf('\n')>=0 || exclusion.indexOf('\r')>=0)
    throw new IllegalArgumentException("Invalid exclusion: "+exclusion);
   FileSystems.getDefault().getPathMatcher("glob:"+exclusion);
  }
 }

 public static MathCleanUpOptions defaults(int targetJava) {
  return new MathCleanUpOptions(false,Set.of(NumericKind.BIG_INTEGER),SafetyProfile.PRESERVE_JAVA,
    OptimizationGoal.LOWER_ESTIMATED_RUNTIME,100_000,2000,false,targetJava,List.of(),false,ExplanationMode.NONTRIVIAL);
 }

 public static MathCleanUpOptions parse(Map<String,String> values,int targetJava) {
  Objects.requireNonNull(values,"values");
  for(var entry:values.entrySet()) {
   String key=entry.getKey();
   if(key!=null && (key.equals(CLEANUP) || key.startsWith(CLEANUP+"."))
      && (!KEYS.contains(key) || entry.getValue()==null))
    throw new IllegalArgumentException("Unknown or null mathematics option: "+key);
  }
  var defaults=defaults(targetJava);
  if(bool(values,UNDERFLOW,false)) throw new IllegalArgumentException("UNSUPPORTED_UNDERFLOW_POLICY: no tiny-and-inexact detector is implemented");
  var kinds=EnumSet.noneOf(NumericKind.class);
  for(String token:values.getOrDefault(KINDS,"BIG_INTEGER").split(",",-1)) {
   if(!kinds.add(NumericKind.valueOf(token.trim()))) throw new IllegalArgumentException("Duplicate numeric kind: "+token);
  }
  String paths=values.getOrDefault(EXCLUSIONS,"");
  return new MathCleanUpOptions(bool(values,CLEANUP,false),kinds,
    SafetyProfile.valueOf(values.getOrDefault(SAFETY,defaults.safety.name())),
    OptimizationGoal.valueOf(values.getOrDefault(GOAL,defaults.goal.name())),
    Long.parseLong(values.getOrDefault(WORK_BUDGET,Long.toString(defaults.workBudget))),
    Integer.parseInt(values.getOrDefault(MAX_STATES,Integer.toString(defaults.maxStates))),
    bool(values,CHECKED_OPT_IN,false),targetJava,
    paths.isEmpty()?List.of():Arrays.stream(paths.split(";",-1)).map(String::trim).toList(),
    bool(values,MATHEMATICAL_OPT_IN,false),
    ExplanationMode.valueOf(values.getOrDefault(EXPLANATIONS,defaults.explanations.name())),
    Integer.parseInt(values.getOrDefault(TIMEOUT_SECONDS,Integer.toString(defaults.timeoutSeconds))),
    bool(values,TAIL_RECURSION,false),
    ValueRuntime.valueOf(values.getOrDefault(VALUE_RUNTIME,defaults.valueRuntime.name())),
    bool(values,FIELD_INVERSIONS,false),bool(values,ORDERED_INPUT_PREFIX,false),bool(values,TABLE_LOOP_INTERCHANGE,false),bool(values,ROOT_OBSERVER_GUARD,false),bool(values,PACKED_TABLE_OUTPUTS,false),bool(values,COMPUTED_BYTE_PACKING,false));
 }

 /** Allocate only the caller's remaining work; time is a separate best-effort bound. */
 public OptimizationBudget optimizationBudget(long permittedWork) {
  if(permittedWork<1 || permittedWork>workBudget)
   throw new IllegalArgumentException("Search allocation must fit the remaining file work budget");
  return new OptimizationBudget(permittedWork,maxStates,64,timeoutSeconds*1000L);
 }

 public Map<String,String> toMap() {
  Map<String,String> values=new LinkedHashMap<>();
  values.put(CLEANUP,Boolean.toString(enabled));
  values.put(KINDS,kinds.stream().sorted().map(Enum::name).collect(Collectors.joining(",")));
  values.put(SAFETY,safety.name());values.put(GOAL,goal.name());
  values.put(WORK_BUDGET,Long.toString(workBudget));values.put(MAX_STATES,Integer.toString(maxStates));
  values.put(CHECKED_OPT_IN,Boolean.toString(checkedOptIn));values.put(EXCLUSIONS,String.join(";",exclusions));
  values.put(UNDERFLOW,"false");values.put(MATHEMATICAL_OPT_IN,Boolean.toString(mathematicalOptIn));
  values.put(TIMEOUT_SECONDS,Integer.toString(timeoutSeconds));
  values.put(TAIL_RECURSION,Boolean.toString(tailRecursion));
  values.put(VALUE_RUNTIME,valueRuntime.name());
  values.put(FIELD_INVERSIONS,Boolean.toString(fieldInversions));
  values.put(TABLE_LOOP_INTERCHANGE,Boolean.toString(tableLoopInterchange));
  values.put(PACKED_TABLE_OUTPUTS,Boolean.toString(packedTableOutputs));
  values.put(COMPUTED_BYTE_PACKING,Boolean.toString(computedBytePacking));
  values.put(ORDERED_INPUT_PREFIX,Boolean.toString(orderedInputPrefix));
  values.put(ROOT_OBSERVER_GUARD,Boolean.toString(rootObserverGuard));
  values.put(EXPLANATIONS,explanations.name());return Map.copyOf(values);
 }

 private static boolean bool(Map<String,String> values,String key,boolean fallback) {
  String value=values.get(key);if(value==null)return fallback;
  return switch(value) {case "true" -> true;case "false" -> false;
   default -> throw new IllegalArgumentException("Invalid boolean for "+key+": "+value);};
 }
}
