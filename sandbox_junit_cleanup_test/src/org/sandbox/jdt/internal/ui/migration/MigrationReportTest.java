/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.ui.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MigrationReportTest {
	private static final String CHECK= """
			{"schemaVersion":"1","tool":"sandbox-project-cleanup","mode":"check","project":"Example",
			 "batchMaxFiles":1,"errorCount":0,"errors":[],"batches":[
			   {"id":"BATCH_ID","receipt":"RECEIPT","files":["Base.java","Test.java"],
			    "prerequisites":["pom.xml"],"dependencies":["Shared base"],"oversized":true}],
			 "planningDiagnostics":[],"refactoringStatus":[]}
			""".replace("BATCH_ID", "1".repeat(64)).replace("RECEIPT", "a".repeat(64)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$

	@Test
	void preservesTheWholeComponent(@TempDir Path temp) throws IOException {
		var report= MigrationReport.read(Files.writeString(temp.resolve("check.json"), CHECK)); //$NON-NLS-1$
		var batch= report.batches().getFirst();
		assertTrue(batch.oversized());
		assertEquals(2, batch.files().size());
		assertEquals("pom.xml", batch.prerequisites().getFirst()); //$NON-NLS-1$
		assertEquals("--mode apply --batch-max-files 1 --batch " + batch.id() + " --batch-receipt " + batch.receipt(), //$NON-NLS-1$ //$NON-NLS-2$
				report.applyArguments(batch));
	}

	@Test
	void rejectsUnsafeOrInconsistentInputs(@TempDir Path temp) throws IOException {
		var path= temp.resolve("check.json"); //$NON-NLS-1$
		for (String bad : new String[] { CHECK.replace("check", "apply"), CHECK.replace("true", "false"), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
				CHECK.replace("a".repeat(64), "--extra-option"), "{" }) { //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			Files.writeString(path, bad);
			assertThrows(IOException.class, () -> MigrationReport.read(path));
		}
	}

	@Test
	void rejectsNullEntriesBeforeConstructingTheViewModel(@TempDir Path temp) throws IOException {
		var path= temp.resolve("check.json"); //$NON-NLS-1$
		for (String bad : new String[] {
				CHECK.replace("\"Base.java\"", "null"), //$NON-NLS-1$ //$NON-NLS-2$
				CHECK.replace("[\"pom.xml\"]", "null"), //$NON-NLS-1$ //$NON-NLS-2$
				CHECK.replace("\"batches\":[", "\"batches\":[null,"), //$NON-NLS-1$ //$NON-NLS-2$
				CHECK.replace("\"" + "1".repeat(64) + "\"", "null"), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
				CHECK.replace("\"refactoringStatus\":[]", "\"refactoringStatus\":[null]"), //$NON-NLS-1$ //$NON-NLS-2$
				CHECK.replace("\"planningDiagnostics\":[]", "\"planningDiagnostics\":[null]"), //$NON-NLS-1$ //$NON-NLS-2$
				CHECK.replace("\"planningDiagnostics\":[]", "\"planningDiagnostics\":[{\"candidates\":[{}]}]") }) { //$NON-NLS-1$ //$NON-NLS-2$
			Files.writeString(path, bad);
			assertThrows(IOException.class, () -> MigrationReport.read(path), bad);
		}
	}

	@Test
	void displaysGapAdviceAndPlannerScope(@TempDir Path temp) throws IOException {
		String plan= """
				{"planner":{"candidates":[{"candidateId":"A","message":"Missing base.",
				"reasonCode":"PARAMETERIZED_HIERARCHY_OUTSIDE_SCOPE"}]},
				"gaps":[{"type":"B","reasonCode":"RULE","explanation":"Custom rule.","remediation":"Port directly."}]}
				"""; //$NON-NLS-1$
		String json= CHECK.replace("\"planningDiagnostics\":[]", "\"planningDiagnostics\":[" + plan + "]"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		var report= MigrationReport.read(Files.writeString(temp.resolve("check.json"), json)); //$NON-NLS-1$
		assertTrue(report.diagnostics().getFirst().contains("editable base class")); //$NON-NLS-1$
		assertTrue(report.diagnostics().getLast().contains("Port directly.")); //$NON-NLS-1$
	}
}
