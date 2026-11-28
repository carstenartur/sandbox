/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;

import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.junit.jupiter.api.Test;

class FieldObserverBindingsTest {
    @Test void replaysCoordinateOrderReceiverBindingsAndTheFullRawComparison() {
        String source = FieldObservedProgramTest.SOURCE.replace("int raw() {",
                "Word other(Word b) { return times(b); } int raw() {");
        var unit = NormalizedScalarObservationTest.parse(source);
        var options = NormalizedScalarObservationTest.OPTIONS;
        var work = new JavaValueSourceSummary.Work(options.workBudget(), options, () -> false);
        var methods = ((TypeDeclaration)unit.types().getFirst()).getMethods();
        var root = Arrays.stream(methods).filter(m -> m.getName().getIdentifier().equals("recover")).findFirst().orElseThrow();
        try (var context = JavaSourceContext.open(unit, source, null, null, options)) {
            JavaSourceContext.valueWork(unit, work);
            var site = new JavaGuardedFieldSource(unit, source, root, false, false, work);
            var match = JavaFieldCallSite.locate(root, -1, 0, work).stream()
                    .filter(c -> c.caller().getName().getIdentifier().equals("deliver")).findFirst().orElseThrow();
            var scalar = JavaFieldCallSite.bind(site, match.caller(), match.statement(), match.call());
            var observer = JavaFieldOutParameter.observers(scalar, work).getFirst();
            var lowering = new JavaFieldObservedProgram(site, scalar, observer, "verifiedOrbit");
            var facts = JavaFieldGuardFacts.forNormalization(site, scalar);
            var program = JavaGuardedFieldOptimizer.search(JavaGuardedFieldOptimizer.normalizedContract(site), options, work)
                    .certificate().orElseThrow().program();
            var generated = source.substring(0, observer.caller().getStartPosition()) + lowering.emit(program, facts, JavaFieldExactArms.NONE)
                    + source.substring(observer.caller().getStartPosition() + observer.caller().getLength());
            JavaFieldObserverBindings.verify(lowering, NormalizedScalarObservationTest.parse(generated), generated, program, facts, JavaFieldExactArms.NONE);
            var coordinate = java.util.regex.Pattern.compile("return new (?:java\\.math\\.)?BigInteger\\[\\] \\{ (\\w+), (\\w+) \\};");
            for (String tampered : List.of(
                    coordinate.matcher(generated).replaceFirst("return new java.math.BigInteger[] { $2, $1 };"),
                    generated.replace("return value.times(p0);", "return value.other(p0);"),
                    generated.replace("java.util.Arrays.equals(a.data, b.data)", "java.util.Arrays.deepEquals(new Object[]{a.data}, new Object[]{b.data})"),
                    generated.replace("java.util.Arrays.equals(a.data, b.data)", "java.util.Arrays.equals(a.data, a.data)"),
                    generated.replace("java.lang.RuntimeException verifiedOrbitException", "java.lang.ArithmeticException verifiedOrbitException"))) {
                assertNotEquals(generated, tampered);
                var reparsed = NormalizedScalarObservationTest.parse(tampered);
                assertThrows(IllegalArgumentException.class, () -> JavaFieldObserverBindings.verify(lowering, reparsed, tampered, program, facts, JavaFieldExactArms.NONE));
            }
            for (var exact : List.of(new JavaFieldExactArms(true,false), new JavaFieldExactArms(false,true))) {
                String marked = source.substring(0, observer.caller().getStartPosition()) + lowering.emit(program, facts, exact)
                        + source.substring(observer.caller().getStartPosition() + observer.caller().getLength());
                JavaFieldObserverBindings.verify(lowering, NormalizedScalarObservationTest.parse(marked), marked, program, facts, exact);
                for (String forged : List.of(marked.replace(", null };", " };"),
                        marked.replace(", null };", ", java.math.BigInteger.ZERO };"),
                        marked.replace("verifiedOrbitPair.length == 3", "verifiedOrbitPair.length == 2"),
                        marked.replace("if (verifiedOrbitPair.length == 3) return flag;", "if (verifiedOrbitPair.length == 3) return !flag;"))) {
                    assertNotEquals(marked, forged);
                    assertThrows(IllegalArgumentException.class, () -> JavaFieldObserverBindings.verify(lowering,
                            NormalizedScalarObservationTest.parse(forged), forged, program, facts, exact));
                }
            }
            context.checkpoint().requireCurrent();
        }
    }
}
