package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.Gate.Refused.Kind.*;
import static io.github.wacew.answerr.GateAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.wacew.answerr.Answer;
import io.github.wacew.answerr.Demands;
import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import io.github.wacew.answerr.Lexeme;
import io.github.wacew.answerr.Refutation;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.Token;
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
    void refusesAnUnterminatedStringAtTheEnd() {
        assertRefuses(JSON, "[1, \"abc", LEXICAL, "\"abc");
    }

    @Test
    void locatesTheCulpritInCodePointsAsAntlrDoes() {
        assertRefuses(JSON, "[\n\t\"😀\", ]", SYNTAX, 2, 6, "]");
    }

    @Test
    void readsEachChannelOnItsOwn() {
        Function<CharStream, JSONLexer> hiding = chars -> new JSONLexer(chars) {
            @Override
            public void skip() {
                setChannel(Token.HIDDEN_CHANNEL);
            }
        };
        Gate.Admitted<List<Lexeme>> numbers =
                assertTokens(Gate.lexer(hiding), "1 2", token(JSONLexer.NUMBER, "1"), token(JSONLexer.NUMBER, "2"));
        assertEquals(2, numbers.demands().tokens());
        Gate.Admitted<List<Lexeme>> spaces = assertTokens(
                Gate.lexer(hiding, Token.HIDDEN_CHANNEL),
                "1 2",
                token(JSONLexer.WS, " ").at(1, 1));
        assertEquals(1, spaces.demands().tokens());
    }

    @Test
    void acceptsATokenStreamOnlyWhenEveryTokenMatches() {
        String input = "\"😀\" 1\n-2";
        Gate<List<Lexeme>> lexer = Gate.lexer(chars -> {
            assertEquals(input, chars.toString());
            return new JSONLexer(chars);
        });
        Lexeme emoji = token(JSONLexer.STRING, "\"😀\"").at(1, 0);
        Lexeme one = token(JSONLexer.NUMBER, "1").at(1, 4);
        Lexeme two = token(JSONLexer.NUMBER, "-2").at(2, 0);
        assertTokens(lexer, input, emoji, one, two);
        assertTokens(lexer, input, emoji, token(JSONLexer.NUMBER, "1"), two);
        for (List<Lexeme> wrong : List.of(
                List.of(emoji, one),
                List.of(emoji, one, two, two),
                List.of(emoji, token(JSONLexer.STRING, "1"), two),
                List.of(emoji, token(JSONLexer.NUMBER, "2"), two),
                List.of(emoji, one.at(1, 5), two))) {
            Refutation refutation = assertThrows(
                    Refutation.class,
                    () -> assertTokens(lexer, input, Answer.of("tokens.json"), wrong.toArray(Lexeme[]::new)));
            assertEquals("tokens.json", refutation.claim());
        }
    }

    @Test
    void locatesTheClosingBracketAfterAnUnassignedCodePoint() {
        Refutation failure = assertThrows(
                Refutation.class, () -> JSON.certify("[\"\uD900\uDC00\", ]", Answer.of("unassigned.json")));
        assertEquals("unassigned.json", failure.claim());
        Gate.Refused<?> refusal = assertInstanceOf(Gate.Refused.class, failure.verdict());
        assertEquals(SYNTAX, refusal.kind());
        assertEquals("]", refusal.culprit());
        assertEquals(1, refusal.line());
        assertEquals(6, refusal.column());
    }

    @Test
    void rejectsNegativeCapacity() {
        assertThrows(IllegalArgumentException.class, () -> JSON.capacity(c -> c.tokens(-1)));
    }

    @Test
    void findsLeastNestingBeyondDepth() {
        Family nestings = Family.of(30, n -> "[".repeat(n + 1) + "]".repeat(n + 1));
        Family.Divergence<String> excess =
                assertCounterexample(JSON.capacity(c -> c.depth(10)), Optional::of, nestings, "[[[[[[]]]]]]");
        assertEquals(Optional.of(excess.input()), excess.expected());
        Gate.Refused<?> refusal = FamilyTest.assertRefusal(excess, CAPACITY);
        assertEquals(12, refusal.demands().depth());
        assertEquals(5, refusal.column());
    }

    @Test
    void checksShortNumbersAgainstTheRfc8259Syntax() {
        Family numbers = Family.words(List.of("0", "1", "-", ".", "e", "E", "+"), "", 5);
        String fraction = "(\\.[0-9]+)?([eE][+-]?[0-9]+)?";
        assertLanguage(JSON, Pattern.compile("-?(0|[1-9][0-9]*)" + fraction).asMatchPredicate(), numbers);
        Family.Divergence<String> leadingZero = numbers.checkLanguage(
                        JSON, Pattern.compile("-?[0-9]+" + fraction).asMatchPredicate())
                .divergence()
                .orElseThrow();
        assertEquals("00", leadingZero.input());
        assertTrue(leadingZero.expected().isPresent());
        Gate.Refused<?> refusal = FamilyTest.assertRefusal(leadingZero, TRAILING);
        assertEquals("0", refusal.culprit());
        assertEquals(1, refusal.column());
    }

    @Test
    void admitsDeepInputOnItsOwnStack() {
        assertEquals(
                200_000,
                assertAdmits(JSON, "[".repeat(100_000) + "]".repeat(100_000))
                        .demands()
                        .depth());
    }

    @Test
    void mapsOnTheGatesStackAndKeepsItsCapacity() {
        Gate<ParseTree> trees = Gate.of(JSONLexer::new, JSONParser::new, JSONParser::value, tree -> tree);
        assertValue(trees.map(JsonTest::height), "[".repeat(100_000) + "]".repeat(100_000), 200_001);
        assertRefuses(trees.capacity(c -> c.depth(2)).map(JsonTest::height), "[[1]]", CAPACITY, "[");
    }

    private static int height(ParseTree tree) {
        int height = 0;
        for (int i = 0; i < tree.getChildCount(); i++) {
            height = Math.max(height, height(tree.getChild(i)));
        }
        return height + 1;
    }
}
