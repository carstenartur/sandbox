/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.triggerpattern.test.policy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.google.gson.Gson;
import com.google.gson.Strictness;
import com.google.gson.GsonBuilder;

/** Bind the inventory result to one reviewed project-wide cleanup transaction. */
final class BatchEvidence {
	private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
	private record Batch(String id, String receipt, List<String> files, List<String> prerequisites) {}
	private record Plan(String schemaVersion, String tool, String mode, String project, String projectLocation,
			Map<String, String> cleanupOptions, Integer batchMaxFiles, String selectedBatch, List<Batch> batches,
			List<String> changedFiles, Integer filesChanged, Integer errorCount, List<String> errors) {}

	private BatchEvidence() {}

	private static void require(boolean valid, String reason) {
		if (!valid) {
			throw new IllegalArgumentException(reason);
		}
	}

	private static Plan read(Path path, String mode) throws IOException {
		Plan p = JSON.fromJson(Files.readString(path), Plan.class);
		require(p != null && "1".equals(p.schemaVersion) && "sandbox-project-cleanup".equals(p.tool)
				&& mode.equals(p.mode) && p.project != null && !p.project.isBlank()
				&& p.batchMaxFiles != null && p.batchMaxFiles > 0 && p.batches != null
				&& p.selectedBatch != null && p.cleanupOptions != null && p.changedFiles != null
				&& Integer.valueOf(p.changedFiles.size()).equals(p.filesChanged)
				&& Integer.valueOf(0).equals(p.errorCount) && p.errors != null && p.errors.isEmpty(),
				"Invalid or unsuccessful " + mode + " report");
		return p;
	}

	private static Batch find(Plan plan, String id) {
		var matches = plan.batches.stream().filter(b -> b != null && id.equals(b.id)).toList();
		require(matches.size() == 1, "Missing or ambiguous selected batch");
		return matches.getFirst();
	}

	static String verify(Path checkPath, Path applyPath) throws IOException {
		Plan check = read(checkPath, "check");
		Plan apply = read(applyPath, "apply");
		String id = apply.selectedBatch;
		require(id.matches("[a-f0-9]{64}") && (check.selectedBatch.isEmpty() || id.equals(check.selectedBatch))
				&& check.project.equals(apply.project) && Objects.equals(check.projectLocation, apply.projectLocation)
				&& check.batchMaxFiles.equals(apply.batchMaxFiles) && check.cleanupOptions.equals(apply.cleanupOptions),
				"Different projects, profiles or selections");
		Batch selected = find(check, id);
		require(selected.equals(find(apply, id)) && selected.receipt != null && selected.receipt.matches("[a-f0-9]{64}")
				&& selected.files != null && !selected.files.isEmpty() && selected.prerequisites != null,
				"Changed receipt or incomplete file list");
		verifyChanges(check, selected);
		verifyChanges(apply, selected);
		return id;
	}

	private static void verifyChanges(Plan report, Batch selected) {
		// A full CHECK previews all Java edits with project-wide metadata. Only a
		// selected CHECK or APPLY uses this batch's deployment prerequisites.
		boolean exact = !report.selectedBatch.isEmpty();
		List<String> paths = new ArrayList<>(selected.files);
		if (exact) {
			paths.addAll(selected.prerequisites);
		}
		var actual = new HashSet<>(report.changedFiles);
		require(actual.size() == report.filesChanged && actual.stream().noneMatch(p -> p == null || p.isBlank()),
				"Invalid or duplicate file in " + report.mode + " report");
		// PDE deployments report project-relative inputs and workspace-relative output paths.
		for (String path : paths) {
			require(path != null && !path.isBlank()
					&& (actual.remove(path) || actual.remove(report.project + "/" + path)),
					"Missing batch file in " + report.mode + " report: " + path);
		}
		require(!exact || actual.isEmpty(), "Unexpected changes outside the selected batch");
	}
}
