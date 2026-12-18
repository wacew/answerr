package io.github.wacew.answerr;

import java.util.Objects;
import java.util.Optional;

public final class AppAssertions {

    private AppAssertions() {}

    public static <A> Gate.Admitted<A> assertAdmits(Gate<A> gate, String input) {
        return gate.certify(input, Answer.of("admission"));
    }

    public static <A> Gate.Admitted<A> assertAdmits(Gate<A> gate, String input, String expected) {
        Gate.Admitted<A> ticket = gate.certify(input, Answer.of(expected));
        String actual = render(ticket);
        if (!actual.equals(expected)) {
            throw new AssertionError(input + ": admitted as " + actual + ", expected " + expected);
        }
        return ticket;
    }

    public static <A> Gate.Admitted<A> assertAdmits(Gate<A> gate, String input, Meaning<A> meaning) {
        return gate.certify(input, meaning, Answer.of("admission"));
    }

    public static <A> Gate.Refused<A> assertRefuses(
            Gate<A> gate, String input, Gate.Refused.Kind kind, String culprit) {
        return switch (gate.infer(input)) {
            case Gate.Admitted<A> ticket ->
                throw new AssertionError(
                        input + ": admitted as " + render(ticket) + ", expected " + kind + " at '" + culprit + "'");
            case Gate.Refused<A> refused -> {
                if (refused.kind() != kind || !Objects.equals(refused.culprit(), culprit)) {
                    throw new AssertionError(input + ": expected " + kind + " at '" + culprit + "', got " + refused);
                }
                yield refused;
            }
        };
    }

    public static <A> Family.Check<A> assertIff(Gate<A> gate, Meaning<A> meaning, Family family) {
        Family.Check<A> check = family.check(gate, meaning);
        if (check.divergence().isPresent()) {
            throw new AssertionError(check.divergence().get());
        }
        return check;
    }

    public static <A> Family.Divergence<A> assertCounterexample(
            Gate<A> gate, Meaning<A> meaning, Family family, String input) {
        Optional<Family.Divergence<A>> divergence = family.check(gate, meaning).divergence();
        if (divergence.isEmpty() || !divergence.get().input().equals(input)) {
            throw new AssertionError("expected least counterexample " + input + ", got "
                    + divergence.map(String::valueOf).orElse("none"));
        }
        return divergence.get();
    }

    private static String render(Gate.Admitted<?> ticket) {
        return Stack.pool(ticket.demands().depth(), () -> String.valueOf(ticket.run()));
    }
}
