package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.CAPACITY;
import static io.github.wacew.answerr.GateAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.wacew.answerr.Gate;
import org.antlr.v4.runtime.tree.ParseTree;
import org.junit.jupiter.api.Test;

class ConflictTest {

    static final Gate<String> CONFLICT =
            Gate.of(ConflictLexer::new, ConflictParser::new, ConflictParser::start, ParseTree::getText);

    @Test
    void distinguishesAResolvedConflictFromAnAmbiguity() {
        assertEquals(0, assertAdmits(CONFLICT, "p x y y z").demands().ambiguities());
        assertEquals(1, assertAdmits(CONFLICT, "p x y z").demands().ambiguities());
        Gate<String> unambiguous = CONFLICT.capacity(c -> c.ambiguities(0));
        assertAdmits(unambiguous, "p x y y z");
        assertRefuses(unambiguous, "p x y z", CAPACITY, "x");
    }
}
