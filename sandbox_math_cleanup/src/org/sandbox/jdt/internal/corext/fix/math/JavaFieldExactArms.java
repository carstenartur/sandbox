/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaGuardedFieldSource.require;
import java.util.List;
import de.regelsuche.math.algorithms.modular.QuadraticRootContract;
import de.regelsuche.math.algorithms.modular.QuadraticRootProgram;
import de.regelsuche.math.algorithms.modular.QuadraticRootSearch;
import de.regelsuche.sdk.optimization.power.QuadraticRootSdk;

/** A per-exit implication between two independently replayed programs derived from the same source. */
record JavaFieldExactArms(boolean equal, boolean unequal) {
    static final JavaFieldExactArms NONE = new JavaFieldExactArms(false,false);

    static QuadraticRootContract exactContract(QuadraticRootContract quoted) {
        require(quoted.observation() == QuadraticRootContract.Observation.UP_TO_JOINT_SIGN);
        return new QuadraticRootContract(quoted.sourceIdentity(), quoted.modulus(), quoted.primeEvidence(), quoted.original(),
                QuadraticRootContract.Observation.EXACT_PAIR);
    }

    static JavaFieldExactArms verify(QuadraticRootContract fromSource, QuadraticRootSearch.Certificate orbit,
            QuadraticRootSearch.Certificate exact, MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        if (exact == null) return NONE;
        replay(fromSource, orbit, options, work);
        replay(exactContract(fromSource), exact, options, work);
        return compare(orbit.program(), exact.program(), work);
    }

    private static void replay(QuadraticRootContract expected, QuadraticRootSearch.Certificate certificate,
            MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        var checked = QuadraticRootSdk.verify(expected, certificate, work.budget(work.remaining(), options), work);
        work.charge(checked.work());
        if (!checked.valid()) throw new IllegalArgumentException(checked.reason());
    }

    static JavaFieldExactArms compare(QuadraticRootProgram a, QuadraticRootProgram b, JavaValueSourceSummary.Work work) {
        work.charge(2);
        if (a.guardLeft() != b.guardLeft() || a.guardRight() != b.guardRight() || !sameSteps(a.prefix(), b.prefix(), work)) return NONE;
        return new JavaFieldExactArms(sameArm(a.equal(), b.equal(), work), sameArm(a.unequal(), b.unequal(), work));
    }

    private static boolean sameArm(QuadraticRootProgram.Arm a, QuadraticRootProgram.Arm b, JavaValueSourceSummary.Work work) {
        work.charge(3);
        return a.real() == b.real() && a.imaginary() == b.imaginary() && a.normalizeRealCharacter() == b.normalizeRealCharacter()
                && sameSteps(a.steps(), b.steps(), work);
    }

    private static boolean sameSteps(List<QuadraticRootProgram.Step> a, List<QuadraticRootProgram.Step> b, JavaValueSourceSummary.Work work) {
        work.charge(1);
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            var left = a.get(i);
            var right = b.get(i);
            work.charge(4L + (31L + Math.max(left.literal().bitLength(), right.literal().bitLength())) / 32);
            if (!left.equals(right)) return false;
        }
        return true;
    }
}
