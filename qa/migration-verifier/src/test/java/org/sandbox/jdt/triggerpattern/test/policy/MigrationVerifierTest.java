/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.triggerpattern.test.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MigrationVerifierTest {
	@TempDir Path temp;

	private Path reports(String phase, String... names) throws IOException {
		Path dir = Files.createDirectory(temp.resolve(phase));
		StringBuilder xml = new StringBuilder("<testsuite>");
		for (String name : names) {
			xml.append("<testcase classname='Money' name='").append(name).append("'/>");
		}
		Files.writeString(dir.resolve("TEST.xml"), xml.append("</testsuite>"));
		return dir;
	}

	private int compare(Path before, Path after) {
		return MigrationVerifier.run(new String[] { "--baseline", before.toString(), "--migrated", after.toString(),
				"--output", temp.resolve("result.json").toString() }, temp.resolve("job.md").toString());
	}

	@Test void lossAndDuplicationAreVisibleEvenWhenTotalsMatch() throws IOException {
		assertEquals(1, compare(reports("before", "usd", "eur"), reports("after", "eur", "eur")));
		assertTrue(Files.readString(temp.resolve("result.json")).contains("Money#usd"));
		assertTrue(Files.readString(temp.resolve("result.md")).contains("Money#eur"));
		assertEquals(Files.readString(temp.resolve("result.md")), Files.readString(temp.resolve("job.md")));
	}

	@Test void comparisonsNeedSeparateEvidence() throws IOException {
		Path before = reports("before", "eur");
		assertEquals(2, compare(before, before));
		assertEquals(0, compare(before, reports("after", "eur")));
		assertEquals(2, MigrationVerifier.run(new String[] { "--unknown" }, null));
	}

	@Test void losingOneRepeatedInvocationFails() throws IOException {
		assertEquals(1, compare(reports("before", "eur", "eur"), reports("after", "eur")));
	}

	@Test void filesystemRootIsNotAnOutputFile() throws IOException {
		assertEquals(2, MigrationVerifier.run(new String[] { "--baseline", reports("before", "eur").toString(),
				"--migrated", reports("after", "eur").toString(), "--output", temp.toAbsolutePath().getRoot().toString() }, null));
	}

	@Test void fileAliasesCannotReplaceTheMapping() throws IOException {
		String mapping = "{\"renames\":{},\"allowedMissing\":[],\"allowedAdded\":[]}";
		Path rules = Files.writeString(temp.resolve("mapping.json"), mapping);
		Path linked = Files.createLink(temp.resolve("alias.json"), rules);
		String[] args = { "--baseline", reports("before", "eur").toString(), "--migrated", reports("after", "eur").toString(),
				"--mapping", rules.toString(), "--output", temp.resolve("result.json").toString() };
		assertEquals(2, MigrationVerifier.run(args, linked.toString()));
		args[args.length - 1] = linked.toString();
		assertEquals(2, MigrationVerifier.run(args, null));
		assertEquals(mapping, Files.readString(rules));
	}

	@Test void linkedReportsAreNotIndependentRuns() throws IOException {
		Path before = reports("before", "eur");
		Path after = Files.createDirectory(temp.resolve("after"));
		Files.createLink(after.resolve("renamed.xml"), before.resolve("TEST.xml"));
		assertEquals(2, compare(before, after));
	}

	@Test void inheritedInvocationsNeedAnExactRenameForEachConcreteClass() throws IOException {
		Path before = reports("before", "price[0]", "price[1]");
		Path after = reports("after", "price[0]", "price[1]");
		for (Path directory : java.util.List.of(before, after)) {
			String invocation = directory.equals(before) ? "price[0]" : "total[0]";
			Files.writeString(directory.resolve("subclass.xml"),
					"<testsuite><testcase classname='Cash' name='" + invocation + "'/></testsuite>");
		}
		assertEquals(1, compare(before, after));
		Path mapping = Files.writeString(temp.resolve("map.json"), """
				{"renames":{"Cash#price[0]":"Cash#total[0]"},"allowedMissing":[],"allowedAdded":[]}
				""");
		assertEquals(0, MigrationVerifier.run(new String[] { "--baseline", before.toString(),
				"--migrated", after.toString(), "--mapping", mapping.toString(),
				"--output", temp.resolve("result.json").toString() }, null));
	}
}
