/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;
import org.eclipse.jface.text.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Ordinary analysis/Apply qualification of generic window plans and captured call arguments. */
class JavaFixedPowerWindowTest {
    @TempDir Path directory;
    private static String dense() {
        return JavaFixedPowerOptimizerTest.source().replace("d201000000010000","7fffffffffffffffffffffffffffffff");
    }
    private static String local() {
        return dense().replace("return value.raise(FIXED);",
            "final BigInteger half=BigInteger.ONE.shiftLeft(126);BigInteger exponent=half.add(half).subtract(BigInteger.ONE);return value.raise(exponent);");
    }
    @Test void rejectedDirectSiteStillAllowsTheLocalExponentInTheSameOwner()throws Exception {
        String source=local();source=source.substring(0,source.lastIndexOf('}'))
            +"static final BigInteger TRIVIAL=BigInteger.ONE; public static Calculation noOp(Calculation value){return value.raise(TRIVIAL);}}";
        var fixture=new Fixture("Calculation");var analysis=fixture.analyze(source);
        var chain=power(analysis).fixedPower().chains().getFirst();
        assertNotNull(chain.capture());assertTrue(chain.windowWidth()>1);
        assertEquals(execute("Calculation",source),execute("Calculation",fixture.apply(source,analysis)));
    }
    @Test void findsFullyQualifiedLocalValuesWithoutValueImportsFieldsOrSignatures()throws Exception {
        var fixture=new Fixture("Calculation");Files.createDirectories(fixture.root.resolve("other"));
        Files.writeString(fixture.root.resolve("other/Lantern.java"),
				("package other;" + JavaFixedPowerOptimizerTest.source().replace("Calculation", "Lantern")
						.replace("private static final BigInteger P=", "public static final BigInteger P=")),
				StandardCharsets.UTF_8);
        String source="public final class Calculation {public static void run(){"
            +"other.Lantern value=other.Lantern.of(java.math.BigInteger.ONE,java.math.BigInteger.TWO);"
            +"java.math.BigInteger exponent=new java.math.BigInteger(\"170141183460469231731687303715884105727\");"
            +"value.raise(exponent);}}";
        var analysis=fixture.analyze(source);assertNotNull(power(analysis).fixedPower().chains().getFirst().capture());
        fixture.parse(fixture.apply(source,analysis));
    }
    @ParameterizedTest @ValueSource(strings={"Calculation","Lantern","ResidueTile"})
    void normalApplyChoosesCheckedWindowsForDifferentlyNamedValueAlgebras(String name)throws Exception {
        String source=dense().replace("Calculation",name).replace("raise","elevate").replace("mul(","join(").replace("square(","fold(");
        var fixture=new Fixture(name);var analysis=fixture.analyze(source);var chain=power(analysis).fixedPower().chains().getFirst();
        assertTrue(chain.windowWidth()>1,"The normal adapter must request more than the default binary plan");
        assertTrue(chain.plan().multiplications().size()<chain.exponent().bitLength()+chain.exponent().bitCount()-2);
        String generated=fixture.apply(source,analysis);assertEquals(execute(name,source),execute(name,generated));
    }
    @Test void capturesEffectivelyFinalLocalExponentAndKeepsApplyIdempotent()throws Exception {
        var fixture=new Fixture("Calculation");String source=local();var analysis=fixture.analyze(source);
        var chain=power(analysis).fixedPower().chains().getFirst();assertNotNull(chain.capture());assertTrue(chain.windowWidth()>1);
        assertEquals(BigInteger.ONE.shiftLeft(127).subtract(BigInteger.ONE),chain.exponent());
        String generated=fixture.apply(source,analysis);assertEquals(execute("Calculation",source),execute("Calculation",generated));
        var repeated=fixture.analyze(generated);assertTrue(repeated.evidence().stream().noneMatch(region->region.fixedPower()!=null));
    }
    @ParameterizedTest @ValueSource(strings={"BigInteger.ONE.shiftLeft(127).subtract(BigInteger.ONE)","new BigInteger(\"7fffffffffffffffffffffffffffffff\",16)","java.math.BigInteger.valueOf(3).pow(64)"})
    void derivesAndCapturesBoundedConstantExpressions(String expression)throws Exception {
        String source=dense().replace("return value.raise(FIXED);","return value.raise("+expression+");");
        var fixture=new Fixture("Calculation");var analysis=fixture.analyze(source);assertNotNull(power(analysis).fixedPower().chains().getFirst().capture());
        assertEquals(execute("Calculation",source),execute("Calculation",fixture.apply(source,analysis)));
    }
    @ParameterizedTest @ValueSource(strings={"observed(value)","values[index++]", "(value)"})
    void evaluatesGeneralReceiverExpressionsOnce(String receiver)throws Exception {
        String setup=receiver.startsWith("values")?"Calculation[] values={value};int index=0;":"";
        String check=receiver.startsWith("values")?"if(index>1)throw new AssertionError();":"";
        String source=local().replace("return value.raise(exponent);",
            setup+"Calculation result="+receiver+".raise(exponent);"+check+"return result;")
            .replace("public static Calculation fixed", "public static int calls;public static Calculation observed(Calculation value){calls++;if(calls>1)throw new AssertionError();return value;}public static Calculation fixed");
        var fixture=new Fixture("Calculation");var analysis=fixture.analyze(source);assertNotNull(power(analysis).fixedPower().chains().getFirst().capture());
        String generated=fixture.apply(source,analysis);assertEquals(execute("Calculation",source),execute("Calculation",generated));
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void retainsReceiverThenExponentInitializationAndExceptions(boolean throwing)throws Exception {
        String source=dense().replace("return value.raise(FIXED);","return observed(value).raise(ExternalExponent.VALUE);")
            .replace("public static Calculation fixed", "public static int mode;public static String events=\"\";public static Calculation observed(Calculation value){events+=\"R\";if(mode==0)throw new IllegalStateException();return mode==1?null:value;}public static Calculation fixed")
            +"final class ExternalExponent{static final java.math.BigInteger VALUE=new java.math.BigInteger(\"7fffffffffffffffffffffffffffffff\",16);static{Calculation.events+=\"E\";"
            +(throwing?"if(Calculation.mode>0)throw new IllegalStateException();":"")+"}}";
        var fixture=new Fixture("Calculation");var analysis=fixture.analyze(source);assertNotNull(power(analysis).fixedPower().chains().getFirst().capture());
        String generated=fixture.apply(source,analysis);var original=execute("Calculation",source);assertEquals(original,execute("Calculation",generated));
        assertEquals("java.lang.IllegalStateException:R",original.get(0));
        assertEquals((throwing?"java.lang.ExceptionInInitializerError":"java.lang.NullPointerException")+":RE",original.get(1));
    }
    @Test void rejectsMutableOrUnknownLocalExponentsAndUnprovedArrayBackends()throws Exception {
        String arrays="import java.math.BigInteger;public final class Calculation{private final int[] limbs;private Calculation(int[] x){limbs=x;}public static final Calculation ONE=new Calculation(new int[]{1});public Calculation mul(Calculation x){return new Calculation(new int[]{limbs[0]*x.limbs[0]});}public Calculation square(){return mul(this);}public Calculation raise(BigInteger n){Calculation r=ONE;Calculation b=this;for(int i=0;i<n.bitLength();++i){if(n.testBit(i)){r=r.mul(b);}b=b.square();}return r;}static Calculation fixed(Calculation value){BigInteger exponent=BigInteger.TEN;return value.raise(exponent);}}";
        for(String source:List.of(local().replace("return value.raise(exponent);","exponent=exponent.add(BigInteger.ONE);return value.raise(exponent);"),
            local().replace("half.add(half).subtract(BigInteger.ONE)","BigInteger.valueOf(System.nanoTime())"),arrays)) {
            var fixture=new Fixture("Calculation");var analysis=fixture.analyze(source);
            assertTrue(analysis.evidence().stream().noneMatch(region->region.fixedPower()!=null),analysis.diagnostics().toString());
        }
    }
    @Test void independentReplayRejectsCapturedArgumentGuardFallbackAndExtraCallTampering()throws Exception {
        String source=local();var fixture=new Fixture("Calculation");var analysis=fixture.analyze(source);var region=power(analysis);
        String generated=fixture.apply(source,analysis);var chain=region.fixedPower().chains().getFirst();var capture=chain.capture();
        for(String changed:List.of(generated.replace(capture.dispatcher()+"(value, exponent)",capture.dispatcher()+"(null, exponent)"),
            generated.replace(chain.guard(),"true"),generated.replace(" : "+chain.fallback()," : null"),
            generated.substring(0,generated.lastIndexOf('}'))+"static Calculation extra(Calculation value){return "+capture.dispatcher()+"(value,FIXED);}}")) {
            var ast=fixture.parse(changed);var old=region.fixedPower();var owner=ast.findDeclaringNode(old.ownerBinding());
            var rebound=new FixedPowerEvidence(old.ownerBinding(),JavaComputationTask.hash(changed.substring(owner.getStartPosition(),owner.getStartPosition()+owner.getLength())),
                old.chains(),old.dependencies(),old.sourceWork(),old.scheduledWork(),old.localTypeHashes());
            var altered=new MathematicalAnalysis.VerifiedRegion(region.offset(),region.length(),region.proof(),region.cost(),region.original(),region.replacement(),null,region.sourcePlan(),null,null,null,null,rebound);
            var options=JavaValueAlgebraProofTest.options();
            assertThrows(IllegalArgumentException.class,()->JavaFixedPowerOptimizer.verifyCombined(ast,changed,altered,options,new JavaValueSourceSummary.Work(options.workBudget(),options,()->false)));
        }
    }
    private static MathematicalAnalysis.VerifiedRegion power(MathematicalAnalysis.Analysis analysis) {
        return analysis.evidence().stream().filter(region->region.fixedPower()!=null).findFirst().orElseThrow(()->new AssertionError(analysis.diagnostics()));
    }
    private final class Fixture {
        private final Path root;
        private final String name;
        Fixture(String name)throws Exception{this.name=name;root=Files.createTempDirectory(directory,"sources");}
        CompilationUnit parse(String source)throws Exception {
            Path file=root.resolve(name+".java");Files.writeString(file, source, StandardCharsets.UTF_8);
            var parser=ASTParser.newParser(AST.getJLSLatest());parser.setSource(source.toCharArray());parser.setUnitName(file.toString());parser.setResolveBindings(true);
            parser.setEnvironment(new String[0],new String[]{root.toString()},new String[]{"UTF-8"},true);
            var options=new HashMap<String,String>();JavaCore.setComplianceOptions("17",options);parser.setCompilerOptions(options);
            var ast=(CompilationUnit)parser.createAST(null);for(var problem:ast.getProblems())assertFalse(problem.isError(),problem.toString());return ast;
        }
        MathematicalAnalysis.Analysis analyze(String source)throws Exception {
            return MathematicalAnalysis.analyze(parse(source),source,JavaValueAlgebraProofTest.options(),null,-1,0,
                new MathematicalAnalysis.SourceEnvironment(root.resolve(name+".java").toString(),List.of(),List.of(root.toString()),List.of("UTF-8")));
        }
        String apply(String source,MathematicalAnalysis.Analysis analysis)throws Exception {
            var document=new Document(source);var undo=analysis.newEdit().apply(document);String generated=document.get();undo.apply(document);assertEquals(source,document.get());return generated;
        }
    }
    private List<String> execute(String name,String source)throws Exception {
        Path root=Files.createTempDirectory(directory,"execute");Path file=root.resolve(name+".java");Files.writeString(file, source, StandardCharsets.UTF_8);
        assertEquals(0,javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,null,"--release","17","-d",root.toString(),file.toString()));
        try(var loader=new java.net.URLClassLoader(new java.net.URL[]{root.toUri().toURL()},ClassLoader.getPlatformClassLoader())) {
            var type=loader.loadClass(name);var factory=type.getMethod("of",BigInteger.class,BigInteger.class);var fixed=type.getMethod("fixed",type);var parts=type.getMethod("parts");
            var modulusField=type.getDeclaredField("P");modulusField.setAccessible(true);BigInteger modulus=(BigInteger)modulusField.get(null);
            var results=new ArrayList<String>();int mode=0;
            for(BigInteger leaf:List.of(BigInteger.ZERO,BigInteger.ONE,BigInteger.valueOf(-1),modulus,modulus.add(BigInteger.ONE))) {
                for(String reset:List.of("mode","calls","events"))try{type.getField(reset).set(null,reset.equals("events")?"":reset.equals("mode")?mode:0);}catch(NoSuchFieldException absent){ }
                Object value=mode==4?null:factory.invoke(null,leaf,BigInteger.valueOf(3));String result;
                try{result=Arrays.toString((Object[])parts.invoke(fixed.invoke(null,value)));}
                catch(java.lang.reflect.InvocationTargetException failure){result=failure.getCause().getClass().getName();}
                try{result+=":"+type.getField("events").get(null);}catch(NoSuchFieldException absent){ }
                results.add(result);mode++;
            }
            return results;
        }
    }
}
