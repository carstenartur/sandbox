/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import de.regelsuche.math.algorithms.modular.QuadraticRootContract;
import de.regelsuche.math.algorithms.modular.QuadraticRootProgram;
import de.regelsuche.math.algorithms.modular.QuadraticRootProgram.Arm;
import de.regelsuche.math.algorithms.modular.QuadraticRootProgram.Step;
import de.regelsuche.math.algorithms.modular.QuadraticRootSearch.Certificate;

class FieldExactArmsTest {
    private static final MathCleanUpOptions OPTIONS = NormalizedScalarObservationTest.OPTIONS;

    @Test void bothOrientationsRequireIndependentlyAcceptedSourceBoundCertificates() {
        var outcome = FieldObservedProgramTest.analyze(FieldObservedProgramTest.SOURCE);
        var proof = outcome.evidence().stream().map(r -> r.fieldRoot()).filter(r -> r != null && r.observer() != null)
                .findFirst().orElseThrow();
        var weaker = proof.certificate();
        var exact = proof.observer().exactAlternative();
        assertNotNull(exact);
        var shape = exact.program();
        for (boolean reverseEqual : List.of(false,true)) {
            var eq = reverseEqual ? opposite(shape,shape.equal()) : shape.equal();
            var neq = reverseEqual ? shape.unequal() : opposite(shape,shape.unequal());
            var p = new QuadraticRootProgram(shape.prefix(), shape.guardLeft(), shape.guardRight(), eq, neq);
            var signed = new Certificate(weaker.contract(),exact.power(),p);
            assertEquals(new JavaFieldExactArms(!reverseEqual, reverseEqual),
                    JavaFieldExactArms.verify(weaker.contract(),signed,exact,OPTIONS,work()));
            assertThrows(IllegalArgumentException.class, () -> JavaFieldExactArms.verify(weaker.contract(),
                    signed,new Certificate(exact.contract(),exact.power(),p),OPTIONS,work()));
        }
        var c = exact.contract();
        var other = new QuadraticRootContract(c.sourceIdentity() + ".different",c.modulus(),c.primeEvidence(),c.original(),c.observation());
        assertThrows(IllegalArgumentException.class, () -> JavaFieldExactArms.verify(weaker.contract(),weaker,
                new Certificate(other,exact.power(),exact.program()),OPTIONS,work()));
        assertThrows(IllegalArgumentException.class, () -> JavaFieldExactArms.verify(weaker.contract(),weaker,weaker,OPTIONS,work()));
    }

    private static Arm opposite(QuadraticRootProgram p, Arm arm) {
        var steps = new ArrayList<>(arm.steps());
        int first = 3 + p.prefix().size() + steps.size();
        steps.add(Step.negate(arm.real()));
        steps.add(Step.negate(arm.imaginary()));
        // A normalized output has to be canonical. Dropping normalization alone gives a valid joint sign.
        return arm.normalizeRealCharacter() ? new Arm(arm.steps(),arm.real(),arm.imaginary(),false)
                : new Arm(steps, first, first + 1, false);
    }

    @Test void prefixGuardCompleteExitsAndWorkArePartOfTheComparison() {
        var arm = new Arm(List.of(),0,1,false);
        var p = new QuadraticRootProgram(List.of(Step.constant(BigInteger.TWO.pow(1024))),3,2,arm,arm);
        var moved = new Arm(List.of(),1,0,false);
        var corrected = new Arm(List.of(),0,1,true);
        for (var changed : List.of(new Arm(List.of(Step.negate(0)),0,1,false), moved, corrected)) {
            assertEquals(new JavaFieldExactArms(false,true), JavaFieldExactArms.compare(p, new QuadraticRootProgram(p.prefix(),3,2,changed,arm),work()));
            assertEquals(new JavaFieldExactArms(true,false), JavaFieldExactArms.compare(p, new QuadraticRootProgram(p.prefix(),3,2,arm,changed),work()));
        }
        for (var other : List.of(new QuadraticRootProgram(p.prefix(),2,3,arm,arm),
                new QuadraticRootProgram(List.of(Step.constant(BigInteger.ONE)),3,2,arm,arm)))
            assertEquals(JavaFieldExactArms.NONE,JavaFieldExactArms.compare(p,other,work()));
        var shortBudget = new JavaValueSourceSummary.Work(15,OPTIONS,() -> false);
        assertThrows(IllegalArgumentException.class,() -> JavaFieldExactArms.compare(p,p,shortBudget));
    }
    private static JavaValueSourceSummary.Work work() {
        return new JavaValueSourceSummary.Work(OPTIONS.workBudget(), OPTIONS, () -> false);
    }
}
