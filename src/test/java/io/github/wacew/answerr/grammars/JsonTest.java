package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.AppAssertions.*;
import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.wacew.answerr.Demands;
import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import java.util.Optional;
import org.antlr.v4.runtime.tree.ParseTree;
import org.junit.jupiter.api.Test;

class JsonTest {

    static final Gate<String> JSON = Gate.of(JSONLexer::new, JSONParser::new, JSONParser::value, ParseTree::getText);

    @Test
    void measuresDemands() {
        assertEquals(
                new Demands(9, 6, 2, 0, 0, 0),
                assertAdmits(JSON, "{\"a\": [1, 2]}", "{\"a\":[1,2]}").demands());
    }

    @Test
    void refusesBeyondCapacity() {
        assertRefuses(JSON.capacity(c -> c.lookahead(1)), "{}", CAPACITY, "{");
        assertRefuses(JSON.capacity(c -> c.tokens(3)), "[1, 2]", CAPACITY, "2");
    }

    @Test
    void refusesTheSourceBeforeTheCapacity() {
        assertRefuses(JSON.capacity(c -> c.tokens(3)), "[1, 2", SYNTAX, "<EOF>");
    }

    @Test
    void refusesAnUnterminatedStringAtTheEnd() {
        assertRefuses(JSON, "[1, \"abc", LEXICAL, "\"abc");
    }

    @Test
    void rejectsNegativeCapacity() {
        assertThrows(IllegalArgumentException.class, () -> JSON.capacity(c -> c.tokens(-1)));
    }

    @Test
    void findsLeastNestingBeyondDepth() {
        Family nestings = Family.of(30, n -> "[".repeat(n + 1) + "]".repeat(n + 1));
        assertCounterexample(JSON.capacity(c -> c.depth(10)), Optional::of, nestings, "[[[[[[]]]]]]");
    }

    @Test
    void admitsDeepInputOnItsOwnStack() {
        assertEquals(
                200_000,
                assertAdmits(JSON, "[".repeat(100_000) + "]".repeat(100_000))
                        .demands()
                        .depth());
    }
}
