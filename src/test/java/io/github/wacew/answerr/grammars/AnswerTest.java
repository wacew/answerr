package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.wacew.answerr.Answer;
import io.github.wacew.answerr.Expr;
import io.github.wacew.answerr.Gate;
import io.github.wacew.answerr.Refutation;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class AnswerTest {

    @Test
    void passesMappedValuesToTheContinuation() {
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
        Gate.Refused<?> refusal = assertInstanceOf(Gate.Refused.class, refutation.verdict());
        assertEquals(SYNTAX, refusal.kind());
        assertEquals("<EOF>", refusal.culprit());
        Refutation unclaimed =
                assertThrows(Refutation.class, () -> CalculatorTest.CALCULATOR.certify("1 +", continuation -> null));
        assertNull(unclaimed.claim());
        assertEquals(refusal, unclaimed.verdict());
    }

    @Test
    void certifiesTheAnswerAgainstTheMeaning() {
        AtomicInteger mappings = new AtomicInteger();
        Gate.Admitted<Expr> ticket = CalculatorTest.CALCULATOR
                .map(expr -> {
                    mappings.incrementAndGet();
                    return expr;
                })
                .certify("1 + 2 * 3", CalculatorTest.MATH, Answer.of("claim"));
        assertEquals(1, mappings.get());
        assertEquals("(1 + (2 * 3))", String.valueOf(ticket.run()));
        assertEquals(1, mappings.get());
        Refutation refutation = assertThrows(
                Refutation.class,
                () -> CalculatorTest.CALCULATOR.certify("- x ^ x", CalculatorTest.MATH, Answer.of("claim")));
        assertEquals("claim", refutation.claim());
        Gate.Admitted<?> admitted = assertInstanceOf(Gate.Admitted.class, refutation.verdict());
        assertEquals("((- x) ^ x)", admitted.run().toString());
    }

    @Test
    void runsTheLoweringOnceAndKeepsItsOutcome() {
        assertEquals(new Expr.Atom("1"), runTwice(expr -> expr, Gate.Admitted::run));
        IllegalStateException failure = new IllegalStateException();
        assertSame(
                failure,
                runTwice(
                        expr -> {
                            throw failure;
                        },
                        ticket -> assertThrows(IllegalStateException.class, ticket::run)));
        runTwice(expr -> fall(0), ticket -> assertThrows(StackOverflowError.class, ticket::run));
    }

    private static <T> T runTwice(Function<Expr, ?> mapping, Function<Gate.Admitted<?>, T> observe) {
        AtomicInteger lowerings = new AtomicInteger();
        AtomicInteger mappings = new AtomicInteger();
        Gate<Expr> gate = Gate.of(calculatorLexer::new, calculatorParser::new, calculatorParser::expression, tree -> {
            lowerings.incrementAndGet();
            return CalculatorTest.AS_WRITTEN.lower(tree);
        });
        Gate.Admitted<?> ticket = gate.map(expr -> {
                    mappings.incrementAndGet();
                    return mapping.apply(expr);
                })
                .certify("1", Answer.of("claim"));
        assertEquals(0, lowerings.get());
        assertEquals(0, mappings.get());
        T first = observe.apply(ticket);
        assertSame(first, observe.apply(ticket));
        assertEquals(1, lowerings.get());
        assertEquals(1, mappings.get());
        return first;
    }

    private static int fall(int depth) {
        return fall(depth + 1) + 1;
    }
}
