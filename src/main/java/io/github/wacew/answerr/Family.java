package io.github.wacew.answerr;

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

    public static Family of(int size, IntFunction<String> inputs) {
        if (size < 0) {
            throw new IllegalArgumentException("size < 0: " + size);
        }
        return new Family(size, index -> inputs.apply((int) index));
    }

    public static Family words(String alphabet, int maxLength) {
        if (alphabet.isBlank()) {
            throw new IllegalArgumentException("empty alphabet");
        }
        if (maxLength < 0) {
            throw new IllegalArgumentException("maxLength < 0: " + maxLength);
        }
        List<String> symbols = List.of(alphabet.strip().split("\\s+"));
        long size = 0;
        long count = 1;
        for (int length = 0; length <= maxLength; length++) {
            size = Math.addExact(size, count);
            if (length < maxLength) {
                count = Math.multiplyExact(count, symbols.size());
            }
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
        return Stack.pool(Stack.LOOP, () -> sweep(gate, meaning));
    }

    private <A> Check<A> sweep(Gate<A> gate, Meaning<A> meaning) {
        long admitted = 0;
        for (long index = 0; index < size; index++) {
            String input = get(index);
            Optional<A> expected = meaning.of(input);
            Gate.Verdict<A> verdict = gate.infer(input);
            Optional<A> actual = Optional.empty();
            boolean agrees = expected.isEmpty();
            if (verdict instanceof Gate.Admitted<A> ticket) {
                Optional<A> value =
                        Optional.of(Objects.requireNonNull(ticket.run(), "lowering returned null for " + input));
                actual = value;
                agrees = Stack.supply(ticket.demands().depth(), () -> expected.equals(value));
                admitted++;
            }
            if (!agrees) {
                return new Check<>(
                        index + 1, admitted, Optional.of(new Divergence<>(index, input, expected, actual, verdict)));
            }
        }
        return new Check<>(size, admitted, Optional.empty());
    }

    public record Check<A>(long queries, long admitted, Optional<Divergence<A>> divergence) {}

    public record Divergence<A>(
            long index, String input, Optional<A> expected, Optional<A> actual, Gate.Verdict<A> verdict) {
        @Override
        public String toString() {
            return input + " (#" + index + "): expected "
                    + expected.map(String::valueOf).orElse("refusal") + ", got "
                    + actual.map(String::valueOf).orElseGet(verdict::toString);
        }
    }
}
