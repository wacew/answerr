package io.github.wacew.answerr;

import io.github.wacew.answerr.Gate.Refused.Kind;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.checkerframework.checker.nullness.qual.NonNull;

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

    public static <A> Gate.Admitted<A> assertValue(Gate<A> gate, String input, @NonNull A expected) {
        return assertValue(gate, input, expected, Answer.of(input));
    }

    public static <A> Gate.Admitted<A> assertValue(
            Gate<A> gate, String input, @NonNull A expected, Answer<?, False> certificate) {
        return gate.certify(input, Meaning.always(expected), certificate);
    }

    public static Lexeme token(int type, String text) {
        return new Lexeme(type, text);
    }

    public static Gate.Admitted<List<Lexeme>> assertTokens(Gate<List<Lexeme>> gate, String input, Lexeme... expected) {
        return assertTokens(gate, input, Answer.of(input), expected);
    }

    public static Gate.Admitted<List<Lexeme>> assertTokens(
            Gate<List<Lexeme>> gate, String input, Answer<?, False> certificate, Lexeme... expected) {
        Gate.Admitted<List<Lexeme>> ticket = gate.certify(input, certificate);
        List<Lexeme> actual = ticket.run();
        for (int i = 0; i < Math.max(expected.length, actual.size()); i++) {
            if (i < expected.length && i < actual.size() && expected[i].matches(actual.get(i))) {
                continue;
            }
            String wanted = i < expected.length ? ticket.describe(expected[i]) : "<EOF>";
            String got = i < actual.size() ? ticket.describe(actual.get(i)) : "<EOF>";
            throw Refutation.of(
                    input, "token " + (i + 1) + ": expected " + wanted + ", got " + got, ticket, certificate);
        }
        return ticket;
    }

    public static <A> Gate.Refused<A> assertRefuses(Gate<A> gate, String input, Kind kind) {
        return assertRefuses(gate, input, kind, Answer.of(input));
    }

    public static <A> Gate.Refused<A> assertRefuses(
            Gate<A> gate, String input, Kind kind, Answer<?, False> certificate) {
        return refusal(gate, input, kind, "", refused -> true, certificate);
    }

    public static <A> Gate.Refused<A> assertRefuses(Gate<A> gate, String input, Kind kind, String culprit) {
        return assertRefuses(gate, input, kind, culprit, Answer.of(input));
    }

    public static <A> Gate.Refused<A> assertRefuses(
            Gate<A> gate, String input, Kind kind, String culprit, Answer<?, False> certificate) {
        return refusal(
                gate,
                input,
                kind,
                " at '" + culprit + "'",
                refused -> refused.culprit().equals(culprit),
                certificate);
    }

    public static <A> Gate.Refused<A> assertRefuses(Gate<A> gate, String input, Kind kind, int line, int column) {
        return assertRefuses(gate, input, kind, line, column, Answer.of(input));
    }

    public static <A> Gate.Refused<A> assertRefuses(
            Gate<A> gate, String input, Kind kind, int line, int column, Answer<?, False> certificate) {
        return refusal(
                gate,
                input,
                kind,
                " at " + line + ":" + column,
                refused -> refused.line() == line && refused.column() == column,
                certificate);
    }

    public static <A> Gate.Refused<A> assertRefuses(
            Gate<A> gate, String input, Kind kind, int line, int column, String culprit) {
        return assertRefuses(gate, input, kind, line, column, culprit, Answer.of(input));
    }

    public static <A> Gate.Refused<A> assertRefuses(
            Gate<A> gate, String input, Kind kind, int line, int column, String culprit, Answer<?, False> certificate) {
        return refusal(
                gate,
                input,
                kind,
                " at " + line + ":" + column + " '" + culprit + "'",
                refused -> refused.line() == line
                        && refused.column() == column
                        && refused.culprit().equals(culprit),
                certificate);
    }

    private static <A> Gate.Refused<A> refusal(
            Gate<A> gate,
            String input,
            Kind kind,
            String detail,
            Predicate<Gate.Refused<A>> matches,
            Answer<?, False> certificate) {
        Objects.requireNonNull(certificate, "certificate");
        Gate.Verdict<A> verdict = gate.infer(input);
        if (verdict instanceof Gate.Refused<A> refused && refused.kind() == kind && matches.test(refused)) {
            return refused;
        }
        String actual = verdict instanceof Gate.Admitted<A> ? "but the gate admits it" : "got " + verdict;
        throw Refutation.of(input, "expected " + kind + detail + ", " + actual, verdict, certificate);
    }

    public static <A> Family.Check<A> assertIff(Gate<A> gate, Meaning<A> meaning, Family family) {
        return agreed(family.check(gate, meaning));
    }

    public static Family.Check<String> assertLanguage(Gate<?> gate, Predicate<? super String> language, Family family) {
        return agreed(family.checkLanguage(gate, language));
    }

    private static <A> Family.Check<A> agreed(Family.Check<A> check) {
        if (check.divergence().isPresent()) {
            Family.Divergence<A> divergence = check.divergence().get();
            String message = switch (divergence.verdict()) {
                case Gate.Refused<A> refused when refused.kind() == Gate.Refused.Kind.STACK -> "check inconclusive at ";
                case Gate.Refused<A> refused
                when refused.kind() == Gate.Refused.Kind.CAPACITY
                        && divergence.expected().isPresent() -> "capacity exceeded at ";
                default -> "least counterexample ";
            };
            throw new AssertionError(message + divergence);
        }
        return check;
    }

    public static <A> Family.Divergence<A> assertCounterexample(
            Gate<A> gate, Meaning<A> meaning, Family family, String input) {
        Optional<Family.Divergence<A>> divergence = family.check(gate, meaning).divergence();
        if (divergence.isEmpty()) {
            throw new AssertionError("expected '" + input + "' as the least counterexample, but the gate and the"
                    + " meaning agree on every input of the family");
        }
        if (!divergence.get().input().equals(input)) {
            throw new AssertionError(
                    "expected '" + input + "' as the least counterexample, but it is " + divergence.get());
        }
        return divergence.get();
    }

    private static String render(Gate.Admitted<?> ticket) {
        return Stack.pool(ticket.demands(), () -> String.valueOf(ticket.run()));
    }
}
