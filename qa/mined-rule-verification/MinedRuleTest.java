/* SPDX-License-Identifier: EPL-2.0 */
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sandbox.jdt.triggerpattern.llm.SourceEvidence;
import org.sandbox.mining.core.candidate.CandidateVerification.Stage;
import org.sandbox.mining.core.candidate.CandidateVerifier;
import org.sandbox.mining.core.candidate.MiningCandidate;

class MinedRuleTest {
    private static final String DOUBLE = "class Scale { double scale(final double x, final double y, final double z)"
            + " { return x * y + x * z; } }";

    private static MiningCandidate trial(String negative) throws IOException {
        var candidate = ArithmeticReview.load(Path.of("example.json"));
        assertEquals(Files.readString(Path.of("factor.hint")).replace("\r\n", "\n"), candidate.getDslRule());
        candidate.setNegativeExample(negative);
        return candidate;
    }

    @ParameterizedTest
    @ValueSource(strings = {
            DOUBLE,
            "class C { long f(final int x, final long y, final int z) { return x * y + x * z; } }",
            "class C { int f(final Integer x, final int y, final int z) { return x * y + x * z; } }",
            "class C { volatile int x; int f(final int y, final int z) { return x * y + x * z; } }",
            "class C { int f(int x, final int y, final int z) { return x++ * y + x++ * z; } }",
            "class C { int next(){return 2;} int f(final int y, final int z) { return next() * y + next() * z; } }",
            "class C { int f(final int x, final int y, final int z) { return x * y + y * z; } }"
    })
    void onePositiveEditAndNoNegativeMatch(String negative) throws IOException {
        var result = new CandidateVerifier().verify(trial(negative));
        assertTrue(result.successful(), result::message);
        assertEquals(1, result.replacements());
    }

    @Test
    void refusesWrongHunk() throws IOException {
        var candidate = trial(DOUBLE);
        var old = candidate.getSourceEvidence();
        candidate.setSourceEvidence(new SourceEvidence("Other.java", old.before(), old.after(), old.diffHunk()));
        assertEquals(Stage.SCHEMA, new CandidateVerifier().verify(candidate).stage());
    }

    @Test
    void detectsAnOverbroadRule() throws IOException {
        var candidate = trial(DOUBLE);
        candidate.setDslRule("$x * $y + $x * $z\n=> $x * ($y + $z)\n;;");
        assertEquals(Stage.NEGATIVE_MATCH, new CandidateVerifier().verify(candidate).stage());
    }

    @Test
    void sameFactoringFromTheDiffTheRuleAndTheSdk() throws IOException {
        var candidate = trial(DOUBLE);
        var status = candidate.getStatus();
        assertNotNull(status);
        assertEquals(ArithmeticReview.Verdict.VERIFIED_EXAMPLE, ArithmeticReview.review(candidate));
        assertEquals(status, candidate.getStatus());
    }

    @Test
    void matchingTheEditAloneCannotEstablishCorrectArithmetic() throws IOException {
        var candidate = trial(DOUBLE);
        String wrong = "x * (y * z)";
        candidate.setDslRule(candidate.getDslRule().replace("$y + $z", "$y * $z"));
        var old = candidate.getSourceEvidence();
        candidate.setAfterExample(candidate.getAfterExample().replace(old.after(), wrong));
        candidate.setSourceEvidence(new SourceEvidence(old.path(), old.before(), wrong, old.diffHunk().replace(old.after(), wrong)));
        assertTrue(new CandidateVerifier().verify(candidate).successful());
        assertEquals(ArithmeticReview.Verdict.DIFFERENT_EDIT, ArithmeticReview.review(candidate));
    }

    @Test
    void sourceEvidenceIsMandatoryForThisReview() throws IOException {
        var candidate = trial(DOUBLE);
        candidate.setSourceEvidence(null);
        assertEquals(ArithmeticReview.Verdict.NO_EVIDENCE, ArithmeticReview.review(candidate));
    }

    @Test
    void refusesToVerifyOnlyPartOfTheReturnValue() throws IOException {
        var candidate = trial(DOUBLE);
        candidate.setBeforeExample(candidate.getBeforeExample().replace("return ", "return 2 * (").replace("; }", "); }"));
        candidate.setAfterExample(candidate.getAfterExample().replace("return ", "return 2 * (").replace("; }", "); }"));
        assertEquals(ArithmeticReview.Verdict.UNSUPPORTED, ArithmeticReview.review(candidate));
    }
}
