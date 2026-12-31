package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static io.github.wacew.answerr.GateAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import java.util.List;
import java.util.function.Function;
import org.antlr.v4.runtime.LexerNoViableAltException;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.tree.ParseTree;
import org.junit.jupiter.api.Test;

class CatchingTest {

    static final Family WORDS = Family.words("a c d f ( )", 6)
            .concat(Family.of(List.of("a ( ".repeat(5_000) + "a c d" + " )".repeat(5_000))))
            .parallel();

    @Test
    void decidesARuleAlikeWhateverItCatches() {
        assertAlike(
                CatchingParser::inPlain,
                List.of(
                        CatchingParser::inRecovering,
                        CatchingParser::inRethrowing,
                        CatchingParser::inBroad,
                        CatchingTest::swallowing));
    }

    @Test
    void decidesAnEntryRuleAlikeWhenItRecoversOrRethrows() {
        assertAlike(CatchingParser::plain, List.of(CatchingParser::recovering, CatchingParser::rethrowing));
        assertRefuses(gate(CatchingParser::guarded), "a", SYNTAX, "<EOF>");
    }

    @Test
    void letsNoRuleHideAFailureOfTheLexer() {
        IllegalStateException exception = new IllegalStateException();
        Gate<String> throwing = failing(() -> {
            throw exception;
        });
        assertSame(exception, assertThrows(IllegalStateException.class, () -> throwing.infer("a x c d")));
        AssertionError error = new AssertionError();
        Gate<String> asserting = failing(() -> {
            throw error;
        });
        assertSame(error, assertThrows(AssertionError.class, () -> asserting.infer("a x c d")));
        assertRefuses(failing(() -> OverflowParser.fall(0)), "a x c d", STACK, "x");
    }

    private static Gate<String> failing(Runnable failure) {
        return Gate.of(
                chars -> new CatchingLexer(chars) {
                    @Override
                    public void notifyListeners(LexerNoViableAltException e) {
                        failure.run();
                    }
                },
                CatchingParser::new,
                CatchingParser::inBroad,
                ParseTree::getText);
    }

    private static ParserRuleContext swallowing(CatchingParser parser) {
        try {
            return parser.inPlain();
        } catch (RuntimeException swallowed) {
            return parser.getContext();
        }
    }

    private static void assertAlike(
            Function<CatchingParser, ParserRuleContext> plain,
            List<Function<CatchingParser, ParserRuleContext>> catching) {
        for (Function<CatchingParser, ParserRuleContext> rule : catching) {
            Gate<String> gate = gate(rule);
            assertLanguage(
                    gate,
                    word -> {
                        Gate.Verdict<String> verdict = gate(plain).infer(word);
                        assertEquals(outcome(verdict), outcome(gate.infer(word)), word);
                        return verdict instanceof Gate.Admitted<String>;
                    },
                    WORDS);
        }
    }

    private static Gate<String> gate(Function<CatchingParser, ParserRuleContext> rule) {
        return Gate.of(CatchingLexer::new, CatchingParser::new, rule, ParseTree::getText);
    }

    private static List<Object> outcome(Gate.Verdict<String> verdict) {
        return switch (verdict) {
            case Gate.Admitted<String> ticket -> List.of(ticket.run(), ticket.demands());
            case Gate.Refused<String> refused ->
                List.of(refused.kind(), refused.line(), refused.column(), refused.culprit(), refused.demands());
        };
    }
}
