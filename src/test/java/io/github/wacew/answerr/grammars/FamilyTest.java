package io.github.wacew.answerr.grammars;

import static io.github.wacew.answerr.GateAssertions.assertIff;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.wacew.answerr.Expr;
import io.github.wacew.answerr.Family;
import io.github.wacew.answerr.Gate;
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

class FamilyTest {

    @Test
    void enumeratesWordsInShortlexOrder() {
        Family words = Family.words("a b", 2);
        List<String> expected = List.of("", "a", "b", "a a", "a b", "b a", "b b");
        assertEquals(expected.size(), words.size());
        for (int index = 0; index < expected.size(); index++) {
            assertEquals(expected.get(index), words.get(index));
        }
    }

    @Test
    void buildsWordsFromTheRepetitionsOfTheirAlphabet() {
        for (List<String> alphabet : List.of(List.of("a"), List.of("a", "b"), List.of("a", "b", "c"))) {
            for (String separator : List.of(" ", "")) {
                Family repetitions = Family.of(List.of());
                for (int length = 0; length <= 4; length++) {
                    repetitions = repetitions.concat(Family.of(alphabet).repeat(length, separator));
                    assertEquals(inputs(Family.words(alphabet, separator, length)), inputs(repetitions));
                }
            }
        }
    }

    @Test
    void combinesFactorsVaryingTheLastFastest() {
        Family letters = Family.of(List.of("a", "b"));
        Family digits = Family.of(List.of("1", "2", "3"));
        assertEquals(
                List.of("a1!", "a2!", "a3!", "b1!", "b2!", "b3!"),
                inputs(Family.product("", letters, digits, Family.of(List.of("!")))));
        assertEquals(List.of(), inputs(Family.product(letters, Family.of(List.of()), digits)));
    }

    private static List<String> inputs(Family family) {
        return LongStream.range(0, family.size()).mapToObj(family::get).toList();
    }

    @Test
    void rejectsInvalidFamiliesAndIndices() {
        assertThrows(ArithmeticException.class, () -> Family.words("a b c d e f g h i j", 20));
        assertThrows(IllegalArgumentException.class, () -> Family.words(" ", 3));
        assertThrows(IllegalArgumentException.class, () -> Family.words("a b a", 3));
        assertThrows(NullPointerException.class, () -> Family.of(List.of("a")).repeat(2, null));
        assertThrows(
                IndexOutOfBoundsException.class, () -> Family.words("a b", 2).get(7));
    }

    @Test
    void throwsTheOriginalFailureAndNotesItsInput() {
        IllegalStateException failure = new IllegalStateException();
        Family inputs = Family.of(List.of("x"));
        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> assertIff(
                                CalculatorTest.CALCULATOR,
                                input -> {
                                    throw failure;
                                },
                                inputs)));
        assertEquals(1, failure.getSuppressed().length);
    }

    static void assertInterpretations(Family.Divergence<Expr> difference, Expr expected, Expr actual) {
        assertEquals(Optional.of(expected), difference.expected(), difference.input());
        assertEquals(Optional.of(actual), difference.actual(), difference.input());
        Gate.Admitted<?> ticket = assertInstanceOf(Gate.Admitted.class, difference.verdict(), difference.input());
        assertEquals(actual, ticket.run(), difference.input());
    }

    static Gate.Refused<?> assertRefusal(Family.Divergence<?> difference, Gate.Refused.Kind kind) {
        Gate.Refused<?> refusal = assertInstanceOf(Gate.Refused.class, difference.verdict(), difference.input());
        assertEquals(kind, refusal.kind(), difference.input());
        assertEquals(Optional.empty(), difference.actual(), difference.input());
        return refusal;
    }
}
