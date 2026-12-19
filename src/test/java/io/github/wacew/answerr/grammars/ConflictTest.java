package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.GateAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.wacew.answerr.Gate;
import org.antlr.v4.runtime.tree.ParseTree;
import org.junit.jupiter.api.Test;

class ConflictTest {

    static final Gate<String> CONFLICT =
            Gate.of(ConflictLexer::new, ConflictParser::new, ConflictParser::start, ParseTree::getText);

    @Test
    void countsOnlyRealAmbiguities() {
        assertEquals(0, assertAdmits(CONFLICT, "p x y y z").demands().ambiguities());
        assertEquals(1, assertAdmits(CONFLICT, "p x y z").demands().ambiguities());
    }
}
