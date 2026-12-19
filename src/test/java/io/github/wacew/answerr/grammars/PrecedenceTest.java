package io.github.wacew.answerr.grammars;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.wacew.answerr.Expr;
import io.github.wacew.answerr.Precedence;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PrecedenceTest {

    @Test
    void readsANonassociativeLevelOnlyOnce() {
        Precedence comparison = Precedence.lowestFirst().nonassoc("==").left("+");
        assertEquals(Optional.empty(), comparison.of("a == b == c"));
        assertEquals(Optional.empty(), comparison.of("a == b + c == d"));
        assertEquals(
                "(a == (b == c))", String.valueOf(comparison.of("a == (b == c)").orElseThrow()));
    }

    @Test
    void extendsAPrefixOperandOverHigherLevels() {
        assertEquals(
                "(x ^ (- (y ^ z)))",
                String.valueOf(CalculatorTest.MATH.of("x ^ - y ^ z").orElseThrow()));
    }

    @Test
    void keepsAlphanumericOperatorsWholeInEveryPlane() {
        Precedence italic = Precedence.lowestFirst().left("𝑥");
        assertEquals(Optional.of(new Expr.Atom("y𝑥z")), italic.of("y𝑥z"));
        assertEquals(
                Optional.of(new Expr.Binary("𝑥", new Expr.Atom("y"), new Expr.Atom("z"))),
                italic.of("y\u2003𝑥\u2003z"));
    }
}
