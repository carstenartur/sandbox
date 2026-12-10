/* *****************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import de.regelsuche.sdk.optimization.*;

class MathCleanUpOptionsTest {
 @Test void tailConsentIsDefaultOffIndependentAndSurvivesRuntimeSelection() {
  String key="cleanup.mathematics.tailRecursion";
  var defaults=MathCleanUpOptions.defaults(17);assertEquals("false",defaults.toMap().get(key));
  var legacy=new MathCleanUpOptions(true,Set.of(NumericKind.INT),SafetyProfile.PRESERVE_JAVA,
    OptimizationGoal.READABILITY,100000,2000,false,17,List.of(),true,MathCleanUpOptions.ExplanationMode.NONE,5);
  assertEquals("false",legacy.toMap().get(key));
  var runtimeLegacy=new MathCleanUpOptions(true,Set.of(NumericKind.INT),SafetyProfile.PRESERVE_JAVA,
    OptimizationGoal.READABILITY,100000,2000,false,17,List.of(),true,MathCleanUpOptions.ExplanationMode.NONE,5,
    MathCleanUpOptions.ValueRuntime.AUDITED_OPENJDK_25_0_5_8);
  assertEquals("false",runtimeLegacy.toMap().get(key));
  for(boolean enabled:List.of(false,true)) for(boolean mathematical:List.of(false,true)) {
   var values=new HashMap<>(defaults.toMap());values.put(MathCleanUpOptions.CLEANUP,Boolean.toString(enabled));
   values.put(MathCleanUpOptions.MATHEMATICAL_OPT_IN,Boolean.toString(mathematical));values.put(key,"true");
   var parsed=assertDoesNotThrow(()->MathCleanUpOptions.parse(values,17));
   assertEquals("true",parsed.toMap().get(key));assertEquals(enabled,parsed.enabled());assertEquals(mathematical,parsed.mathematicalOptIn());
   assertEquals(parsed,MathCleanUpOptions.parse(parsed.toMap(),17));
   assertEquals("true",parsed.withValueRuntime(MathCleanUpOptions.ValueRuntime.AUDITED_OPENJDK_25_0_5_8).toMap().get(key));
  }
  assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(Map.of(key,"yes"),17));
 }
 @Test void disabledDefaultSelectsOnlyBigIntegerAndPreservesJava() {
  var options= assertDoesNotThrow(() -> MathCleanUpOptions.defaults(17));
  assertFalse(options.enabled()); assertEquals(Set.of(NumericKind.BIG_INTEGER),options.kinds());
  assertEquals(SafetyProfile.PRESERVE_JAVA,options.safety());
  assertEquals(OptimizationGoal.LOWER_ESTIMATED_RUNTIME,options.goal());
  assertEquals(100000,options.workBudget());assertEquals(2000,options.maxStates());
  assertFalse(options.checkedOptIn());assertEquals(17,options.targetJava());assertEquals(List.of(),options.exclusions());
 }
 @Test void rootObservationRequiresExplicitConsentInThePreserveJavaRuntimeProfile() {
  String key = MathCleanUpOptions.ROOT_OBSERVER_GUARD;
  var defaults = MathCleanUpOptions.defaults(17);
  assertFalse(defaults.rootObserverGuard());
  assertFalse(MathCleanUpOptions.parse(Map.of(),17).rootObserverGuard());
  assertEquals("false",defaults.toMap().get(key));
  var selected = MathCleanUpOptions.parse(Map.of(key,"true"),17);
  assertTrue(selected.rootObserverGuard());
  assertFalse(selected.orderedInputPrefix());
  assertFalse(selected.fieldInversions());
  assertEquals(selected,MathCleanUpOptions.parse(selected.toMap(),17));
  assertTrue(selected.withValueRuntime(MathCleanUpOptions.ValueRuntime.UNSPECIFIED).rootObserverGuard());
  assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(Map.of(key,"yes"),17));
  for (var incompatible : List.of(Map.entry(MathCleanUpOptions.GOAL,"READABILITY"),
      Map.entry(MathCleanUpOptions.MATHEMATICAL_OPT_IN,"true"),Map.entry(MathCleanUpOptions.SAFETY,"GUARDED_FALLBACK"))) {
   assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(Map.of(key,"true",incompatible.getKey(),incompatible.getValue()),17));
  }
 }
 @Test void kindsSafetyAndGoalAreIndependentAndRoundTrip() {
  for(var kind:NumericKind.values()) for(var safety:SafetyProfile.values()) for(var goal:OptimizationGoal.values()) {
   var map=new HashMap<String,String>();map.put(MathCleanUpOptions.CLEANUP,"true");map.put(MathCleanUpOptions.KINDS,kind.name());
   map.put(MathCleanUpOptions.SAFETY,safety.name());map.put(MathCleanUpOptions.GOAL,goal.name());
   map.put(MathCleanUpOptions.CHECKED_OPT_IN,Boolean.toString(safety==SafetyProfile.CHECKED_THROW));
   var value=assertDoesNotThrow(() -> MathCleanUpOptions.parse(map,21));
   assertTrue(value.enabled());assertEquals(Set.of(kind),value.kinds());assertEquals(safety,value.safety());assertEquals(goal,value.goal());
   assertEquals(value,assertDoesNotThrow(() -> MathCleanUpOptions.parse(value.toMap(),21)));
  }
 }
 @Test void tableInterchangeRequiresExplicitRuntimeProfileAndRoundTrips() {
  var defaults=MathCleanUpOptions.defaults(17);
  assertFalse(defaults.tableLoopInterchange());
  var chosen=MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.TABLE_LOOP_INTERCHANGE,"true"),17);
  assertTrue(chosen.tableLoopInterchange());
  assertEquals(chosen,MathCleanUpOptions.parse(chosen.toMap(),17));
  assertTrue(chosen.withValueRuntime(chosen.valueRuntime()).tableLoopInterchange());
  assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(
    Map.of(MathCleanUpOptions.TABLE_LOOP_INTERCHANGE,"true",MathCleanUpOptions.GOAL,"READABILITY"),17));
 }
 @Test void packedTableAllocationRequiresIndependentConsentAndRoundTrips() {
  var defaults=MathCleanUpOptions.defaults(17);
  assertFalse(defaults.packedTableOutputs());
  assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.PACKED_TABLE_OUTPUTS,"true"),17));
  var chosen=MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.TABLE_LOOP_INTERCHANGE,"true",MathCleanUpOptions.PACKED_TABLE_OUTPUTS,"true"),17);
  assertTrue(chosen.packedTableOutputs());
  assertEquals(chosen,MathCleanUpOptions.parse(chosen.toMap(),17));
  assertTrue(chosen.withValueRuntime(chosen.valueRuntime()).packedTableOutputs());
  assertFalse(MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.TABLE_LOOP_INTERCHANGE,"true"),17).packedTableOutputs());
 }
 @Test void computedBytePackingIsIndependentAndNeverEnabledByAnOlderProfile() {
  assertFalse(MathCleanUpOptions.defaults(17).computedBytePacking());
  var chosen=MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.COMPUTED_BYTE_PACKING,"true"),17);
  assertTrue(chosen.computedBytePacking());
  assertFalse(chosen.tableLoopInterchange());
  assertFalse(chosen.packedTableOutputs());
  assertEquals(chosen,MathCleanUpOptions.parse(chosen.toMap(),17));
  assertTrue(chosen.withValueRuntime(chosen.valueRuntime()).computedBytePacking());
  assertFalse(MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.TABLE_LOOP_INTERCHANGE,"true",MathCleanUpOptions.PACKED_TABLE_OUTPUTS,"true"),17).computedBytePacking());
  assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.COMPUTED_BYTE_PACKING,"true",MathCleanUpOptions.GOAL,"READABILITY"),17));
 }
 @ParameterizedTest(name = "tableLoopInterchange={0}, rootObserverGuard={1}")
 @CsvSource({"false, false", "true, false", "false, true", "true, true"})
 void tableInterchangeAndRootObserverConsentRemainIndependent(boolean table, boolean observer) {
  var tableKey = MathCleanUpOptions.TABLE_LOOP_INTERCHANGE;
  var observerKey = MathCleanUpOptions.ROOT_OBSERVER_GUARD;
  var values = Map.of(tableKey, Boolean.toString(table), observerKey, Boolean.toString(observer));
  var parsed = MathCleanUpOptions.parse(values, 17);
  assertEquals(table, parsed.tableLoopInterchange());
  assertEquals(observer, parsed.rootObserverGuard());
  var serialized = parsed.toMap();
  assertEquals(values.get(tableKey), serialized.get(tableKey));
  assertEquals(values.get(observerKey), serialized.get(observerKey));
  assertEquals(parsed, MathCleanUpOptions.parse(serialized, 17));

  var runtime = MathCleanUpOptions.ValueRuntime.AUDITED_OPENJDK_25_0_5_8;
  var switched = parsed.withValueRuntime(runtime);
  assertEquals(runtime, switched.valueRuntime());
  assertEquals(table, switched.tableLoopInterchange());
  assertEquals(observer, switched.rootObserverGuard());
 }
 @Test void historicalSeventeenArgumentConstructorSelectsOnlyTableLoopInterchange() {
  var options = new MathCleanUpOptions(true, Set.of(NumericKind.INT), SafetyProfile.PRESERVE_JAVA,
    OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 100_000, 2_000, false, 17, List.of(), false,
    MathCleanUpOptions.ExplanationMode.NONE, 5, false, MathCleanUpOptions.ValueRuntime.UNSPECIFIED,
    false, false, true);
  assertTrue(options.tableLoopInterchange());
  assertFalse(options.rootObserverGuard());
 }
 @Test void unknownNamesEnumsBooleansAndNullValuesAreRejected() {
  for(var pair:List.of(Map.entry("cleanup.mathematics.typo","true"),Map.entry(MathCleanUpOptions.KINDS,"BIG_DECIMAL"),Map.entry(MathCleanUpOptions.KINDS,"INT,INT"),Map.entry(MathCleanUpOptions.KINDS,""),Map.entry(MathCleanUpOptions.KINDS,"INT,"),Map.entry(MathCleanUpOptions.SAFETY,"FAST"),Map.entry(MathCleanUpOptions.GOAL,"SPEED"),Map.entry(MathCleanUpOptions.CLEANUP,"yes"),Map.entry(MathCleanUpOptions.CHECKED_OPT_IN,"TRUE"))) {
   assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(Map.of(pair.getKey(),pair.getValue()),17),pair.toString());
  }
  var nullValue=new HashMap<String,String>();nullValue.put(MathCleanUpOptions.GOAL,null);
  assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(nullValue,17));
 }
 @Test void checkedContractNeedsSeparateExplicitConsentEvenWhenDisabled() {
  var map=new HashMap<String,String>();map.put(MathCleanUpOptions.SAFETY,"CHECKED_THROW");
  assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(map,17));
  map.put(MathCleanUpOptions.CHECKED_OPT_IN,"true");
  assertTrue(assertDoesNotThrow(()->MathCleanUpOptions.parse(map,17)).checkedOptIn());
 }
 @Test void budgetsAndTargetAreBounded() {
  for(String value:List.of("0","-1","100000001","9223372036854775808","work")) assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.WORK_BUDGET,value),17));
  for(String value:List.of("0","-1","1000001","2147483648")) assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.MAX_STATES,value),17));
  for(int target:List.of(7,26)) assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.defaults(target));
  var upper=assertDoesNotThrow(()->MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.WORK_BUDGET,"100000000",MathCleanUpOptions.MAX_STATES,"1000000"),25));
  assertEquals(100000000,upper.workBudget());assertEquals(1000000,upper.maxStates());
 }
 @Test void collectionsAreDefensiveAndExclusionsValidated() {
  var kinds=EnumSet.of(NumericKind.INT,NumericKind.LONG);var exclusions=new ArrayList<>(List.of("**/generated/**"));
  var value=new MathCleanUpOptions(true,kinds,SafetyProfile.PRESERVE_JAVA,OptimizationGoal.READABILITY,1,1,false,8,exclusions);
  kinds.clear();exclusions.clear();assertEquals(2,value.kinds().size());assertEquals(1,value.exclusions().size());
  assertThrows(UnsupportedOperationException.class,()->value.kinds().clear());assertThrows(UnsupportedOperationException.class,()->value.exclusions().clear());
  for(String pattern:List.of("[","a;;b","a;","a\nb")) assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.EXCLUSIONS,pattern),17));
 }
 @Test void exclusionsUseTheCompleteProjectPathForEveryProposalKind() {
  var path=java.nio.file.Path.of("Project","src","example","Computation.java").toAbsolutePath();
  assertFalse(MathCleanUpOptions.defaults(17).excludes(path));
  for(String pattern:List.of("**/Computation.java","**/example/**","**/Project/src/**"))
   assertTrue(MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.EXCLUSIONS,pattern),17).excludes(path),pattern);
  assertFalse(MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.EXCLUSIONS,"**/other/**"),17).excludes(path));
 }
 @Test void underflowIsExplicitlyUnsupportedAndOtherCleanupKeysAreAllowed() {
  var failure=assertThrows(IllegalArgumentException.class,()->MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.UNDERFLOW,"true"),17));assertTrue(failure.getMessage().contains("UNSUPPORTED_UNDERFLOW_POLICY"));
  var options=assertDoesNotThrow(()->MathCleanUpOptions.parse(Map.of("cleanup.unrelated","true",MathCleanUpOptions.UNDERFLOW,"false"),17));assertFalse(options.enabled());
 }
 @Test void optionFamiliesAndHistoricalConstructorsRemainIndependent() {
  var defaults=MathCleanUpOptions.defaults(17);
  assertEquals(20,defaults.toMap().size());
  assertFalse(defaults.fieldInversions());
  assertFalse(defaults.orderedInputPrefix());
  var prefix = MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.ORDERED_INPUT_PREFIX, "true",
          MathCleanUpOptions.GOAL, "LOWER_ESTIMATED_RUNTIME"), 17);
  assertEquals(prefix, MathCleanUpOptions.parse(prefix.toMap(), 17));
  assertTrue(prefix.orderedInputPrefix());
  assertFalse(prefix.tableLoopInterchange());
  assertEquals(MathCleanUpOptions.ValueRuntime.UNSPECIFIED,defaults.valueRuntime());
  assertEquals(5,defaults.timeoutSeconds());
  assertFalse(defaults.mathematicalOptIn());
  assertEquals(MathCleanUpOptions.ExplanationMode.NONTRIVIAL,defaults.explanations());
  var legacy=new MathCleanUpOptions(true,Set.of(NumericKind.INT),SafetyProfile.PRESERVE_JAVA,
    OptimizationGoal.READABILITY,100000,2000,false,17,List.of());
  var mathematical=new MathCleanUpOptions(true,Set.of(NumericKind.INT),SafetyProfile.PRESERVE_JAVA,
    OptimizationGoal.READABILITY,100000,2000,false,17,List.of(),true);
  var explained=new MathCleanUpOptions(true,Set.of(NumericKind.INT),SafetyProfile.PRESERVE_JAVA,
    OptimizationGoal.READABILITY,100000,2000,false,17,List.of(),MathCleanUpOptions.ExplanationMode.ALL);
  var combined=new MathCleanUpOptions(true,Set.of(NumericKind.INT),SafetyProfile.PRESERVE_JAVA,
    OptimizationGoal.READABILITY,100000,2000,false,17,List.of(),true,MathCleanUpOptions.ExplanationMode.ALL);
  var timeout=new MathCleanUpOptions(true,Set.of(NumericKind.INT),SafetyProfile.PRESERVE_JAVA,
    OptimizationGoal.READABILITY,100000,2000,false,17,List.of(),true,MathCleanUpOptions.ExplanationMode.ALL,9);
  for(var historical:List.of(legacy,mathematical,explained,combined,timeout))
   assertEquals(MathCleanUpOptions.ValueRuntime.UNSPECIFIED,historical.valueRuntime());
  assertEquals(9,timeout.timeoutSeconds());
  assertFalse(legacy.mathematicalOptIn());
  assertEquals(MathCleanUpOptions.ExplanationMode.NONE,legacy.explanations());
  assertTrue(mathematical.mathematicalOptIn());
  assertEquals(MathCleanUpOptions.ExplanationMode.NONE,mathematical.explanations());
  assertFalse(explained.mathematicalOptIn());
  assertEquals(MathCleanUpOptions.ExplanationMode.ALL,explained.explanations());
  for(var mode:MathCleanUpOptions.ExplanationMode.values()) for(boolean optIn:List.of(false,true)) {
   var values=new HashMap<>(defaults.toMap());
   values.put(MathCleanUpOptions.MATHEMATICAL_OPT_IN,Boolean.toString(optIn));
   values.put(MathCleanUpOptions.EXPLANATIONS,mode.name());
   var parsed=MathCleanUpOptions.parse(values,17);
   assertEquals(MathCleanUpOptions.ValueRuntime.UNSPECIFIED,parsed.valueRuntime());
   assertEquals(optIn,parsed.mathematicalOptIn());assertEquals(mode,parsed.explanations());
   assertEquals(parsed,MathCleanUpOptions.parse(parsed.toMap(),17));
  }
 }
}
