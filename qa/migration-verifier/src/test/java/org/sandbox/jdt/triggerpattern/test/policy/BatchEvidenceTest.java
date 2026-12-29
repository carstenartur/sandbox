/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.triggerpattern.test.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class BatchEvidenceTest {
	private static final String ID = "a".repeat(64);
	private final JsonObject check = JsonParser.parseString("""
			{
			  "schemaVersion":"1", "tool":"sandbox-project-cleanup", "mode":"check",
			  "project":"cases", "projectLocation":"/workspace/cases",
			  "filesProcessed":2, "filesChanged":1, "changedFiles":["src/MoneyTest.java"],
			  "cleanupOptions":{"cleanup.junitcleanup":"true"}, "batchMaxFiles":2,
			  "selectedBatch":"", "batches":[{"id":"%s", "receipt":"%s",
			    "files":["src/MoneyTest.java"], "prerequisites":[], "dependencies":[], "oversized":false}],
			  "refactoringStatus":[], "planningDiagnostics":[], "errorCount":0, "errors":[]
			}
			""".formatted(ID, "b".repeat(64))).getAsJsonObject();
	private final JsonObject apply = check.deepCopy();
	@TempDir Path temp;

	@BeforeEach void sameSuccessfulTestBeforeAndAfter() throws IOException {
		for (String phase : List.of("before", "after")) {
			Files.writeString(Files.createDirectory(temp.resolve(phase)).resolve("TEST.xml"),
					"<testsuite><testcase classname='MoneyTest' name='eur'/></testsuite>");
		}
		apply.addProperty("mode", "apply");
		apply.addProperty("selectedBatch", ID);
	}

	private int verify(String... phases) throws IOException {
		var args = new ArrayList<>(List.of("--baseline", temp.resolve("before").toString(),
				"--migrated", temp.resolve("after").toString(), "--output", temp.resolve("result.json").toString()));
		for (String phase : phases) {
			args.add("--" + phase);
			args.add(Files.writeString(temp.resolve(phase + ".json"),
					("check".equals(phase) ? check : apply).toString()).toString());
		}
		return MigrationVerifier.run(args.toArray(String[]::new), null);
	}

	@Test void reviewedBatchMatchesAppliedBatch() throws IOException {
		assertEquals(0, verify("check", "apply"));
	}

	@Test void successfulCheckWithNoChangesCannotAuthorizeAnEdit() throws IOException {
		check.getAsJsonArray("changedFiles").remove(0);
		check.addProperty("filesChanged", 0);
		assertEquals(2, verify("check", "apply"));
	}

	@Test void unrelatedCheckPathCannotAuthorizeAnEdit() throws IOException {
		check.getAsJsonArray("changedFiles").remove(0);
		check.getAsJsonArray("changedFiles").add("src/OtherTest.java");
		assertEquals(2, verify("check", "apply"));
	}

	@Test void onlyAnUnfilteredCheckCanAlsoListOtherBatches() throws IOException {
		check.addProperty("filesChanged", 2);
		check.getAsJsonArray("changedFiles").add("src/OtherTest.java");
		var other = check.getAsJsonArray("batches").get(0).getAsJsonObject().deepCopy();
		other.addProperty("id", "c".repeat(64));
		other.addProperty("receipt", "d".repeat(64));
		other.getAsJsonArray("files").remove(0);
		other.getAsJsonArray("files").add("src/OtherTest.java");
		check.getAsJsonArray("batches").add(other);
		assertEquals(0, verify("check", "apply"));
		check.addProperty("selectedBatch", ID);
		assertEquals(2, verify("check", "apply"));
	}

	@Test void selectedCheckMustAlsoIncludeItsPdePrerequisite() throws IOException {
		for (JsonObject report : List.of(check, apply)) {
			report.getAsJsonArray("batches").get(0).getAsJsonObject().getAsJsonArray("prerequisites")
					.add("META-INF/MANIFEST.MF");
			report.getAsJsonArray("changedFiles").remove(0);
			report.getAsJsonArray("changedFiles").add("cases/src/MoneyTest.java");
		}
		apply.addProperty("filesChanged", 2);
		apply.getAsJsonArray("changedFiles").add("cases/META-INF/MANIFEST.MF");
		assertEquals(0, verify("check", "apply"));
		check.addProperty("selectedBatch", ID);
		assertEquals(2, verify("check", "apply"));
		check.addProperty("filesChanged", 2);
		check.getAsJsonArray("changedFiles").add("cases/META-INF/MANIFEST.MF");
		assertEquals(0, verify("check", "apply"));
	}

	@Test void reportsNeverOverwriteTheInputs() throws IOException {
		Path plan = Files.writeString(temp.resolve("check.json"), check.toString());
		Path applied = Files.writeString(temp.resolve("apply.json"), apply.toString());
		Path rules = Files.writeString(temp.resolve("rules.md"),
				"{\"renames\":{},\"allowedMissing\":[],\"allowedAdded\":[]}");
		for (Path output : List.of(plan, temp.resolve("./apply.json"), temp.resolve("rules.json"))) {
			assertEquals(2, MigrationVerifier.run(new String[] { "--baseline", temp.resolve("before").toString(),
					"--migrated", temp.resolve("after").toString(), "--check", plan.toString(),
					"--apply", applied.toString(), "--mapping", rules.toString(), "--output", output.toString() }, null));
		}
		assertEquals(check.toString(), Files.readString(plan));
		assertEquals(apply.toString(), Files.readString(applied));
		assertEquals("{\"renames\":{},\"allowedMissing\":[],\"allowedAdded\":[]}", Files.readString(rules));
	}

	@Test void changedReceiptFailsDespitePassingTests() throws IOException {
		apply.getAsJsonArray("batches").get(0).getAsJsonObject().addProperty("receipt", "c".repeat(64));
		assertNotEquals(0, verify("check", "apply"));
	}

	@Test void unreviewedFileFails() throws IOException {
		apply.addProperty("filesChanged", 2);
		apply.getAsJsonArray("changedFiles").add("src/OtherTest.java");
		assertNotEquals(0, verify("check", "apply"));
	}

	@Test void failedCheckCannotAuthorizeApply() throws IOException {
		check.addProperty("errorCount", 1);
		check.getAsJsonArray("errors").add("Missing system library");
		assertNotEquals(0, verify("check", "apply"));
	}

	@Test void neitherReportAloneIsSufficient() throws IOException {
		assertNotEquals(0, verify("check"));
		assertNotEquals(0, verify("apply"));
	}

	@Test void cleanupOptionsMustMatch() throws IOException {
		apply.getAsJsonObject("cleanupOptions").addProperty("cleanup.junitcleanup", "false");
		assertNotEquals(0, verify("check", "apply"));
	}
}
