package io.github.wacew.answerr;

import java.util.Optional;
import org.checkerframework.checker.nullness.qual.NonNull;

public interface Meaning<A> {

    Optional<A> of(String input);

    static <A> Meaning<A> always(@NonNull A value) {
        Optional<A> meaning = Optional.of(value);
        return input -> meaning;
    }
}
