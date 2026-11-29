/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.container.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.junit.jupiter.api.Test;

class BinaryArrayBoundaryAnalyzerTest {
	@Test
	void recognizesTheResolvedIoContractThroughConcreteOverrides() {
		String source= """
				import java.io.*;
				class Sample {
					void copy(InputStream input, ByteArrayInputStream bytes, OutputStream output,
							ByteArrayOutputStream buffer, DataInputStream data, byte[] directRead,
							byte[] overriddenRead, byte[] directWrite, byte[] overriddenWrite,
							byte[] implementedRead) throws IOException {
						input.read(directRead);
						bytes.read(overriddenRead, 0, 1);
						output.write(directWrite);
						buffer.write(overriddenWrite, 0, 1);
						data.readFully(implementedRead);
					}
				}
				""";

		assertEquals(List.of("directRead", "overriddenRead", "directWrite", "overriddenWrite", "implementedRead"), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
				boundaries(source));
	}

	@Test
	void recognizesInheritedImplementationsOnlyOnTheIoReceiver() {
		String source= """
				import java.io.DataInput;
				class Base {
					public void readFully(byte[] values) {}
				}
				abstract class Sample extends Base implements DataInput {
					void copy(Base ordinary, Sample input, byte[] unrelated, byte[] explicit, byte[] implicit) {
						ordinary.readFully(unrelated);
						input.readFully(explicit);
						readFully(implicit);
					}
				}
				""";

		assertEquals(List.of("explicit", "implicit"), boundaries(source)); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	void resolvesTheLexicalReceiverOfAnUnqualifiedCall() {
		String source= """
				import java.io.DataInput;
				class Base {
					public void readFully(byte[] values) {}
				}
				abstract class Sample extends Base implements DataInput {
					class Nested {
						void copy(byte[] outer) { readFully(outer); }
					}
					void nestedScopes(byte[] local, byte[] anonymous) {
						class Local {
							void copy() { readFully(local); }
						}
						new Local().copy();
						new Runnable() {
							public void run() { readFully(anonymous); }
						}.run();
					}
					class Unrelated extends Base {
						void copy(byte[] inner) { readFully(inner); }
					}
					class Lookalike {
						void readFully(byte[] values) {}
						void copy(byte[] own) { readFully(own); }
					}
				}
				""";

		assertEquals(List.of("outer", "local", "anonymous"), boundaries(source)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	void excludesUnrelatedOverloadsAndLookalikeMethods() {
		String source= """
				import java.io.*;
				class Sample extends ByteArrayOutputStream {
					void write(byte[] values, long offset, int length) {}
					void read(byte[] values) {}
					void copy(byte[] buffer) {
						write(buffer, 0L, 1);
						read(buffer);
						new Object() { void write(byte[] values) {} }.write(buffer);
					}
				}
				""";

		assertEquals(List.of(), boundaries(source));
	}

	private static List<String> boundaries(String source) {
		ASTParser parser= ASTParser.newParser(AST.getJLSLatest());
		parser.setSource(source.toCharArray());
		parser.setUnitName("Sample.java"); //$NON-NLS-1$
		parser.setResolveBindings(true);
		parser.setEnvironment(null, null, null, true);
		var options= JavaCore.getOptions();
		JavaCore.setComplianceOptions(JavaCore.VERSION_25, options);
		parser.setCompilerOptions(options);
		var root= (CompilationUnit) parser.createAST(null);
		assertEquals(List.of(), List.of(root.getProblems()));
		return BinaryArrayBoundaryAnalyzer.analyze(root, () -> { }).stream()
				.map(BinaryArrayBoundaryAnalyzer.Boundary::candidate).toList();
	}
}
