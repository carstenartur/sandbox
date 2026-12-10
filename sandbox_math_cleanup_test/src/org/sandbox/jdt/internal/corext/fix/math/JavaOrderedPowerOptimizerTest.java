/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JavaOrderedPowerOptimizerTest {
    @TempDir Path directory;
    static String source() {
        return """
            import java.math.BigInteger;
            public final class Calculation {
              private int value;
              public static final Calculation ONE=new Calculation(1);
              static final StringBuilder trace=new StringBuilder();
              static int calls, failAt;
              Calculation(int value){this.value=value;}
              public Calculation combine(Calculation other){
                trace.append('M'); if(++calls==failAt)throw new IllegalStateException("multiply");
                value=value*17-other.value; return this;
              }
              public Calculation squared(){
                trace.append('S'); if(++calls==failAt)throw new IllegalStateException("square");
                value=value+31; return this;
              }
              public Calculation raise(BigInteger n){
                if(n.signum()<0){throw new IllegalArgumentException("negative");}
                Calculation r=ONE; Calculation b=this;
                for(int i=0;i<n.bitLength();++i){if(n.testBit(i)){r=r.combine(b);}b=b.squared();}
                return r;
              }
              public Calculation fixed(){BigInteger e=BigInteger.ONE.shiftLeft(16).add(BigInteger.ONE);return raise(e);}
              public static String run(BigInteger n,int stop,boolean alias){
                calls=0;failAt=stop;trace.setLength(0);ONE.value=1;
                Calculation x=alias?ONE:new Calculation(7);String kind;
                try{Calculation result=x.raise(n);kind="ok:"+(result==ONE)+":"+result.value;}
                catch(RuntimeException failure){kind=failure.getClass().getName()+":"+failure.getMessage();}
                return kind+":"+trace+":"+x.value+":"+ONE.value;
              }
            }
            """;
    }
    private JavaImmutableValueTest fixture() { var fixture = new JavaImmutableValueTest(); fixture.directory = directory; return fixture; }
    private MathematicalAnalysis.Analysis analyze(String source) throws Exception {
        var fixture = fixture();
        return MathematicalAnalysis.analyze(fixture.parse(source), source, JavaValueAlgebraProofTest.options(), null, -1, 0, fixture.environment());
    }
    @Test void actualApplyUndoPreservesMutatingNonassociativeAliasesAndEveryThrowPosition() throws Exception {
        String source = source(); var analysis = analyze(source);
        assertEquals(1, analysis.evidence().stream().filter(JavaOrderedPowerOptimizer::isRegion).count(), analysis.diagnostics().toString());
        String generated = fixture().apply(source, analysis);
        assertTrue(generated.contains("Mathematics ordered power"));
        assertEquals(execute(source), execute(generated));
        assertFalse(analyze(generated).evidence().stream().anyMatch(JavaOrderedPowerOptimizer::isRegion));
    }
    @Test void arbitraryRenamingKeepsTheSameAdmission() throws Exception {
        String source = source().replace("combine", "alpha").replace("squared", "beta").replace("raise", "gamma")
            .replace("ONE", "IDENTITY").replace("BigInteger.IDENTITY", "BigInteger.ONE");
        var analysis = analyze(source);
        assertTrue(analysis.evidence().stream().anyMatch(JavaOrderedPowerOptimizer::isRegion), analysis.diagnostics().toString());
        assertEquals(execute(source), execute(fixture().apply(source, analysis)));
    }
    @Test void largeExpansionsRequireExplicitCandidatePreparation() throws Exception {
        String source = source().replace("BigInteger.ONE.shiftLeft(16).add(BigInteger.ONE)", "new BigInteger(\"55555555\",16)");
        var automatic = analyze(source);
        assertFalse(automatic.evidence().stream().anyMatch(JavaOrderedPowerOptimizer::isRegion));
        assertTrue(automatic.diagnostics().stream().anyMatch(diagnostic -> diagnostic.code().equals("ORDERED_POWER_EXPANSION_LIMIT")));
        var fixture = fixture();
        var proposal = MathematicalAnalysis.prepareOrderedPowerCandidates(fixture.parse(source), source,
            JavaValueAlgebraProofTest.options(), null, fixture.environment());
        assertTrue(proposal.evidence().stream().anyMatch(JavaOrderedPowerOptimizer::isRegion));
        assertEquals(execute(source), execute(fixture.apply(source, proposal)));
    }
    @Test void mutatedControlOrOperandOrderIsRejected() throws Exception {
        for (String source : List.of(source().replace("i<n.bitLength()", "i<=n.bitLength()"),
                source().replace("r=r.combine(b)", "r=b.combine(r)"), source().replace("b=b.squared()", "b=r.squared()"),
                source().replace("i=0;i<n.bitLength()", "i=1;i<n.bitLength()"),
                source().replace("b=b.squared();", "trace.append('X');b=b.squared();")))
            assertFalse(analyze(source).evidence().stream().anyMatch(JavaOrderedPowerOptimizer::isRegion));
    }
    @Test void combinedReplayRejectsChangedCallsCountsGuardsAndFallbackDespiteReboundText() throws Exception {
        String source = source(); var originalAst = fixture().parse(source); var options = JavaValueAlgebraProofTest.options();
        var analysis = MathematicalAnalysis.analyze(originalAst, source, options, null, -1, 0, fixture().environment());
        var region = analysis.evidence().stream().filter(JavaOrderedPowerOptimizer::isRegion).findFirst().orElseThrow();
        String generated = fixture().apply(source, analysis);
        for (String changed : List.of(generated.replaceFirst("r = r.combine\\(b\\)", "r = b.combine(r)"),
                generated.replaceFirst("i < 15", "i < 14"), generated.replaceFirst("n != null", "true"),
                generated.replace("return r;", "return b;"))) {
            assertNotEquals(generated, changed);
            int delta = changed.length() - generated.length();
            String rewritten = changed.substring(region.offset(), region.offset() + region.replacement().length() + delta);
            var rebound = new MathematicalAnalysis.VerifiedRegion(region.offset(), region.length(), region.proof(), null,
                region.original(), rewritten, null, null);
            var after = fixture().parse(changed);
            try (var _ = JavaSourceContext.open(originalAst, source, fixture().environment(), null, options)) {
                assertThrows(IllegalArgumentException.class, () -> JavaOrderedPowerOptimizer.verifyCombined(originalAst, after,
                    changed, rebound, List.of(), options, new JavaValueSourceSummary.Work(options.workBudget(), options, () -> false)));
            }
        }
    }
    @Test void defaultModeAndSelectionKeepTheOriginalLoop() throws Exception {
        String source = source(); var fixture = fixture(); var ast = fixture.parse(source);
        var defaultMode = new MathCleanUpOptions(true, java.util.Set.of(de.regelsuche.sdk.optimization.NumericKind.BIG_INTEGER),
            de.regelsuche.sdk.optimization.SafetyProfile.PRESERVE_JAVA, de.regelsuche.sdk.optimization.OptimizationGoal.LOWER_ESTIMATED_RUNTIME,
            100_000, 10_000, false, 17, List.of());
        assertFalse(MathematicalAnalysis.analyze(ast, source, defaultMode, null, -1, 0, fixture.environment())
            .evidence().stream().anyMatch(JavaOrderedPowerOptimizer::isRegion));
        assertFalse(MathematicalAnalysis.analyze(ast, source, JavaValueAlgebraProofTest.options(), null, source.indexOf("public static String run"),
            20, fixture.environment()).evidence().stream().anyMatch(JavaOrderedPowerOptimizer::isRegion));
    }
    private List<String> execute(String source) throws Exception {
        Path root = Files.createTempDirectory(directory, "execution"); Path input = root.resolve("Calculation.java"); Files.writeString(input, source);
        assertEquals(0, javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "17", "-d", root.toString(), input.toString()));
        try (var loader = new URLClassLoader(new java.net.URL[]{root.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            var run = loader.loadClass("Calculation").getMethod("run", BigInteger.class, int.class, boolean.class);
            var results = new ArrayList<String>();
            var exponents = new ArrayList<BigInteger>(List.of(BigInteger.ZERO, BigInteger.ONE, BigInteger.valueOf(-1),
                BigInteger.valueOf(65536), BigInteger.valueOf(65537), new BigInteger("55555555", 16), new BigInteger("65537") {
                    private static final long serialVersionUID = 1L;
                    @Override public int bitLength() { return 3; }
                }));
            exponents.add(null);
            for (BigInteger exponent : exponents) for (boolean alias : new boolean[]{false, true}) for (int stop = 0; stop <= 20; stop++)
                results.add((String)run.invoke(null, exponent, stop, alias));
            return results;
        }
    }
}
