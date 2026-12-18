package io.github.wacew.answerr;

import java.util.function.Function;

public interface Answer<G, B> {

    B apply(Function<? super G, ? extends B> continuation);

    static <G, B> Answer<G, B> of(G witness) {
        return continuation -> continuation.apply(witness);
    }

    default <H> Answer<H, B> map(Function<? super G, ? extends H> next) {
        return continuation -> apply(witness -> continuation.apply(next.apply(witness)));
    }

    default <H> Answer<H, B> flatMap(Function<? super G, ? extends Answer<H, B>> next) {
        return continuation -> apply(witness -> next.apply(witness).apply(continuation));
    }
}
