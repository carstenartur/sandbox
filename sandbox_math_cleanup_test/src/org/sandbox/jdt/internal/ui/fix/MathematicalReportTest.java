package org.sandbox.jdt.internal.ui.fix;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.internal.corext.fix.math.MathCleanUpOptions;
import org.sandbox.jdt.internal.corext.fix.math.MathematicalAnalysis;
import com.fasterxml.jackson.databind.ObjectMapper;

class MathematicalReportTest {
 @Test void filesystemRootCannotBeAReportFile(@TempDir Path temporary) {
  var report=new MathematicalReport(1,"Example","analysis",Map.of(),Map.of(),"sdk","adapter",List.of());
  Path root=temporary.toAbsolutePath().getRoot();
  assertNotNull(root, "An absolute temporary directory must have a filesystem root");
  assertThrows(java.io.IOException.class,()->report.write(root));
 }
 @Test void observedPartialSourceMustNotBeReportedAsUnapplied() throws Exception {
  String source="class C { int r = x + 0; }";int offset=source.indexOf("x + 0");
  var analysis=new MathematicalAnalysis.Analysis(List.of(new MathematicalAnalysis.Replacement(offset,5,"x","verified")),List.of(),MathematicalEnvironment.digest(source),Map.of());
  var file=MathematicalReport.planned("C.java",source,Map.of(),MathCleanUpOptions.defaults(17),new MathematicalEnvironment.Snapshot("environment",Map.of()),analysis,false);
  var observed=file.withObserved("partial source");assertTrue(observed.applied());assertEquals("OTHER",observed.applicationStatus());assertEquals(MathematicalEnvironment.digest("partial source"),observed.observedSourceSha256());
  var restored=file.withObserved(source);assertFalse(restored.applied());assertEquals("ORIGINAL",restored.applicationStatus());
  var unavailable=file.withObserved(null);assertEquals("UNAVAILABLE",unavailable.applicationStatus());assertNull(unavailable.observedSourceSha256());
 }
 @Test void analysisReportHashesTheCompleteProposedFileWithoutClaimingApplication() throws Exception {
  String source="class C { int r = x + 0; }";int offset=source.indexOf("x + 0");
  var analysis=new MathematicalAnalysis.Analysis(List.of(new MathematicalAnalysis.Replacement(offset,5,"x","verified")),List.of(),MathematicalEnvironment.digest(source),Map.of());
  var file=MathematicalReport.planned("src/C.java",source,Map.of(),MathCleanUpOptions.defaults(17),new MathematicalEnvironment.Snapshot("environment",Map.of()),analysis,false);
  assertEquals("class C { int r = x; }",file.replacement());assertEquals(MathematicalEnvironment.digest(file.replacement()),file.afterSha256());
  assertEquals(MathematicalEnvironment.digest(source),file.sourceSha256());assertEquals(source,file.original());assertFalse(file.applied());
 }
 @Test void staleSourceCannotCreateConvincingEvidence() {
  var analysis=new MathematicalAnalysis.Analysis(List.of(),List.of(),"wrong digest",Map.of());
  assertThrows(IllegalArgumentException.class,()->MathematicalReport.planned("C.java","source",Map.of(),MathCleanUpOptions.defaults(17),new MathematicalEnvironment.Snapshot("environment",Map.of()),analysis,false));
 }
 @Test void jsonCarriesTheExactNormalizedOptionsAndStructuredArrays(@TempDir Path temporary) throws Exception {
  var values=new java.util.HashMap<>(MathCleanUpOptions.defaults(17).toMap());
  values.put(MathCleanUpOptions.TIMEOUT_SECONDS,"30");
  var configured=MathCleanUpOptions.parse(values,17);
  var options=configured.toMap();String source="class C {}";
  var analysis=new MathematicalAnalysis.Analysis(List.of(),List.of(new MathematicalAnalysis.Diagnostic("NO_CHANGE","unchanged",0,source.length())),MathematicalEnvironment.digest(source),Map.of());
  var file=MathematicalReport.planned("C.java",source,Map.of(),configured,new MathematicalEnvironment.Snapshot("environment",Map.of()),analysis,false);
  var report=new MathematicalReport(1,"Example","analysis",options,options,"sdk","adapter",List.of(file));
  Path output=temporary.resolve("report.json");report.write(output);
  var json=new ObjectMapper().readTree(Files.readString(output, StandardCharsets.UTF_8));
  assertEquals(1,json.path("schemaVersion").asInt());assertEquals(21,json.path("requestedOptions").size());
  assertEquals("false",json.path("requestedOptions").path(MathCleanUpOptions.REUSE_PACKED_TABLE_PLAN).asText());
  assertEquals("false",json.path("requestedOptions").path(MathCleanUpOptions.PRIVATE_ARRAY_STORAGE).asText());
  assertEquals("false",json.path("requestedOptions").path(MathCleanUpOptions.PACKED_TABLE_OUTPUTS).asText());
  assertEquals("false",json.path("requestedOptions").path(MathCleanUpOptions.ROOT_OBSERVER_GUARD).asText());
  assertEquals("false",json.path("requestedOptions").path(MathCleanUpOptions.FIELD_INVERSIONS).asText());
  assertEquals("false",json.path("requestedOptions").path(MathCleanUpOptions.ORDERED_INPUT_PREFIX).asText());
  assertEquals("false",json.path("requestedOptions").path(MathCleanUpOptions.TABLE_LOOP_INTERCHANGE).asText());
  assertEquals("false",json.path("requestedOptions").path("cleanup.mathematics.tailRecursion").asText());
  assertEquals("UNSPECIFIED",json.path("requestedOptions").path(MathCleanUpOptions.VALUE_RUNTIME).asText());
  assertEquals("30",json.path("requestedOptions").path(MathCleanUpOptions.TIMEOUT_SECONDS).asText());
  assertEquals("NONTRIVIAL",json.path("requestedOptions").path(MathCleanUpOptions.EXPLANATIONS).asText());
  assertEquals("false",json.path("requestedOptions").path(MathCleanUpOptions.MATHEMATICAL_OPT_IN).asText());
  assertEquals(json.path("requestedOptions"),json.path("configProperties"));assertEquals(json.path("requestedOptions"),json.path("files").get(0).path("options"));
  assertTrue(json.path("files").get(0).path("changes").isArray());assertTrue(json.path("files").get(0).path("evidence").isArray());
  assertEquals("NO_CHANGE",json.path("files").get(0).path("diagnostics").get(0).path("code").asText());
 }
}
