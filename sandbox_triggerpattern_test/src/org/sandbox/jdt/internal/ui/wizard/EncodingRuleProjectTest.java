/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer and others.
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.internal.ui.wizard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.sandbox.jdt.ui.tests.quickfix.rules.CompilerDiagnosticAssertions.capture;
import static org.sandbox.jdt.ui.tests.quickfix.rules.CompilerDiagnosticAssertions.performAndCheck;

import java.util.Set;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jdt.core.refactoring.CompilationUnitChange;
import org.eclipse.ltk.core.refactoring.CompositeChange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.sandbox.jdt.triggerpattern.internal.ChangeVariableGeneralizer;
import org.sandbox.jdt.triggerpattern.internal.RuleAuthoringDocument;
import org.sandbox.jdt.triggerpattern.internal.RuleAuthoringDocument.ChangeExample;
import org.sandbox.jdt.ui.tests.quickfix.rules.EclipseJava22;

class EncodingRuleProjectTest {
	@RegisterExtension
	EclipseJava22 context = new EclipseJava22();

	@Test
	void generalizesAnEditorChangeAndAppliesItAcrossTwoFiles() throws Exception {
		var pack = context.getSourceFolder().createPackageFragment("example", false, null);
		String exportSource = encoder("Export", "text");
		String labelSource = encoder("Label", "label");
		String otherSource = """
				package example;
				class Other {
				    byte[] latin(String text) throws java.io.UnsupportedEncodingException {
				        return text.getBytes("ISO-8859-1");
				    }
				    byte[] custom(Device device) { return device.getBytes("UTF-8"); }
				    static class Device {
				        byte[] getBytes(String name) { return new byte[] { 42 }; }
				        byte[] getBytes(java.nio.charset.Charset charset) { return new byte[] { 99 }; }
				    }
				}
				""";
		var export = pack.createCompilationUnit("Export.java", exportSource, false, null);
		var label = pack.createCompilationUnit("Label.java", labelSource, false, null);
		var other = pack.createCompilationUnit("Other.java", otherSource, false, null);

		String before = "text.getBytes(\"UTF-8\")";
		String after = "text.getBytes(java.nio.charset.StandardCharsets.UTF_8)";
		var edit = RuleAuthoringDocument.changedLines(export.getSource(), exportSource.replace(before, after)).orElseThrow();
		assertEquals("return " + before + ";", edit.before().strip());
		assertEquals("return " + after + ";", edit.after().strip());

		// In the wizard, narrow the changed return statement to the call and select its receiver.
		var example = ChangeVariableGeneralizer.generalize(new ChangeExample(before, after), Set.of("text"));
		var rule = RuleAuthoringDocument.fromChange(example.before(), example.after(), "$text instanceof java.lang.String && sourceVersionGE(7)");
		var refactoring = new ProjectRuleRefactoring(context.getJavaProject(), rule.content());
		var status = refactoring.checkFinalConditions(null);
		assertFalse(status.hasError(), status::toString);
		var change = (CompositeChange) refactoring.createChange(null);
		assertEquals(2, change.getChildren().length);
		for (var child : change.getChildren()) {
			var file = (CompilationUnitChange) child;
			String receiver = file.getCompilationUnit().equals(export) ? "text" : "label";
			assertTrue(file.getPreviewContent(null).contains(receiver + ".getBytes(StandardCharsets.UTF_8)"));
		}
		assertEquals(exportSource, export.getSource());
		assertEquals(labelSource, label.getSource());
		var monitor = new NullProgressMonitor();
		var originalDiagnostics = capture(export, label, other);
		change.initializeValidationData(monitor);
		var undo = performAndCheck(change, monitor, export, label, other);
		assertTrue(export.getSource().contains("text.getBytes(StandardCharsets.UTF_8)"));
		assertTrue(label.getSource().contains("label.getBytes(StandardCharsets.UTF_8)"));
		assertEquals(otherSource, other.getSource());
		var second = new ProjectRuleRefactoring(context.getJavaProject(), rule.content());
		assertFalse(second.checkFinalConditions(null).hasError());
		assertEquals(0, ((CompositeChange) second.createChange(null)).getChildren().length);
		undo.initializeValidationData(monitor);
		undo.perform(monitor);
		originalDiagnostics.assertRestored();
		assertEquals(exportSource, export.getSource());
		assertEquals(labelSource, label.getSource());
		assertEquals(otherSource, other.getSource());
	}

	private static String encoder(String type, String receiver) {
		return """
				package example;
				public class %s {
				    public static byte[] encode(String %s) throws java.io.UnsupportedEncodingException {
				        return %s.getBytes("UTF-8");
				    }
				}
				""".formatted(type, receiver, receiver);
	}
}
