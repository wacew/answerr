package io.github.wacew.answerr;

import java.util.Optional;

public interface Meaning<A> {

    Optional<A> of(String input);

    static <A> Meaning<A> always(A value) {
        Optional<A> meaning = Optional.of(value);
        return input -> meaning;
    }
}
