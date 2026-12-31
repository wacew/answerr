package io.github.wacew.answerr.grammars;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.wacew.answerr.Expr;
import io.github.wacew.answerr.Precedence;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PrecedenceTest {

    @Test
    void readsANonassociativeLevelOnlyOnce() {
        Precedence comparison = Precedence.lowestFirst().nonassoc("==").left("+");
        assertEquals(Optional.empty(), comparison.of("a == b == c"));
        assertEquals(Optional.empty(), comparison.of("a == b + c == d"));
        Expr grouped = comparison.of("a == (b == c)").orElseThrow();
        Expr inner = new Expr.Binary("==", new Expr.Atom("b"), new Expr.Atom("c"));
        assertEquals(new Expr.Binary("==", new Expr.Atom("a"), inner), grouped);
        assertEquals("(a == (b == c))", grouped.toString());
    }

    @Test
    void extendsAPrefixOperandOverHigherLevels() {
        Expr power = CalculatorTest.MATH.of("x ^ - y ^ z").orElseThrow();
        Expr exponent = new Expr.Binary("^", new Expr.Atom("y"), new Expr.Atom("z"));
        assertEquals(new Expr.Binary("^", new Expr.Atom("x"), new Expr.Unary("-", exponent)), power);
        assertEquals("(x ^ (- (y ^ z)))", power.toString());
    }

    @Test
    void refusesTemplatesItCouldNotReadOneWay() {
        Precedence table = Precedence.lowestFirst().left("?");
        assertThrows(IllegalArgumentException.class, () -> table.mixfix("_", "?", "_", ":", "_"));
        assertThrows(IllegalArgumentException.class, () -> table.mixfix("[", "_", "_", "]"));
        assertThrows(IllegalArgumentException.class, () -> table.mixfix("(", "_", ")"));
    }

    @Test
    void readsTheLongestSymbolThatAParenthesisStarts() {
        Precedence bananas = Precedence.lowestFirst().left("+").mixfix("(|", "_", "|)");
        Expr x = new Expr.Atom("x");
        assertEquals(Optional.of(new Expr.Mixfix(List.of("(|", "_", "|)"), List.of(x))), bananas.of("(|x|)"));
        assertEquals(Optional.of(x), bananas.of("(x)"));
    }

    @Test
    void recognizesSupplementaryLetterOperatorsAtWordBoundaries() {
        Precedence italic = Precedence.lowestFirst().left("𝑥");
        assertEquals(Optional.of(new Expr.Atom("y𝑥z")), italic.of("y𝑥z"));
        assertEquals(
                Optional.of(new Expr.Binary("𝑥", new Expr.Atom("y"), new Expr.Atom("z"))),
                italic.of("y\u2003𝑥\u2003z"));
    }
}
