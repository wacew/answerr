package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.GateAssertions.*;

import io.github.wacew.answerr.Expr;
import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import io.github.wacew.answerr.Precedence;
import java.util.List;
import org.junit.jupiter.api.Test;

class NotationTest {

    static final Precedence TABLE = Precedence.lowestFirst()
            .mixfix("if", "_", "then", "_", "else", "_")
            .mixfix("_", "?", "_", ":", "_")
            .left("+", "-")
            .left("*")
            .prefix("-")
            .postfix("!")
            .mixfix("_", "[", "_", "]")
            .mixfix("_", "(", "_", ")");

    static final Gate<Expr> NOTATION =
            Gate.of(NotationLexer::new, NotationParser::new, NotationParser::start, TABLE::lower);

    @Test
    void implementsItsTable() {
        assertIff(NOTATION, TABLE, Family.words("x - ! ( ) [ ]", 5).parallel());
        assertIff(NOTATION, TABLE, Family.words("x ? : -", 6).parallel());
        assertIff(NOTATION, TABLE, Family.words("if then else x", 6).parallel());
        assertIff(
                NOTATION,
                TABLE,
                Family.of(List.of("x * if a then b else c ? d : e", "f(a ? b : c)[d]", "- if a then b else c !")));
    }

    @Test
    void keepsEveryOperandInItsHole() {
        assertAdmits(NOTATION, "- f(x)[y]!", "(- (((f ( x )) [ y ]) !))");
        assertAdmits(NOTATION, "a ? b ? c : d : e ? f : g", "(a ? (b ? c : d) : (e ? f : g))");
        assertAdmits(NOTATION, "x * if a then b else c ? d : e", "(x * (if a then b else (c ? d : e)))");
    }

    @Test
    void bindsPostfixTighterThanPrefix() {
        Precedence loose =
                Precedence.lowestFirst().left("+", "-").left("*").postfix("!").prefix("-");
        Family.Divergence<Expr> signs = assertCounterexample(NOTATION, loose, Family.words("x - !", 3), "- x !");
        Expr x = new Expr.Atom("x");
        FamilyTest.assertInterpretations(
                signs, new Expr.Postfix("!", new Expr.Unary("-", x)), new Expr.Unary("-", new Expr.Postfix("!", x)));
    }
}
