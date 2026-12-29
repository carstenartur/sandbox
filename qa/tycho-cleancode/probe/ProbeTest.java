// SPDX-License-Identifier: EPL-2.0
package org.eclipse.tycho.cleancode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.equinox.app.IApplication;
import org.eclipse.equinox.app.IApplicationContext;
import org.eclipse.swt.widgets.Display;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.engine.JupiterTestEngine;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.core.LauncherConfig;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

/** Lives alongside the package-private constructor of Tycho's real cleanup task. */
public final class ProbeTest implements IApplication {
	@Override
	public Object start(IApplicationContext context) {
		Display display = new Display();
		try {
			var listener = new SummaryGeneratingListener();
			var launcher = LauncherFactory.create(LauncherConfig.builder().enableTestEngineAutoRegistration(false)
					.addTestEngines(new JupiterTestEngine()).build());
			launcher.execute(LauncherDiscoveryRequestBuilder.request().selectors(DiscoverySelectors.selectClass(ProbeTest.class))
					.build(), listener);
			var summary = listener.getSummary();
			summary.getFailures().forEach(f -> f.getException().printStackTrace());
			return summary.getTestsSucceededCount() == 1 && summary.getTotalFailureCount() == 0 ? EXIT_OK : Integer.valueOf(1);
		} finally {
			display.dispose();
		}
	}

	@Override
	public void stop() {
		// Synchronous application.
	}

	@Test
	void encodingThroughTycho() throws Exception {
		var workspace = ResourcesPlugin.getWorkspace().getRoot();
		// Tycho clears workspace registrations before importing its project.
		assertEquals(0, workspace.getProjects().length, "This test requires a fresh workspace");
		Path project = Files.createDirectory(workspace.getLocation().toFile().toPath().resolveSibling("sample"));
		Files.writeString(project.resolve(".project"), """
				<projectDescription><name>sample</name><projects/><buildSpec><buildCommand>
				<name>org.eclipse.jdt.core.javabuilder</name><arguments/></buildCommand></buildSpec>
				<natures><nature>org.eclipse.jdt.core.javanature</nature></natures></projectDescription>
				""");
		String api = System.getProperty("probe.api");
		String jre = api == null ? "kind=\"con\" path=\"org.eclipse.jdt.launching.JRE_CONTAINER\""
				: "kind=\"lib\" path=\"" + api.replace("&", "&amp;").replace("\"", "&quot;") + "\"";
		Files.writeString(project.resolve(".classpath"), "<classpath><classpathentry kind=\"src\" path=\"src\"/>"
				+ "<classpathentry " + jre + "/><classpathentry kind=\"output\" path=\"bin\"/></classpath>");
		Files.writeString(Files.createDirectory(project.resolve(".settings")).resolve("org.eclipse.jdt.core.prefs"), """
				eclipse.preferences.version=1
				org.eclipse.jdt.core.compiler.compliance=21
				org.eclipse.jdt.core.compiler.source=21
				org.eclipse.jdt.core.compiler.codegen.targetPlatform=21
				""");
		Path source = Files.createDirectory(project.resolve("src")).resolve("Sample.java");
		String previous = System.getProperty("probe.previous");
		if (previous == null) {
			Files.writeString(source, """
					class Sample {
					    byte[] encode(String text) throws java.io.UnsupportedEncodingException {
					        return text.getBytes("UTF-8");
					    }
					}
					""");
		} else {
			Files.copy(Path.of(previous), source);
		}
		Files.copy(source, project.resolve("before.txt"));
		var profile = Map.of("cleanup.explicit_encoding", "true", "cleanup.explicit_encoding_keep_behavior", "true",
				"cleanup.explicit_encoding_insert_utf8", "false", "cleanup.explicit_encoding_aggregate_to_utf8", "false");
		var result = new CleanUp(project, true, profile, false, List.of()).call();
		var errors = result.markers().filter(m -> m.getAttribute(IMarker.SEVERITY, -1) == IMarker.SEVERITY_ERROR).toList();
		assertTrue(errors.isEmpty(), errors::toString);
		String text = Files.readString(source);
		System.out.println(text);
		assertTrue(text.contains("text.getBytes(StandardCharsets.UTF_8)"));
		assertFalse(text.contains("UnsupportedEncodingException"));
		if (previous != null) {
			assertEquals(-1L, Files.mismatch(Path.of(previous), source));
		}
		System.out.println(previous == null ? "PASS: Tycho applied Sandbox encoding" : "PASS: second pass byte-identical");
	}
}
