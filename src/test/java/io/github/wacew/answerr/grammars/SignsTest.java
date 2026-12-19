package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.GateAssertions.*;

import io.github.wacew.answerr.Expr;
import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import io.github.wacew.answerr.Precedence;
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
        assertCounterexample(SIGNS, ANYWHERE, Family.words("x - ( )", 3), "- - x");
    }
}
