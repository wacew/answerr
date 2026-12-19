package io.github.wacew.answerr;

import java.util.Objects;
import java.util.Optional;

public final class GateAssertions {

    private GateAssertions() {}

    public static <A> Gate.Admitted<A> assertAdmits(Gate<A> gate, String input) {
        return gate.certify(input, Answer.of(input));
    }

    public static <A> Gate.Admitted<A> assertAdmits(Gate<A> gate, String input, String expected) {
        return assertAdmits(gate, input, expected, Answer.of(input));
    }

    public static <A> Gate.Admitted<A> assertAdmits(
            Gate<A> gate, String input, String expected, Answer<?, False> certificate) {
        Gate.Admitted<A> ticket = gate.certify(input, certificate);
        String actual = render(ticket);
        if (!actual.equals(expected)) {
            throw Refutation.of(
                    input, "expected " + expected + ", but the gate admits it as " + actual, ticket, certificate);
        }
        return ticket;
    }

    public static <A> Gate.Admitted<A> assertAdmits(Gate<A> gate, String input, Meaning<A> meaning) {
        return gate.certify(input, meaning, Answer.of(input));
    }

    public static <A> Gate.Refused<A> assertRefuses(
            Gate<A> gate, String input, Gate.Refused.Kind kind, String culprit) {
        return assertRefuses(gate, input, kind, culprit, Answer.of(input));
    }

    public static <A> Gate.Refused<A> assertRefuses(
            Gate<A> gate, String input, Gate.Refused.Kind kind, String culprit, Answer<?, False> certificate) {
        Objects.requireNonNull(certificate, "certificate");
        Gate.Verdict<A> verdict = gate.infer(input);
        if (verdict instanceof Gate.Refused<A> refused
                && refused.kind() == kind
                && Objects.equals(refused.culprit(), culprit)) {
            return refused;
        }
        String actual = verdict instanceof Gate.Admitted<A> ? "but the gate admits it" : "got " + verdict;
        throw Refutation.of(input, "expected " + kind + " at '" + culprit + "', " + actual, verdict, certificate);
    }

    public static <A> Family.Check<A> assertIff(Gate<A> gate, Meaning<A> meaning, Family family) {
        Family.Check<A> check = family.check(gate, meaning);
        if (check.divergence().isPresent()) {
            throw new AssertionError(
                    "least counterexample " + check.divergence().get());
        }
        return check;
    }

    public static <A> Family.Divergence<A> assertCounterexample(
            Gate<A> gate, Meaning<A> meaning, Family family, String input) {
        Optional<Family.Divergence<A>> divergence = family.check(gate, meaning).divergence();
        if (divergence.isEmpty()) {
            throw new AssertionError("expected '" + input + "' as the least counterexample, but the gate and the"
                    + " meaning agree on all " + family.size() + " inputs");
        }
        if (!divergence.get().input().equals(input)) {
            throw new AssertionError(
                    "expected '" + input + "' as the least counterexample, but it is " + divergence.get());
        }
        return divergence.get();
    }

    private static String render(Gate.Admitted<?> ticket) {
        return Stack.pool(ticket.demands().depth(), () -> String.valueOf(ticket.run()));
    }
}
