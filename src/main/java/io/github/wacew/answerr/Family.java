package io.github.wacew.answerr;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.function.LongFunction;

public final class Family {

    private final long size;
    private final LongFunction<String> inputs;

    private Family(long size, LongFunction<String> inputs) {
        this.size = size;
        this.inputs = inputs;
    }

    public static Family of(List<String> inputs) {
        List<String> copy = List.copyOf(inputs);
        return new Family(copy.size(), index -> copy.get((int) index));
    }

    public static Family of(int size, IntFunction<String> inputs) {
        Objects.requireNonNull(inputs, "inputs");
        if (size < 0) {
            throw new IllegalArgumentException("a family cannot have a negative size: " + size);
        }
        return new Family(size, index -> inputs.apply((int) index));
    }

    public static Family words(String alphabet, int maxLength) {
        if (alphabet.isBlank()) {
            throw new IllegalArgumentException("the alphabet has no symbols");
        }
        if (maxLength < 0) {
            throw new IllegalArgumentException("the maximum length cannot be negative: " + maxLength);
        }
        List<String> symbols = List.of(alphabet.strip().split("\\p{javaWhitespace}+"));
        HashSet<String> seen = new HashSet<>();
        for (String symbol : symbols) {
            if (!seen.add(symbol)) {
                throw new IllegalArgumentException("the alphabet repeats '" + symbol + "'");
            }
        }
        long size = 0;
        long count = 1;
        try {
            for (int length = 0; length <= maxLength; length++) {
                size = Math.addExact(size, count);
                if (length < maxLength) {
                    count = Math.multiplyExact(count, symbols.size());
                }
            }
        } catch (ArithmeticException overflow) {
            throw new ArithmeticException("the words of up to " + maxLength + " tokens over " + symbols.size()
                    + " symbols are more than a long can count");
        }
        return new Family(size, index -> {
            long rest = index;
            long words = 1;
            int length = 0;
            while (rest >= words) {
                rest -= words;
                words *= symbols.size();
                length++;
            }
            String[] word = new String[length];
            for (int i = length - 1; i >= 0; i--) {
                word[i] = symbols.get((int) (rest % symbols.size()));
                rest /= symbols.size();
            }
            return String.join(" ", word);
        });
    }

    public long size() {
        return size;
    }

    public String get(long index) {
        Objects.checkIndex(index, size);
        return inputs.apply(index);
    }

    public <A> Check<A> check(Gate<A> gate, Meaning<A> meaning) {
        Objects.requireNonNull(gate, "gate");
        Objects.requireNonNull(meaning, "meaning");
        return Stack.pool(Stack.LOOP, () -> sweep(gate, meaning));
    }

    private <A> Check<A> sweep(Gate<A> gate, Meaning<A> meaning) {
        long admitted = 0;
        Demands peak = Demands.zero();
        for (long index = 0; index < size; index++) {
            long position = index;
            String input = get(index);
            Gate.Verdict<A> verdict = gate.infer(input);
            Demands demands = verdict.demands();
            if (verdict instanceof Gate.Admitted<A>) {
                admitted++;
                peak = peak.max(demands);
            }
            Optional<Divergence<A>> divergence = Stack.pool(
                    Math.max(demands.tokens() + 1, demands.depth()),
                    () -> compare(position, input, meaning.of(input), verdict));
            if (divergence.isPresent()) {
                return new Check<>(index + 1, admitted, peak, divergence);
            }
        }
        return new Check<>(size, admitted, peak, Optional.empty());
    }

    private static <A> Optional<Divergence<A>> compare(
            long index, String input, Optional<A> expected, Gate.Verdict<A> verdict) {
        return switch (verdict) {
            case Gate.Refused<A> refused when expected.isEmpty() && source(refused.kind()) -> Optional.empty();
            case Gate.Admitted<A> ticket
            when expected.isPresent() -> {
                A value = ticket.run();
                yield expected.get().equals(value)
                        ? Optional.empty()
                        : Optional.of(new Divergence<>(index, input, expected, Optional.of(value), verdict));
            }
            default -> Optional.of(new Divergence<>(index, input, expected, Optional.empty(), verdict));
        };
    }

    private static boolean source(Gate.Refused.Kind kind) {
        return switch (kind) {
            case LEXICAL, SYNTAX, TRAILING -> true;
            case CAPACITY, STACK -> false;
        };
    }

    public record Check<A>(long queries, long admitted, Demands peak, Optional<Divergence<A>> divergence) {}

    public record Divergence<A>(
            long index, String input, Optional<A> expected, Optional<A> actual, Gate.Verdict<A> verdict) {
        @Override
        public String toString() {
            return Stack.pool(
                    Math.max(verdict.demands().tokens() + 1, verdict.demands().depth()), this::describe);
        }

        private String describe() {
            String got;
            if (verdict instanceof Gate.Refused<A> refused) {
                got = (expected.isPresent()
                                ? "got "
                                : switch (refused.kind()) {
                                    case CAPACITY -> "but the grammar accepts it and only the capacity refuses it: ";
                                    case STACK -> "but the gate could not decide it: ";
                                    case LEXICAL, SYNTAX, TRAILING -> "got ";
                                })
                        + refused;
            } else if (actual.isEmpty()) {
                got = "but the gate admits it";
            } else {
                got = "got " + actual.get()
                        + (verdict.demands().ambiguities() > 0 ? ", which ANTLR picked among ambiguous parses" : "");
            }
            return "'" + input + "' (#" + index + "): expected "
                    + expected.map(String::valueOf).orElse("a refusal") + ", " + got;
        }
    }
}
