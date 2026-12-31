package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static io.github.wacew.answerr.GateAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.wacew.answerr.Demands;
import io.github.wacew.answerr.Gate;
import java.util.List;
import org.antlr.v4.runtime.tree.ParseTree;
import org.junit.jupiter.api.Test;

class TinycTest {

    static final Gate<String> TINYC =
            Gate.of(tinycLexer::new, tinycParser::new, tinycParser::statement, ParseTree::getText);

    @Test
    void lookaheadGrowsWithTheComparedSum() {
        assertEquals(2, assertAdmits(TINYC, "a < b;").demands().lookahead());
        assertEquals(6, assertAdmits(TINYC, "a + b + c < d;").demands().lookahead());
    }

    @Test
    void measuresTheDanglingElse() {
        String input = "if (a) if (b) c; else d;";
        Demands expected = new Demands(13, 8, 13, 2, 22, 1);
        assertEquals(expected, assertAdmits(TINYC, input).demands());
        assertEquals(
                expected, assertAdmits(TINYC.capacity(c -> expected), input).demands());
        Demands unlimited = Demands.unlimited();
        for (Demands limit : List.of(unlimited.fullContext(1), unlimited.transitions(21), unlimited.ambiguities(0))) {
            Gate.Refused<String> refusal = assertRefuses(TINYC.capacity(c -> limit), input, CAPACITY, "if");
            assertEquals(expected, refusal.demands(), limit::toString);
        }
    }
}
