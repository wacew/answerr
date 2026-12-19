package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.GateAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import io.github.wacew.answerr.Expr;
import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import org.junit.jupiter.api.Test;

class ArithmeticTest {

    static final Gate<Expr> ARITHMETIC = Gate.of(
            arithmeticLexer::new,
            arithmeticParser::new,
            arithmeticParser::expression,
            CalculatorTest.AS_WRITTEN::lower);

    @Test
    void admitsLeftRecursiveTrees() {
        assertAdmits(ARITHMETIC, "1 - 2 - 3", "((1 - 2) - 3)");
        assertAdmits(ARITHMETIC, "- - x * 2", "((- (- x)) * 2)");
    }

    @Test
    void readsTheWholeSumAhead() {
        assertEquals(
                101, assertAdmits(ARITHMETIC, "x" + " + x".repeat(50)).demands().lookahead());
    }

    @Test
    void lowersLongSumsOnTheirOwnStack() {
        String sum = "x" + " + x".repeat(5_000);
        Gate.Admitted<Expr> ticket = assertAdmits(ARITHMETIC, sum);
        assertEquals(5_003, ticket.demands().depth());
        assertInstanceOf(Expr.Binary.class, ticket.run());
        assertAdmits(ARITHMETIC, sum, CalculatorTest.AS_WRITTEN);
    }

    @Test
    void leavesPowerLeftAssociative() {
        assertCounterexample(ARITHMETIC, CalculatorTest.MATH, Family.words("x * ^ ( )", 6), "x ^ x ^ x");
    }

    @Test
    void signsOnlyAtoms() {
        assertCounterexample(ARITHMETIC, CalculatorTest.AS_WRITTEN, CalculatorTest.WORDS, "- ( x )");
    }
}
