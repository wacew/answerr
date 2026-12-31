package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static io.github.wacew.answerr.GateAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import java.util.List;
import java.util.Optional;
import org.antlr.v4.runtime.tree.ParseTree;
import org.junit.jupiter.api.Test;

class OverflowTest {

    static final Gate<String> OVERFLOW =
            Gate.of(OverflowLexer::new, OverflowParser::new, OverflowParser::start, ParseTree::getText);

    @Test
    void refusesAnActionThatExhaustsTheStack() {
        assertRefuses(OVERFLOW, "x", STACK, "<EOF>");
    }

    @Test
    void neverTakesTheStackForRefusal() {
        Family.Divergence<String> difference =
                assertCounterexample(OVERFLOW, input -> Optional.empty(), Family.of(List.of("x")), "x");
        assertEquals(Optional.empty(), difference.expected());
        assertEquals("<EOF>", FamilyTest.assertRefusal(difference, STACK).culprit());
    }

    @Test
    void decidesRulesThatAnActionNestsWithoutConsumingInput() {
        for (int levels : new int[] {0, 4095, 4096}) {
            Gate<String> nested =
                    Gate.of(OverflowLexer::new, OverflowParser::new, parser -> parser.nest(levels), ParseTree::getText);
            assertEquals(levels + 1L, assertAdmits(nested, "", "").demands().depth());
        }
    }
}
