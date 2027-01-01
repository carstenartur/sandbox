/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.triggerpattern.test.policy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.sandbox.jdt.triggerpattern.test.policy.JUnitXmlInventoryComparator.Mapping;

import com.google.gson.JsonParseException;

/** Compares two independently collected sets of JUnit XML reports. */
public final class MigrationVerifier {
	private static final String USAGE = "--baseline DIR --migrated DIR [--mapping FILE] [--check PLAN --apply RESULT] --output FILE.json";
	private static final Set<String> FLAGS = Set.of("--baseline", "--migrated", "--mapping", "--output", "--check", "--apply");

	private MigrationVerifier() {
	}

	// Distinct directories can still share XML through symbolic or hard links.
	private static void checkReports(Path before, Path after) throws IOException {
		Set<Object> keys = new HashSet<>();
		List<Path> unkeyed = new ArrayList<>();
		for (Path directory : List.of(before, after)) {
			try (var files = Files.walk(directory)) {
				for (Path report : files.filter(path -> path.toString().endsWith(".xml"))
						.filter(Files::isRegularFile).toList()) {
					Object key = Files.readAttributes(report, BasicFileAttributes.class).fileKey();
					boolean fresh = key == null ? addUnkeyed(unkeyed, report) : keys.add(key);
						if (!fresh) {
						throw new IllegalArgumentException("Reused XML report " + report);
					}
				}
			}
		}
	}

	private static boolean addUnkeyed(List<Path> reports, Path report) throws IOException {
		for (Path previous : reports) {
			if (Files.isSameFile(previous, report)) {
				return false;
			}
		}
		return reports.add(report);
	}

	private static void checkDestination(Path destination, Map<String, Path> options) throws IOException {
		for (String key : Set.of("--check", "--apply", "--mapping")) {
			Path input = options.get(key);
			if (input != null && (destination.toAbsolutePath().normalize().equals(input.toAbsolutePath().normalize())
					|| Files.exists(destination) && Files.isSameFile(destination, input))) {
				throw new IllegalArgumentException("Report destination overlaps " + key + ": " + destination);
			}
		}
	}

	public static void main(String[] args) {
		if (args.length == 1 && "--help".equals(args[0])) {
			System.out.println(USAGE);
			return;
		}
		System.exit(run(args, System.getenv("GITHUB_STEP_SUMMARY")));
	}

	static int run(String[] args, String stepSummary) {
		try {
			Map<String, Path> options = new HashMap<>();
			for (int i = 0; i < args.length; i += 2) {
				if (!FLAGS.contains(args[i]) || i + 1 == args.length
						|| options.put(args[i], Path.of(args[i + 1])) != null) {
					throw new IllegalArgumentException(USAGE);
				}
			}
			if (!options.keySet().containsAll(Set.of("--baseline", "--migrated", "--output"))) {
				throw new IllegalArgumentException(USAGE);
			}
			Path before = options.get("--baseline").toRealPath();
			Path after = options.get("--migrated").toRealPath();
			if (before.startsWith(after) || after.startsWith(before)) {
				throw new IllegalArgumentException("Report directories must be disjoint");
			}
			checkReports(before, after);
			Path output = options.get("--output");
			if (output.getFileName() == null || !output.getFileName().toString().endsWith(".json")) {
				throw new IllegalArgumentException("Use a separate .json output file");
			}
			String name = output.getFileName().toString();
			Path markdown = output.resolveSibling(name.substring(0, name.length() - 5) + ".md");
			checkDestination(output, options);
			checkDestination(markdown, options);
			if (stepSummary != null && !stepSummary.isBlank()) {
				checkDestination(Path.of(stepSummary), options);
			}
			if (options.containsKey("--check") != options.containsKey("--apply")) {
				throw new IllegalArgumentException("Supply both --check and --apply");
			}
			String batch = options.containsKey("--check")
					? BatchEvidence.verify(options.get("--check"), options.get("--apply")) : null;
			var mapping = options.containsKey("--mapping")
					? JUnitXmlInventoryComparator.readMapping(options.get("--mapping")) : Mapping.empty();
			var result = JUnitXmlInventoryComparator.compare(before, after, mapping);
			result.write(output);
			String report = result.markdown();
			if (batch != null) {
				var json = com.google.gson.JsonParser.parseString(Files.readString(output)).getAsJsonObject();
				json.addProperty("verifiedBatch", batch);
				Files.writeString(output, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(json));
				report += "\nReviewed batch `" + batch + "`\n";
			}
			Files.writeString(markdown, report, StandardCharsets.UTF_8);
			if (stepSummary != null && !stepSummary.isBlank()) {
				Files.writeString(Path.of(stepSummary), report, StandardCharsets.UTF_8,
						StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			}
			System.out.print(report);
			return result.passed() ? 0 : 1;
		} catch (IOException | IllegalArgumentException | JsonParseException invalid) {
			System.err.println("Cannot compare migration reports. " + invalid.getMessage());
			return 2;
		}
	}
}
