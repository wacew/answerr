package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.AppAssertions.*;
import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.wacew.answerr.Expr;
import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import io.github.wacew.answerr.Precedence;
import io.github.wacew.answerr.Refutation;
import org.junit.jupiter.api.Test;

class CalculatorTest {

    static final Precedence AS_WRITTEN =
            Precedence.lowestFirst().left("+", "-").left("*", "/").left("^").prefix("+", "-");

    static final Precedence MATH = Precedence.lowestFirst()
            .left("+", "-")
            .left("*", "/")
            .prefix("+", "-")
            .right("^");

    static final Family WORDS = Family.words("x - * ^ ( )", 6);

    static final Gate<Expr> CALCULATOR =
            Gate.of(calculatorLexer::new, calculatorParser::new, calculatorParser::expression, AS_WRITTEN::lower);

    @Test
    void admitsWithPrecedence() {
        assertAdmits(CALCULATOR, "1 + 2 * 3", "(1 + (2 * 3))");
        assertAdmits(CALCULATOR, "-(x - 1) / 2", "((- (x - 1)) / 2)");
        assertAdmits(CALCULATOR, "-(x-1)/2", AS_WRITTEN);
        assertAdmits(CALCULATOR, "--x^2", AS_WRITTEN);
    }

    @Test
    void refusesExactly() {
        assertRefuses(CALCULATOR, "1 + * 3", SYNTAX, "*");
        assertRefuses(CALCULATOR, "1 $ 2", LEXICAL, "$");
        assertRefuses(CALCULATOR, "1 2", TRAILING, "2");
        assertRefuses(CALCULATOR, "(1", SYNTAX, "<EOF>");
    }

    @Test
    void implementsItsOwnTable() {
        assertIff(CALCULATOR, AS_WRITTEN, WORDS);
    }

    @Test
    void bindsSignTighterThanPower() {
        assertCounterexample(CALCULATOR, MATH, WORDS, "- x ^ x");
    }

    @Test
    void tokenizesWithTheGrammarsLexer() {
        assertThrows(Refutation.class, () -> assertAdmits(CALCULATOR, "1e-5 + x", AS_WRITTEN));
        assertAdmits(CALCULATOR, "1e-5 + x", AS_WRITTEN.tokenizedBy(calculatorLexer::new));
    }

    @Test
    void refusesToGuessUnknownShapes() {
        assertThrows(IllegalArgumentException.class, assertAdmits(CALCULATOR, "cos(x)")::run);
    }
}
