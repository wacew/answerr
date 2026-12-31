package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static io.github.wacew.answerr.GateAssertions.*;

import io.github.wacew.answerr.Gate;
import org.antlr.v4.runtime.tree.ParseTree;
import org.junit.jupiter.api.Test;

class FeedbackTest {

    static final Gate<String> FEEDBACK =
            Gate.of(FeedbackLexer::new, FeedbackParser::new, FeedbackParser::start, ParseTree::getText);

    @Test
    void letsAParserActionGuideTheTokensItHasYetToRead() {
        assertAdmits(FEEDBACK, "shout ab CD");
        assertRefuses(FEEDBACK, "shout AB CD", LEXICAL, "A");
    }
}
