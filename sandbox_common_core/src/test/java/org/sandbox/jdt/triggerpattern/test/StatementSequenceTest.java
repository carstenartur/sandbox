/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *     Carsten Hammer - initial API and implementation
 *******************************************************************************/
package org.sandbox.jdt.triggerpattern.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.junit.jupiter.api.Test;
import org.sandbox.jdt.triggerpattern.api.Match;
import org.sandbox.jdt.triggerpattern.api.Pattern;
import org.sandbox.jdt.triggerpattern.api.PatternIndex;
import org.sandbox.jdt.triggerpattern.api.PatternKind;
import org.sandbox.jdt.triggerpattern.api.TransformationRule;
import org.sandbox.jdt.triggerpattern.api.TriggerPatternEngine;
import org.sandbox.jdt.triggerpattern.internal.FqnAwarePlaceholderAstMatcher;
import org.sandbox.jdt.triggerpattern.internal.PatternParser;

/**
 * Tests for Phase 2: Multi-Statement Pattern Matching with sliding window.
 * 
 * @see PatternKind#STATEMENT_SEQUENCE
 * @see TriggerPatternEngine
 */
public class StatementSequenceTest {
	
	private final TriggerPatternEngine engine = new TriggerPatternEngine();
	
	@Test
	public void testTwoConsecutiveStatements() {
		String code = """
			class Test {
				void m() {
					int x = 1;
					int y = 2;
				}
			}
			""";
		
		CompilationUnit cu = parse(code);
		Pattern pattern = Pattern.of("{ int $a = $v1; int $b = $v2; }", PatternKind.STATEMENT_SEQUENCE);
		
		List<Match> matches = engine.findMatches(cu, pattern);
		
		assertEquals(1, matches.size(), "Should find one two-statement match");
		assertNotNull(matches.get(0).getBinding("$a"));
		assertNotNull(matches.get(0).getBinding("$b"));
	}
	
	@Test
	public void testSequenceWithinLargerBlock() {
		String code = """
			class Test {
				void m() {
					setup();
					int x = 1;
					int y = 2;
					cleanup();
				}
			}
			""";
		
		CompilationUnit cu = parse(code);
		Pattern pattern = Pattern.of("{ int $a = $v1; int $b = $v2; }", PatternKind.STATEMENT_SEQUENCE);
		
		List<Match> matches = engine.findMatches(cu, pattern);
		
		assertEquals(1, matches.size(), "Should find the sequence within a larger block");
	}
	
	@Test
	public void testNoMatchForNonConsecutive() {
		String code = """
			class Test {
				void m() {
					int x = 1;
					other();
					int y = 2;
				}
			}
			""";
		
		CompilationUnit cu = parse(code);
		// Pattern requires two consecutive int declarations
		Pattern pattern = Pattern.of("{ int $a = $v1; int $b = $v2; }", PatternKind.STATEMENT_SEQUENCE);
		
		List<Match> matches = engine.findMatches(cu, pattern);
		
		assertEquals(0, matches.size(), "Should not match non-consecutive statements");
	}
	
	@Test
	public void testMultipleMatchesInSameBlock() {
		String code = """
			class Test {
				void m() {
					int a = 1;
					int b = 2;
					int c = 3;
					int d = 4;
				}
			}
			""";
		
		CompilationUnit cu = parse(code);
		Pattern pattern = Pattern.of("{ int $a = $v1; int $b = $v2; }", PatternKind.STATEMENT_SEQUENCE);
		
		List<Match> matches = engine.findMatches(cu, pattern);
		
		// Window slides: (a,b), (b,c), (c,d) = 3 matches
		assertEquals(3, matches.size(), "Should find three overlapping two-statement matches");
	}
	
