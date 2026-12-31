package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.SYNTAX;
import static io.github.wacew.answerr.GateAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import io.github.wacew.answerr.Expr;
import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import java.util.Optional;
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
        Family.Divergence<Expr> power =
                assertCounterexample(ARITHMETIC, CalculatorTest.MATH, Family.words("x * ^ ( )", 6), "x ^ x ^ x");
        Expr x = new Expr.Atom("x");
        Expr selfPower = new Expr.Binary("^", x, x);
        FamilyTest.assertInterpretations(power, new Expr.Binary("^", x, selfPower), new Expr.Binary("^", selfPower, x));
    }

    @Test
    void signsOnlyAtoms() {
        Family.Divergence<Expr> sign =
                assertCounterexample(ARITHMETIC, CalculatorTest.AS_WRITTEN, CalculatorTest.WORDS, "- ( x )");
        assertEquals(Optional.of(new Expr.Unary("-", new Expr.Atom("x"))), sign.expected());
        assertEquals("(", FamilyTest.assertRefusal(sign, SYNTAX).culprit());
    }
}
