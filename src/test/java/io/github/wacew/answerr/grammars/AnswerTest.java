package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.wacew.answerr.Answer;
import io.github.wacew.answerr.Gate;
import io.github.wacew.answerr.Refutation;
import org.junit.jupiter.api.Test;

class AnswerTest {

    @Test
    void isTheContinuationMonad() {
        Answer<Integer, Integer> answer = Answer.<Integer, Integer>of(20).flatMap(x -> Answer.of(x + 1));
        assertEquals(42, answer.apply(x -> x * 2));
        assertEquals("21", Answer.<Integer, String>of(20).map(x -> x + 1).apply(String::valueOf));
    }

    @Test
    void takesTheDataFromTheGate() {
        assertEquals(
                "(1 + 2)",
                String.valueOf(CalculatorTest.CALCULATOR
                        .certify("1 + 2", Answer.of("anything"))
                        .run()));
    }

    @Test
    void refutesBogusCertificates() {
        Refutation refutation =
                assertThrows(Refutation.class, () -> CalculatorTest.CALCULATOR.certify("1 +", Answer.of("(1 + ?)")));
        assertEquals("(1 + ?)", refutation.claim());
        assertEquals(
                SYNTAX,
                assertInstanceOf(Gate.Refused.class, refutation.verdict()).kind());
    }

    @Test
    void certifiesTheAnswerAgainstTheMeaning() {
        assertEquals(
                "(1 + (2 * 3))",
                String.valueOf(CalculatorTest.CALCULATOR
                        .certify("1 + 2 * 3", CalculatorTest.MATH, Answer.of("claim"))
                        .run()));
        Refutation refutation = assertThrows(
                Refutation.class,
                () -> CalculatorTest.CALCULATOR.certify("- x ^ x", CalculatorTest.MATH, Answer.of("claim")));
        assertInstanceOf(Gate.Admitted.class, refutation.verdict());
    }
}
