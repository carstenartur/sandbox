/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.ui.migration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;

/** Immutable view of a completed check. Never interpret paths in reports as commands. */
record MigrationReport(String project, int batchMaxFiles, List<Batch> batches, List<String> diagnostics) {
	record Batch(String id, String receipt, List<String> files, List<String> prerequisites,
			List<String> dependencies, boolean oversized) {
		Batch {
			files= List.copyOf(files);
			prerequisites= List.copyOf(prerequisites);
			dependencies= List.copyOf(dependencies);
		}
	}

	private record Input(String tool, String schemaVersion, String project, String mode, Integer errorCount,
			List<String> errors, int batchMaxFiles, List<Batch> batches,
			List<String> refactoringStatus, List<Plan> planningDiagnostics) {}
	private record Plan(List<Candidate> candidates, Plan planner, List<Gap> gaps) {
		void describe(List<String> notes) {
			if (planner != null && planner.candidates != null) {
				planner.candidates.forEach(c -> notes.add(c.describe()));
			}
			if (candidates != null) {
				candidates.forEach(c -> notes.add(c.describe()));
			}
			if (gaps != null) {
				for (Gap gap : gaps) {
					notes.add(gap.type + " [" + gap.reasonCode + "] " + gap.explanation + " " + gap.remediation); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				}
			}
		}
	}
	private record Gap(String type, String reasonCode, String explanation, String remediation) {}
	private record Candidate(String candidateId, String reasonCode, String message) {
		String describe() {
			String advice= switch (reasonCode) {
				case "PARAMETERIZED_HIERARCHY_OUTSIDE_SCOPE", "EXTERNAL_RESOURCE_FIXTURE_OUT_OF_SCOPE" -> //$NON-NLS-1$ //$NON-NLS-2$
					" Include the editable base class, fixture and all consumers in one check."; //$NON-NLS-1$
				case "PARAMETERIZED_RUNTIME_VERIFICATION_REQUIRED" -> //$NON-NLS-1$
					" Run the original provider and compare invocation labels and setup events before porting."; //$NON-NLS-1$
				case "PARAMETERIZED_FIELD_INJECTION" -> //$NON-NLS-1$
					" Check the field indices and argument types or port this provider directly."; //$NON-NLS-1$
				default -> ""; //$NON-NLS-1$
			};
			return candidateId + " [" + reasonCode + "] " + message + advice; //$NON-NLS-1$ //$NON-NLS-2$
		}
	}

	static MigrationReport read(Path file) throws IOException {
		if (Files.size(file) > 16L * 1024 * 1024) {
			throw new IOException("Report exceeds the 16 MiB viewer limit."); //$NON-NLS-1$
		}
		try (var reader= Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			var input= new GsonBuilder().setStrictness(Strictness.STRICT).create().fromJson(reader, Input.class);
			if (input == null || !"sandbox-project-cleanup".equals(input.tool) || !"1".equals(input.schemaVersion) //$NON-NLS-1$ //$NON-NLS-2$
					|| !"check".equals(input.mode) || input.project == null || input.project.isBlank() //$NON-NLS-1$
					|| !Integer.valueOf(0).equals(input.errorCount) || input.errors == null || !input.errors.isEmpty()
					|| input.batchMaxFiles < 1 || input.batches == null) {
				throw new IOException("Choose a successful project check with --batch-max-files."); //$NON-NLS-1$
			}
			var ids= new HashSet<String>();
			for (Batch batch : input.batches) {
				if (!ids.add(batch.id) || !batch.id.matches("[0-9a-f]{64}") || !batch.receipt.matches("[0-9a-f]{64}") //$NON-NLS-1$ //$NON-NLS-2$
						|| batch.files.isEmpty() || batch.oversized != (batch.files.size() > input.batchMaxFiles)) {
					throw new IOException("Inconsistent batch identity or size."); //$NON-NLS-1$
				}
			}
			var notes= new ArrayList<>(input.refactoringStatus);
			for (Plan plan : input.planningDiagnostics) {
				plan.describe(notes);
			}
			return new MigrationReport(input.project, input.batchMaxFiles, List.copyOf(input.batches), List.copyOf(notes));
		} catch (JsonParseException | IllegalArgumentException | NullPointerException ex) {
			throw new IOException("Invalid project cleanup report.", ex); //$NON-NLS-1$
		}
	}

	String applyArguments(Batch batch) {
		if (!batches.contains(batch)) {
			throw new IllegalArgumentException("Select a batch from this check."); //$NON-NLS-1$
		}
		return "--mode apply --batch-max-files " + batchMaxFiles + " --batch " + batch.id //$NON-NLS-1$ //$NON-NLS-2$
				+ " --batch-receipt " + batch.receipt; //$NON-NLS-1$
	}
}
