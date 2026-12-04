/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.ui.tests.quickfix;

import org.eclipse.jdt.core.ICompilationUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.sandbox.jdt.internal.corext.fix2.MYCleanUpConstants;
import org.sandbox.jdt.ui.tests.quickfix.rules.AbstractEclipseJava;
import org.sandbox.jdt.ui.tests.quickfix.rules.EclipseJava22;

/** Exercises the registered cleanup, including its real rewrite and import changes. */
class CharsetForNameCleanupTest {
	@RegisterExtension
	AbstractEclipseJava context = new EclipseJava22();

	@Test
	void replacesMethodCallWithFieldAndKeepsNeededCharsetImport() throws Exception {
		check("""
				package test1;
				import java.nio.charset.Charset;
				public class Example {
					public Charset charset() { return Charset.forName("UTF-8"); }
				}
				""", """
				package test1;
				import java.nio.charset.Charset;
				import java.nio.charset.StandardCharsets;
				public class Example {
					public Charset charset() { return StandardCharsets.UTF_8; }
				}
				""");
	}

	@Test
	void removesCharsetImportWhenItsLastUsesAreReplaced() throws Exception {
		check("""
				package test1;
				import java.nio.ByteBuffer;
				import java.nio.charset.Charset;
				public class Example {
					public ByteBuffer first(String text) { return Charset.forName("UTF-8").encode(text); }
					public ByteBuffer second(String text) { return Charset.forName("UTF-8").encode(text); }
				}
				""", """
				package test1;
				import java.nio.ByteBuffer;
				import java.nio.charset.StandardCharsets;
				public class Example {
					public ByteBuffer first(String text) { return StandardCharsets.UTF_8.encode(text); }
					public ByteBuffer second(String text) { return StandardCharsets.UTF_8.encode(text); }
				}
				""");
	}

	@Test
	void qualifiesStandardCharsetsWhenAUserTypeHasTheSameName() throws Exception {
		check("""
				package test1;
				import java.nio.charset.Charset;
				public class Example {
					public static class StandardCharsets { }
					public Charset charset() { return Charset.forName("UTF-8"); }
				}
				""", """
				package test1;
				import java.nio.charset.Charset;
				public class Example {
					public static class StandardCharsets { }
					public Charset charset() { return java.nio.charset.StandardCharsets.UTF_8; }
				}
				""");
	}

	@Test
	void qualifiesStandardCharsetsWhenAVariableHasTheSameName() throws Exception {
		String before = """
				package test1;
				import java.nio.charset.Charset;
				public class Example {
					public Charset charset(Object StandardCharsets) {
						System.out.println(StandardCharsets);
						return Charset.forName("UTF-8");
					}
				}
				""";
		check(before, before.replace("Charset.forName(\"UTF-8\")", //$NON-NLS-1$
				"java.nio.charset.StandardCharsets.UTF_8")); //$NON-NLS-1$
	}

	@Test
	void skipsAHiddenPackageRootWhileRewritingTheIndependentSafeCall() throws Exception {
		String before = """
				package test1;
				import java.nio.charset.Charset;
				public class Example {
					public static class StandardCharsets { }
					public Charset charset(Object java) {
						System.out.println(java);
						return Charset.forName("UTF-8");
					}
					public Charset safe() { return Charset.forName("UTF-8"); }
				}
				""";
		check(before, before.replace("safe() { return Charset.forName(\"UTF-8\"); }", //$NON-NLS-1$
				"safe() { return java.nio.charset.StandardCharsets.UTF_8; }")); //$NON-NLS-1$
	}

	private void check(String before, String after) throws Exception {
		var pack = context.getSourceFolder().createPackageFragment("test1", false, null); //$NON-NLS-1$
		var unit = pack.createCompilationUnit("Example.java", before, false, null); //$NON-NLS-1$
		context.enable(MYCleanUpConstants.HINTFILE_CLEANUP);
		context.enable(MYCleanUpConstants.HINTFILE_BUNDLE_ENCODING);
		context.assertRefactoringResultAsExpectedWithFullCompileCheck(
				new ICompilationUnit[] { unit }, new String[] { after }, null);
	}
}
