package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.SYNTAX;
import static io.github.wacew.answerr.GateAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.wacew.answerr.Expr;
import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import io.github.wacew.answerr.Precedence;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SignsTest {

    static final Precedence ANYWHERE =
            Precedence.lowestFirst().left("+", "-").prefix("-").left("*").prefix("!");

    static final Gate<Expr> SIGNS = Gate.of(SignsLexer::new, SignsParser::new, SignsParser::start, ANYWHERE::lower);

    @Test
    void lowersSignsThatLeadAChainOrAParenthesis() {
        assertAdmits(SIGNS, "- x * y + z", "((- (x * y)) + z)");
        assertAdmits(SIGNS, "! (x - y) * z", "((! (x - y)) * z)");
    }

    @Test
    void signsOnlyLeadAnExpression() {
        Family.Divergence<Expr> signs = assertCounterexample(SIGNS, ANYWHERE, Family.words("x - ( )", 3), "- - x");
        Expr negated = new Expr.Unary("-", new Expr.Atom("x"));
        assertEquals(Optional.of(new Expr.Unary("-", negated)), signs.expected());
        Gate.Refused<?> refusal = FamilyTest.assertRefusal(signs, SYNTAX);
        assertEquals("-", refusal.culprit());
        assertEquals(2, refusal.column());
    }
}
