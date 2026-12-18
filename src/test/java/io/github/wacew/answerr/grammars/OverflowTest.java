package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.AppAssertions.*;
import static io.github.wacew.answerr.Gate.Refused.Kind.*;

import io.github.wacew.answerr.Gate;
import org.antlr.v4.runtime.tree.ParseTree;
import org.junit.jupiter.api.Test;

class OverflowTest {

    static final Gate<String> OVERFLOW =
            Gate.of(OverflowLexer::new, OverflowParser::new, OverflowParser::start, ParseTree::getText);

    @Test
    void refusesAnActionThatExhaustsTheStack() {
        assertRefuses(OVERFLOW, "x", STACK, "<EOF>");
    }
}
