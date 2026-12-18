package io.github.wacew.answerr;

import java.util.Optional;

public interface Meaning<A> {

    Optional<A> of(String input);
}