	@Test
	public void testMatchSpansCorrectOffsetLength() {
		String code = """
			class Test {
				void m() {
					int x = 1;
					int y = 2;
				}
			}
			""";
		
		CompilationUnit cu = parse(code);
		Pattern pattern = Pattern.of("{ int $a = $v1; int $b = $v2; }", PatternKind.STATEMENT_SEQUENCE);
		
		List<Match> matches = engine.findMatches(cu, pattern);
		
		assertEquals(1, matches.size());
		Match match = matches.get(0);
		assertTrue(match.getLength() > 0, "Match length should span both statements");
		assertTrue(match.getOffset() >= 0, "Match offset should be valid");
	}
	
	@Test
	public void testSequenceInMultipleMethods() {
		String code = """
			class Test {
				void m1() {
					int x = 1;
					int y = 2;
				}
				void m2() {
					int a = 3;
					int b = 4;
				}
			}
			""";
		
		CompilationUnit cu = parse(code);
		Pattern pattern = Pattern.of("{ int $a = $v1; int $b = $v2; }", PatternKind.STATEMENT_SEQUENCE);
		
		List<Match> matches = engine.findMatches(cu, pattern);
		
		assertEquals(2, matches.size(), "Should find matches in both methods");
	}
	
	@Test
	public void testCombinationWithVariadicPlaceholders() {
		String code = """
			class Test {
				int method1() {
					a();
					b();
					return 1;
				}
			}
			""";
		
		CompilationUnit cu = parse(code);
		// Use BLOCK pattern kind with variadic placeholder for statements before return
		Pattern pattern = Pattern.of("{ $before$; return $x; }", PatternKind.BLOCK);
		
		List<Match> matches = engine.findMatches(cu, pattern);
		
		assertEquals(1, matches.size(), "Should match block with variadic before return");
	}
	
	@Test
	void clearingMatcherStateLeavesEarlierDiagnosticsAndBindingsIndependent() {
		var parser = new PatternParser();
		var pattern = parser.parse(Pattern.of("new java.io.File($path)", PatternKind.CONSTRUCTOR)); //$NON-NLS-1$
		var source = parser.parse(Pattern.of("new java.io.File(\"old\")", PatternKind.CONSTRUCTOR)); //$NON-NLS-1$
		var matcher = new FqnAwarePlaceholderAstMatcher();

		assertTrue(pattern.subtreeMatch(matcher, source));
		var requirements = matcher.getUnknownSemanticRequirements();
		var bindings = matcher.getBindings();
		matcher.clearBindings();
		assertTrue(matcher.getBindings().isEmpty());
		assertTrue(matcher.getUnknownSemanticRequirements().isEmpty());
		assertFalse(requirements.isEmpty());
		assertTrue(bindings.containsKey("$path")); //$NON-NLS-1$
	}

	@Test
	void batchWindowsKeepOnlyTheirOwnBindingsAndDiagnostics() {
		var cu = parse("class T { void m() { new java.io.File(s); f(a); f(b); f(b); f(c); f(c); } }"); //$NON-NLS-1$
		var unresolved = TransformationRule.of(Pattern.of("{ new java.io.File($p); }", PatternKind.STATEMENT_SEQUENCE), List.of()); //$NON-NLS-1$
		var repeated = TransformationRule.of(Pattern.of("{ f($x); f($x); }", PatternKind.STATEMENT_SEQUENCE), List.of()); //$NON-NLS-1$
		var matches = new PatternIndex(List.of(unresolved, repeated)).findAllMatches(cu);

		assertFalse(matches.get(unresolved).getFirst().getUnknownSemanticRequirements().isEmpty());
		var pairs = matches.get(repeated);
		assertEquals(List.of("b", "c"), pairs.stream().map(match -> match.getBinding("$x").toString()).toList()); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertTrue(pairs.stream().allMatch(match -> match.getUnknownSemanticRequirements().isEmpty()));
	}

	// --- Helper methods ---
	
	private CompilationUnit parse(String code) {
		ASTParser astParser = ASTParser.newParser(AST.getJLSLatest());
		astParser.setSource(code.toCharArray());
		astParser.setKind(ASTParser.K_COMPILATION_UNIT);
		return (CompilationUnit) astParser.createAST(null);
	}
}
