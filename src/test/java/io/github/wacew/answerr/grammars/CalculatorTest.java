package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static io.github.wacew.answerr.GateAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.wacew.answerr.Demands;
import io.github.wacew.answerr.Expr;
import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import io.github.wacew.answerr.Precedence;
import io.github.wacew.answerr.Refutation;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.LexerNoViableAltException;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.Interval;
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
    void refusesAtTheFirstErrorWhateverFollowsIt() {
        Family words = Family.words("x - * ( )", 4);
        for (long index = 0; index < words.size(); index++) {
            String word = words.get(index);
            if (CALCULATOR.infer(word) instanceof Gate.Refused<Expr> refused
                    && !refused.culprit().equals("<EOF>")) {
                String read =
                        word.substring(0, refused.column() + refused.culprit().length());
                assertRefuses(CALCULATOR, read + " $", refused.kind(), 1, refused.column(), refused.culprit());
            }
        }
    }

    @Test
    void takesLexerExceptionsForRefusalOnlyWhenDeclared() {
        IllegalStateException failure = new IllegalStateException("unexpected character");
        Function<CharStream, calculatorLexer> bailing = chars -> new calculatorLexer(chars) {
            @Override
            public void notifyListeners(LexerNoViableAltException e) {
                throw failure;
            }
        };
        Gate<Expr> gate = Gate.of(bailing, calculatorParser::new, calculatorParser::expression, AS_WRITTEN::lower);
        assertSame(failure, assertThrows(IllegalStateException.class, () -> gate.infer("1 $ 2")));
        Gate<Expr> declared = gate.lexicalErrors(IllegalStateException.class);
        Gate.Refused<Expr> rejected =
                assertRefuses(declared.lexicalErrors(ArithmeticException.class), "1 $ 2", LEXICAL, "$");
        assertEquals(failure.getMessage(), rejected.reason());
        assertEquals("1", rejected.prefix());
        assertEquals("2", rejected.suffix());
        assertRefuses(
                declared.lexicalErrors(IllegalStateException.class, e -> Interval.of(4, 4)), "1 $ 2", LEXICAL, "2");
        assertRefuses(
                gate.lexicalErrors(IllegalStateException.class, (scanner, e) -> Interval.of(0, scanner.getCharIndex())),
                "1 $ 2",
                LEXICAL,
                "1 $");

        Precedence table = AS_WRITTEN.tokenizedBy(bailing);
        assertSame(failure, assertThrows(IllegalStateException.class, () -> table.of("1 $ 2")));
        assertEquals(
                Optional.empty(),
                table.lexicalErrors(IllegalStateException.class)
                        .lexicalErrors(ArithmeticException.class)
                        .of("1 $ 2"));

        Gate<Expr> spaceless = Gate.of(
                        chars -> new calculatorLexer(chars) {
                            @Override
                            public void skip() {
                                throw new IllegalStateException("spaces are not allowed");
                            }
                        },
                        calculatorParser::new,
                        calculatorParser::expression,
                        AS_WRITTEN::lower)
                .lexicalErrors(IllegalStateException.class);
        Gate.Refused<Expr> space = assertRefuses(spaceless, "1 + 2", LEXICAL, " ");
        assertEquals("1", space.prefix());
        assertEquals("+ 2", space.suffix());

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
    void locatesTheTokenThatALexerActionRejects() {
        Gate<Expr> gate = Gate.of(
                chars -> new calculatorLexer(chars) {
                    @Override
                    public Token emit() {
                        getErrorListenerDispatch()
                                .syntaxError(this, null, getLine(), getCharPositionInLine(), "rejected", null);
                        return super.emit();
                    }
                },
                calculatorParser::new,
                calculatorParser::expression,
                AS_WRITTEN::lower);
        assertEquals("+x", assertRefuses(gate, "12+x", LEXICAL, "12").suffix());
    }

    @Test
    void implementsItsOwnTableWithinExactlyItsPeak() {
        Family.Check<Expr> unbounded = assertIff(CALCULATOR, AS_WRITTEN, WORDS);
        Demands peak = unbounded.peak();
        assertEquals(new Demands(6, 17, 1, 0, 0, 0), peak);
        assertEquals(unbounded, assertIff(CALCULATOR.capacity(c -> peak), AS_WRITTEN, WORDS));
        for (Demands lower : List.of(
                peak.tokens(peak.tokens() - 1), peak.depth(peak.depth() - 1), peak.lookahead(peak.lookahead() - 1))) {
            Family.Divergence<Expr> excess = WORDS.check(CALCULATOR.capacity(c -> lower), AS_WRITTEN)
                    .divergence()
                    .orElseThrow();
            Gate.Refused<?> refusal = FamilyTest.assertRefusal(excess, CAPACITY);
            assertTrue(excess.expected().isPresent(), excess.input());
            assertFalse(refusal.demands().within(lower), excess.input());
            assertTrue(refusal.demands().within(peak), excess.input());
        }
    }

    @Test
    void appliesCapacityToBothRootAndSubtreeEntries() {
        Demands capacity = Demands.unlimited().tokens(4).depth(11);
        Gate<Expr> inner = Gate.of(
                calculatorLexer::new,
                calculatorParser::new,
                parser -> parser.expression().multiplyingExpression(0),
                AS_WRITTEN::lower);
        Family words = Family.words("x - * ( )", 5);
        for (Gate<Expr> gate : List.of(CALCULATOR, inner)) {
            Gate<Expr> bounded = gate.capacity(c -> capacity);
            for (long index = 0; index < words.size(); index++) {
                String word = words.get(index);
                Gate.Verdict<Expr> verdict = bounded.infer(word);
                switch (gate.infer(word)) {
                    case Gate.Admitted<Expr> fitting
                    when fitting.demands().within(capacity) -> {
                        Gate.Admitted<?> admitted = assertInstanceOf(Gate.Admitted.class, verdict, word);
                        assertEquals(fitting.demands(), admitted.demands(), word);
                        assertEquals(fitting.run(), admitted.run(), word);
                    }
                    case Gate.Admitted<Expr> exceeding -> {
                        Gate.Refused<?> refusal = assertInstanceOf(Gate.Refused.class, verdict, word);
                        assertEquals(CAPACITY, refusal.kind(), word);
                        assertEquals(exceeding.demands(), refusal.demands(), word);
                    }
                    case Gate.Refused<Expr> refused -> {
                        assertNotEquals(STACK, refused.kind(), word);
                        assertNotEquals(CAPACITY, refused.kind(), word);
                        assertEquals(refused, verdict, word);
                    }
                }
            }
        }
    }

    @Test
    void checksInParallelExactlyAsInSequence() {
        assertParallelAgreement(Family.words("x - * ^ ( )", 5), 493);
        assertParallelAgreement(Family.of(2000, n -> n < 1999 ? "x" : "- x ^ x"), 1999);
    }

    private static void assertParallelAgreement(Family family, long firstDifference) {
        Family.Check<Expr> agreement = assertIff(CALCULATOR, AS_WRITTEN, family);
        assertEquals(family.size(), agreement.queries());
        assertEquals(agreement, assertIff(CALCULATOR, AS_WRITTEN, family.parallel()));

        Family.Check<Expr> sequential = family.check(CALCULATOR, MATH);
        Family.Check<Expr> parallel = family.parallel().check(CALCULATOR, MATH);
        assertEquals(firstDifference + 1, sequential.queries());
        assertEquals(sequential.queries(), parallel.queries());
        assertEquals(sequential.admitted(), parallel.admitted());
        assertEquals(sequential.peak(), parallel.peak());
        Family.Divergence<Expr> first = sequential.divergence().orElseThrow();
        Family.Divergence<Expr> other = parallel.divergence().orElseThrow();
        assertEquals(first.verdict().demands(), other.verdict().demands());
        for (Family.Divergence<Expr> power : List.of(first, other)) {
            assertEquals(firstDifference, power.index());
            assertEquals("- x ^ x", power.input());
            assertSignBeforePower(power);
        }
    }

    @Test
    void neverTakesCapacityForRefusal() {
        Family.Divergence<Expr> difference = assertCounterexample(
                CALCULATOR.capacity(c -> c.tokens(1)), AS_WRITTEN, Family.of(List.of("cos(x)")), "cos(x)");
        assertEquals(Optional.empty(), difference.expected());
        assertEquals("(", FamilyTest.assertRefusal(difference, CAPACITY).culprit());
    }

    @Test
    void bindsSignTighterThanPower() {
        assertSignBeforePower(assertCounterexample(CALCULATOR, MATH, WORDS, "- x ^ x"));
    }

    private static void assertSignBeforePower(Family.Divergence<Expr> power) {
        Expr x = new Expr.Atom("x");
        FamilyTest.assertInterpretations(
                power,
                new Expr.Unary("-", new Expr.Binary("^", x, x)),
                new Expr.Binary("^", new Expr.Unary("-", x), x));
    }

    @Test
    void tokenizesWithTheGrammarsLexer() {
        Family fused = Family.words(List.of("1", "e", "-"), "", 4);
        Family.Divergence<Expr> difference = assertCounterexample(CALCULATOR, AS_WRITTEN, fused, "1e");
        assertEquals(Optional.of(new Expr.Atom("1e")), difference.expected());
        assertEquals("e", FamilyTest.assertRefusal(difference, TRAILING).culprit());
        assertIff(CALCULATOR, AS_WRITTEN.tokenizedBy(calculatorLexer::new), fused);
    }

    @Test
    void refusesToGuessUnknownShapes() {
        assertThrows(IllegalArgumentException.class, assertAdmits(CALCULATOR, "cos(x)")::run);
        Refutation refutation = assertThrows(Refutation.class, () -> assertRefuses(CALCULATOR, "cos(x)", SYNTAX, "("));
        assertInstanceOf(Gate.Admitted.class, refutation.verdict());
        Family calls = Family.of(List.of("cos(x)"));
        Family.Divergence<Expr> difference = assertCounterexample(CALCULATOR, AS_WRITTEN, calls, "cos(x)");
        assertInstanceOf(Gate.Admitted.class, difference.verdict());
        assertEquals(Optional.empty(), difference.expected());
        assertEquals(Optional.empty(), difference.actual());
        assertEquals(1, assertLanguage(CALCULATOR, "cos(x)"::equals, calls).admitted());
    }
}
