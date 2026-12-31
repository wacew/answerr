package io.github.wacew.answerr;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.LongFunction;
import java.util.function.Predicate;
import org.checkerframework.checker.nullness.qual.Nullable;

public final class Family {

    private final long size;
    private final LongFunction<String> inputs;
    private final int parallelism;

    private Family(long size, LongFunction<String> inputs, int parallelism) {
        this.size = size;
        this.inputs = inputs;
        this.parallelism = parallelism;
    }

    public static Family of(List<String> inputs) {
        List<String> copy = List.copyOf(inputs);
        return new Family(copy.size(), index -> copy.get((int) index), 1);
    }

    public static Family of(int size, IntFunction<String> inputs) {
        Objects.requireNonNull(inputs, "inputs");
        if (size < 0) {
            throw new IllegalArgumentException("a family cannot have a negative size: " + size);
        }
        return new Family(size, index -> inputs.apply((int) index), 1);
    }

    public Family map(Function<? super String, String> transform) {
        return new Family(size, index -> transform.apply(inputs.apply(index)), parallelism);
    }

    public Family concat(Family other) {
        return new Family(
                Math.addExact(size, other.size),
                index -> index < size ? inputs.apply(index) : other.inputs.apply(index - size),
                Math.max(parallelism, other.parallelism));
    }

    @SafeVarargs
    public static Family product(List<String>... factors) {
        return product(" ", factors);
    }

    @SafeVarargs
    public static Family product(String separator, List<String>... factors) {
        List<Family> families = new ArrayList<>(factors.length);
        for (List<String> factor : factors) {
            families.add(of(factor));
        }
        return product(separator, families);
    }

    public static Family product(Family first, Family... rest) {
        return product(" ", first, rest);
    }

    public static Family product(String separator, Family first, Family... rest) {
        List<Family> factors = new ArrayList<>(rest.length + 1);
        factors.add(first);
        factors.addAll(List.of(rest));
        return product(separator, factors);
    }

    public Family repeat(int count) {
        return repeat(count, " ");
    }

    public Family repeat(int count, String separator) {
        Objects.requireNonNull(separator, "separator");
        if (count < 0) {
            throw new IllegalArgumentException("a family cannot repeat a negative number of times: " + count);
        }
        if (count == 0) {
            return new Family(1, index -> "", parallelism);
        }
        if (size == 0 || count == 1) {
            return this;
        }
        if (size == 1) {
            return map(input -> input + (separator + input).repeat(count - 1));
        }
        return combinations(separator, Collections.nCopies(count, this));
    }

    private static Family product(String separator, List<Family> factors) {
        if (factors.stream().anyMatch(factor -> factor.size == 0)) {
            return of(List.of());
        }
        return combinations(separator, factors);
    }

    private static Family combinations(String separator, List<Family> factors) {
        long size = 1;
        int parallelism = 1;
        for (Family factor : factors) {
            try {
                size = Math.multiplyExact(size, factor.size);
            } catch (ArithmeticException overflow) {
                throw new ArithmeticException("the combinations of these families are more than a long can count");
            }
            parallelism = Math.max(parallelism, factor.parallelism);
        }
        long total = size;
        return new Family(size, index -> combination(separator, factors, total, index), parallelism);
    }

    private static String combination(String separator, List<Family> factors, long stride, long index) {
        StringJoiner result = new StringJoiner(separator);
        for (Family factor : factors) {
            stride /= factor.size;
            result.add(factor.inputs.apply(index / stride % factor.size));
        }
        return result.toString();
    }

    public static Family words(String alphabet, int maxLength) {
        if (alphabet.isBlank()) {
            throw new IllegalArgumentException("the alphabet has no symbols");
        }
        return words(List.of(alphabet.strip().split("\\p{javaWhitespace}+")), " ", maxLength);
    }

