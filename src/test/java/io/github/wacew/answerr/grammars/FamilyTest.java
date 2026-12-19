package io.github.wacew.answerr.grammars;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.wacew.answerr.Family;
import org.junit.jupiter.api.Test;

class FamilyTest {

    @Test
    void enumeratesWordsInShortlexOrder() {
        Family words = Family.words("a b", 2);
        assertEquals(7, words.size());
        assertEquals("", words.get(0));
        assertEquals("b", words.get(2));
        assertEquals("b a", words.get(5));
    }

    @Test
    void refusesFamiliesItCannotCount() {
        assertThrows(ArithmeticException.class, () -> Family.words("a b c d e f g h i j", 20));
        assertThrows(IllegalArgumentException.class, () -> Family.words(" ", 3));
        assertThrows(IllegalArgumentException.class, () -> Family.words("a b a", 3));
        assertThrows(
                IndexOutOfBoundsException.class, () -> Family.words("a b", 2).get(7));
    }
}
