/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import javax.tools.ToolProvider;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.internal.corext.fix.math.JavaScalarAccumulator;
import org.sandbox.jdt.triggerpattern.test.policy.PinnedGitRepository;
import de.regelsuche.sdk.optimization.OptimizationBudget;

@EnabledIfSystemProperty(named = "sandbox.math.bc.current.checkout", matches = ".+")
class MlCurrentAccumulatorTest {
    private static final String COMMIT = "156bb51e412b7a2d087282b0fd53c2122a2653ef";
    private static final String REMOTE = "https://github.com/bcgit/bc-java.git";
    private static final OptimizationBudget BUDGET = new OptimizationBudget(5_000_000, 40_000, 8, 60_000);
    @TempDir Path temporary;

    @Test void conditionallyTransformsCurrentMlKemAndMlDsaWithIndependentWrappingOracles() throws Exception {
        Path mirror = Path.of(System.getProperty("sandbox.math.bc.current.checkout"));
        try (var git = Git.open(mirror.toFile())) {
            assertEquals(REMOTE, git.getRepository().getConfig().getString("remote", "origin", "url"));
            assertEquals(COMMIT, git.getRepository().resolve("refs/heads/main").name());
        }
        Path export = Path.of(System.getProperty("sandbox.math.scalar.output", "qa/math-optimization/target/current-scalar-accumulator"));
        Files.createDirectories(export);
        try (var checkout = PinnedGitRepository.cloneAtCompact(temporary.resolve("upstream"), mirror.toUri(), "refs/heads/main", COMMIT)) {
            Path root = checkout.directory().resolve("core/src/main/java");
            Path baseline = export.resolve("baseline"), optimized = export.resolve("optimized");
            Files.createDirectories(baseline); Files.createDirectories(optimized);
            var compile = new ArrayList<>(List.of("--release", "8", "-Xlint:-options", "-sourcepath", root.toString(), "-d", baseline.toString()));
            compile.add(root.resolve("org/bouncycastle/crypto/kems/mlkem/PolyVec.java").toString());
            compile.add(root.resolve("org/bouncycastle/crypto/signers/mldsa/Poly.java").toString());
            assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, compile.toArray(String[]::new)));
            var receipt = new StringBuilder("remote=" + REMOTE + "\ncommit=" + COMMIT + "\ncallerContract=STABLE_INPUTS_EXCLUSIVE_OUTPUT\n");
            for (String family : List.of("kems/mlkem", "signers/mldsa")) {
                String prefix = "org/bouncycastle/crypto/" + family + "/";
                String type = family.startsWith("kems") ? "PolyVec" : "Poly";
                String unit = prefix + type + ".java";
                var sources = new LinkedHashMap<String, String>();
                for (String file : List.of(prefix + "Poly.java", prefix + "PolyVec.java", prefix + "Reduce.java", "org/bouncycastle/util/Arrays.java"))
                    sources.put(file, Files.readString(root.resolve(file)));
                assertEquals("STABLE_INPUTS_EXCLUSIVE_OUTPUT_CONTRACT_REQUIRED",
                    JavaScalarAccumulator.analyze(sources, unit, List.of(baseline.toString()), 8, BUDGET, null).reason());
                var analysis = JavaScalarAccumulator.analyze(sources, unit, List.of(baseline.toString()), 8, BUDGET,
                    JavaScalarAccumulator.CallerContract.STABLE_INPUTS_EXCLUSIVE_OUTPUT, null);
                var proposal = analysis.proposal().orElseThrow(() -> new AssertionError(family + ": " + analysis.reason()));
                var changed = proposal.sources().apply(sources); assertEquals(sources, proposal.sources().undo(changed));
                assertEquals(List.of(unit), proposal.sources().changedUnits());
                String marker = family.startsWith("kems") ? "static void pointwiseAccumulate(" : "public void pointwiseAccountMontgomery(";
                String suffix = changed.get(unit).substring(changed.get(unit).indexOf(marker));
                assertTrue(suffix.substring(0, suffix.indexOf("} else {")).contains("scalar0 = 0"));
                compile(unit, sources.get(unit), baseline, baseline);
                compile(unit, changed.get(unit), baseline, optimized);
                String probe = family.startsWith("kems") ? KEM_PROBE : DSA_PROBE;
                compile(prefix + "ScalarProbe.java", probe, baseline, baseline);
                Files.createDirectories(java.util.Objects.requireNonNull(export.resolve(unit).getParent()));
                Files.writeString(export.resolve(unit), changed.get(unit));
                receipt.append(family).append(".source=").append(CorpusFiles.sha256(root.resolve(unit)))
                    .append("\n").append(family).append(".work=").append(analysis.work()).append('\n');
            }
            try (var before = loader(baseline, baseline); var after = loader(optimized, baseline)) {
                for (String family : List.of("kems.mlkem", "signers.mldsa")) {
                    String type = "org.bouncycastle.crypto." + family + ".ScalarProbe";
                    var old = before.loadClass(type).getMethod("run", int.class, int.class, long.class);
                    var next = after.loadClass(type).getMethod("run", int.class, int.class, long.class);
                    for (int parameter = 0; parameter < 3; parameter++) for (int scenario = 0; scenario < 5; scenario++)
                        for (int seed = 0; seed < 16; seed++) assertEquals(old.invoke(null, parameter, scenario, (long)seed), next.invoke(null, parameter, scenario, (long)seed),
                            family + ":" + parameter + ":" + scenario + ":" + seed);
                }
            }
            Files.writeString(export.resolve("receipt.txt"), receipt + "defaultTransformationRefused=true\ncontrolledStableInputsOnly=true\nwholeCryptoTimingClaim=false\n");
        }
    }

    private void compile(String unit, String source, Path classpath, Path output) throws Exception {
        Path file = temporary.resolve("generated").resolve(unit);
        Files.createDirectories(java.util.Objects.requireNonNull(file.getParent())); Files.writeString(file, source);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "8", "-Xlint:all,-options", "-Werror",
            "-cp", classpath.toString(), "-d", output.toString(), file.toString()));
    }
    private static URLClassLoader loader(Path first, Path baseline) throws Exception {
        return new URLClassLoader(new java.net.URL[] {first.toUri().toURL(), baseline.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    private static final String KEM_PROBE = """
        package org.bouncycastle.crypto.kems.mlkem;
        import java.math.BigInteger;
        import java.util.Random;
        public final class ScalarProbe {
            private ScalarProbe() {}
            public static String run(int parameter, int scenario, long seed) {
                int k=parameter+2; Random random=new Random(seed);
                PolyVec left=new PolyVec(k), right=new PolyVec(scenario==3?k-1:k);
                for(Poly p:left.vec) for(int j=0;j<256;j++) p.getCoeffs()[j]=(short)random.nextInt();
                for(Poly p:right.vec) for(int j=0;j<256;j++) p.getCoeffs()[j]=(short)random.nextInt();
                PolyVec.MulCache cache=right.mulCache(); Poly out=scenario==1?left.vec[0]:scenario==2?right.vec[0]:new Poly();
                short[] expected=new short[256];
                if(scenario<3) for(int j=0;j<256;j+=2) {
                    BigInteger even=BigInteger.ZERO, odd=BigInteger.ZERO;
                    for(int i=0;i<k;i++) {
                        short[] a=left.vec[i].getCoeffs(), b=right.vec[i].getCoeffs();
                        even=even.add(BigInteger.valueOf(a[j]).multiply(BigInteger.valueOf(b[j])))
                            .add(BigInteger.valueOf(a[j+1]).multiply(BigInteger.valueOf(cache.products[i][j>>1])));
                        odd=odd.add(BigInteger.valueOf(a[j]).multiply(BigInteger.valueOf(b[j+1])))
                            .add(BigInteger.valueOf(a[j+1]).multiply(BigInteger.valueOf(b[j])));
                    }
                    expected[j]=reduce(even.intValue()); expected[j+1]=reduce(odd.intValue());
                }
                if(scenario==4) left.vec[1]=null;
                String error="OK";
                try { PolyVec.pointwiseAccumulate(out,left,cache); }
                catch(RuntimeException failure) { error=failure.getClass().getName(); }
                if(scenario<3 && (!error.equals("OK") || !java.util.Arrays.equals(expected,out.getCoeffs()))) throw new AssertionError("independent Plantard oracle");
                return error+java.util.Arrays.toString(out.getCoeffs());
            }
            private static short reduce(int value) {
                int product=BigInteger.valueOf(value).multiply(BigInteger.valueOf(1806234369)).intValue();
                BigInteger high=BigInteger.valueOf(product).shiftRight(16).add(BigInteger.valueOf(8)).multiply(BigInteger.valueOf(3329));
                return (short)high.shiftRight(16).intValue();
            }
        }
        """;
    private static final String DSA_PROBE = """
        package org.bouncycastle.crypto.signers.mldsa;
        import java.math.BigInteger;
        import java.util.Random;
        import org.bouncycastle.crypto.params.MLDSAParameters;
        public final class ScalarProbe {
            private ScalarProbe() {}
            public static String run(int parameter,int scenario,long seed) {
                MLDSAParameters[] parameters={MLDSAParameters.ml_dsa_44,MLDSAParameters.ml_dsa_65,MLDSAParameters.ml_dsa_87};
                MLDSAEngine engine=MLDSAEngine.getInstance(parameters[parameter],null); int n=engine.getDilithiumL();
                PolyVec left=new PolyVec(engine,n), right=new PolyVec(engine,n); Random random=new Random(seed);
                for(int i=0;i<n;i++) for(int j=0;j<256;j++) {
                    left.getVectorIndex(i).setCoeffIndex(j,random.nextInt()); right.getVectorIndex(i).setCoeffIndex(j,random.nextInt());
                }
                Poly out=scenario==1?left.getVectorIndex(0):scenario==2?right.getVectorIndex(0):new Poly(engine);
                int[] expected=new int[256];
                if(scenario<3) for(int j=0;j<256;j++) {
                    BigInteger sum=BigInteger.ZERO;
                    for(int i=0;i<n;i++) sum=sum.add(BigInteger.valueOf(left.getVectorIndex(i).getCoeffIndex(j))
                        .multiply(BigInteger.valueOf(right.getVectorIndex(i).getCoeffIndex(j))));
                    expected[j]=reduce(sum.longValue());
                }
                if(scenario==3) left.getVectorIndex(n-1).setCoeffs(new int[3]);
                if(scenario==4) out.setCoeffs(new int[3]);
                String error="OK";
                try { out.pointwiseAccountMontgomery(left,right); }
                catch(RuntimeException failure) { error=failure.getClass().getName(); }
                if(scenario<3 && (!error.equals("OK") || !java.util.Arrays.equals(expected,out.getCoeffs()))) throw new AssertionError("independent Montgomery oracle");
                return error+java.util.Arrays.toString(out.getCoeffs());
            }
            private static int reduce(long value) {
                int t=BigInteger.valueOf(value).multiply(BigInteger.valueOf(58728449)).intValue();
                BigInteger difference=BigInteger.valueOf(value).subtract(BigInteger.valueOf(t).multiply(BigInteger.valueOf(8380417)));
                return difference.and(BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE)).shiftRight(32).intValue();
            }
        }
        """;
}