    public static Family words(List<String> alphabet, String separator, int maxLength) {
        List<String> symbols = List.copyOf(alphabet);
        Objects.requireNonNull(separator, "separator");
        if (symbols.isEmpty()) {
            throw new IllegalArgumentException("the alphabet has no symbols");
        }
        if (maxLength < 0) {
            throw new IllegalArgumentException("the maximum length cannot be negative: " + maxLength);
        }
        HashSet<String> seen = new HashSet<>();
        for (String symbol : symbols) {
            if (!seen.add(symbol)) {
                throw new IllegalArgumentException("the alphabet repeats '" + symbol + "'");
            }
        }
        long size = 1;
        long count = 1;
        try {
            for (int length = 0; length < maxLength; length++) {
                count = Math.multiplyExact(count, symbols.size());
                size = Math.addExact(size, count);
            }
        } catch (ArithmeticException overflow) {
            throw new ArithmeticException("the words of up to " + maxLength + " symbols from an alphabet of "
                    + symbols.size() + " are more than a long can count");
        }
        return new Family(
                size,
                index -> {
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
                    return String.join(separator, word);
                },
                1);
    }

    public Family parallel() {
        return new Family(size, inputs, Runtime.getRuntime().availableProcessors());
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
        AtomicLong least = new AtomicLong(Long.MAX_VALUE);
        int parts = (int) Math.min(parallelism, Math.max(size, 1));
        if (parts == 1) {
            return combine(List.of(Stack.pool(Stack.LOOP, () -> sweep(gate, meaning, 0, size, least))));
        }
        List<CompletableFuture<Part<A>>> running = new ArrayList<>();
        for (int part = 0; part < parts; part++) {
            long from = size / parts * part + Math.min(part, size % parts);
            long to = from + size / parts + (part < size % parts ? 1 : 0);
            running.add(Stack.start(Stack.LOOP, () -> sweep(gate, meaning, from, to, least)));
        }
        return combine(running.stream().map(Stack::join).toList());
    }

    public Check<String> checkLanguage(Gate<?> gate, Predicate<? super String> language) {
        Objects.requireNonNull(gate, "gate");
        Objects.requireNonNull(language, "language");
        return check(
                gate.answering("acceptance"),
                input -> language.test(input) ? Optional.of("acceptance") : Optional.empty());
    }

    private <A> Part<A> sweep(Gate<A> gate, Meaning<A> meaning, long from, long to, AtomicLong least) {
        long admitted = 0;
        Demands peak = Demands.zero();
        long index = from;
        for (; index < to && index < least.get(); index++) {
            long position = index;
            try {
                String input = get(index);
                Gate.Verdict<A> verdict = gate.infer(input);
                Demands demands = verdict.demands();
                if (verdict instanceof Gate.Admitted<A>) {
                    admitted++;
                    peak = peak.max(demands);
                }
                Optional<Divergence<A>> divergence =
                        Stack.pool(demands, () -> compare(position, input, meaning.of(input), verdict));
                if (divergence.isPresent()) {
                    least.accumulateAndGet(index, Math::min);
                    return new Part<>(index - from + 1, admitted, peak, divergence, null);
                }
            } catch (RuntimeException | Error failure) {
                failure.addSuppressed(new AssertionError("while checking input #" + index));
                least.accumulateAndGet(index, Math::min);
                return new Part<>(index - from + 1, admitted, peak, Optional.empty(), failure);
            }
        }
        return new Part<>(index - from, admitted, peak, Optional.empty(), null);
    }

    private static <A> Check<A> combine(List<Part<A>> parts) {
        long queries = 0;
        long admitted = 0;
        Demands peak = Demands.zero();
        for (Part<A> part : parts) {
            queries += part.queries();
            admitted += part.admitted();
            peak = peak.max(part.peak());
            if (part.failure() instanceof RuntimeException failure) {
                throw failure;
            }
            if (part.failure() instanceof Error failure) {
                throw failure;
            }
            if (part.divergence().isPresent()) {
                return new Check<>(queries, admitted, peak, part.divergence());
            }
        }
        return new Check<>(queries, admitted, peak, Optional.empty());
    }

    private record Part<A>(
            long queries,
            long admitted,
            Demands peak,
            Optional<Divergence<A>> divergence,
            @Nullable Throwable failure) {}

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
            return Stack.pool(verdict.demands(), this::describe);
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
