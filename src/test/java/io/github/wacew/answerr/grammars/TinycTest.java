package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static io.github.wacew.answerr.GateAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.wacew.answerr.Demands;
import io.github.wacew.answerr.Gate;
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
        assertEquals(
                new Demands(13, 8, 13, 2, 22, 1),
                assertAdmits(TINYC, "if (a) if (b) c; else d;").demands());
        assertRefuses(TINYC.capacity(c -> c.ambiguities(0)), "if (a) if (b) c; else d;", CAPACITY, "if");
    }

    @Test
    void fullContextWorkGrowsQuadraticallyWithNestedElse() {
        assertEquals(
                63,
                assertAdmits(TINYC, "if (a) ".repeat(4) + "b; else c;")
                        .demands()
                        .transitions());
        assertEquals(
                959,
                assertAdmits(TINYC, "if (a) ".repeat(20) + "b; else c;")
                        .demands()
                        .transitions());
    }
}
