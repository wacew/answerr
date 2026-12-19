package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static io.github.wacew.answerr.GateAssertions.*;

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
        assertCounterexample(OVERFLOW, input -> Optional.empty(), Family.of(List.of("x")), "x");
    }
}
