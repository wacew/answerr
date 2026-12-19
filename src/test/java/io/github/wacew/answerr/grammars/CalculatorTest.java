package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static io.github.wacew.answerr.GateAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.wacew.answerr.Demands;
import io.github.wacew.answerr.Expr;
import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import io.github.wacew.answerr.Precedence;
import io.github.wacew.answerr.Refutation;
import java.util.List;
import org.antlr.v4.runtime.LexerNoViableAltException;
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
    void refusesWhereItsLexerThrowsOrOverflows() {
        Gate<Expr> bailing = Gate.of(
                chars -> new calculatorLexer(chars) {
                    @Override
                    public void notifyListeners(LexerNoViableAltException e) {
                        throw new IllegalStateException("unexpected character");
                    }
                },
                calculatorParser::new,
                calculatorParser::expression,
                AS_WRITTEN::lower);
        assertEquals(
                "unexpected character",
                assertRefuses(bailing, "1 $ 2", LEXICAL, "$").reason());
        Gate<Expr> recursing = Gate.of(
                chars -> new calculatorLexer(chars) {
                    @Override
                    public void notifyListeners(LexerNoViableAltException e) {
                        notifyListeners(e);
                    }
                },
                calculatorParser::new,
                calculatorParser::expression,
                AS_WRITTEN::lower);
        assertRefuses(recursing, "1 $ 2", STACK, "$");
    }

    @Test
    void implementsItsOwnTableWithinExactlyItsPeak() {
        Demands peak = assertIff(CALCULATOR, AS_WRITTEN, WORDS).peak();
        assertIff(CALCULATOR.capacity(c -> peak), AS_WRITTEN, WORDS);
        for (Demands lower : List.of(
                peak.tokens(peak.tokens() - 1), peak.depth(peak.depth() - 1), peak.lookahead(peak.lookahead() - 1))) {
            assertTrue(
                    WORDS.check(CALCULATOR.capacity(c -> lower), AS_WRITTEN)
                            .divergence()
                            .isPresent(),
                    lower::toString);
        }
    }

    @Test
    void admitsUnderACapacityExactlyWhatFitsWithinIt() {
        Demands capacity = Demands.unlimited().tokens(4).depth(12);
        Gate<Expr> bounded = CALCULATOR.capacity(c -> capacity);
        Family words = Family.words("x - * ( )", 5);
        for (long index = 0; index < words.size(); index++) {
            String word = words.get(index);
            Gate.Verdict<Expr> verdict = bounded.infer(word);
            switch (CALCULATOR.infer(word)) {
                case Gate.Admitted<Expr> fitting
                when fitting.demands().within(capacity) ->
                    assertEquals(
                            fitting.demands(),
                            assertInstanceOf(Gate.Admitted.class, verdict).demands(),
                            word);
                case Gate.Admitted<Expr> exceeding ->
                    assertEquals(
                            CAPACITY,
                            assertInstanceOf(Gate.Refused.class, verdict).kind(),
                            word);
                case Gate.Refused<Expr> refused -> assertEquals(refused, verdict, word);
            }
        }
    }

    @Test
    void neverTakesCapacityForRefusal() {
        assertCounterexample(CALCULATOR.capacity(c -> c.tokens(1)), AS_WRITTEN, Family.of(List.of("cos(x)")), "cos(x)");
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
        assertThrows(Refutation.class, () -> assertRefuses(CALCULATOR, "cos(x)", SYNTAX, "("));
        assertCounterexample(CALCULATOR, AS_WRITTEN, Family.of(List.of("cos(x)")), "cos(x)");
    }
}
