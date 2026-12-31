package io.github.wacew.answerr;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.DefaultErrorStrategy;
import org.antlr.v4.runtime.InputMismatchException;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.LexerNoViableAltException;
import org.antlr.v4.runtime.Parser;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStream;
import org.antlr.v4.runtime.Vocabulary;
import org.antlr.v4.runtime.misc.Interval;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public final class Gate<A> {

    private final Function<CharStream, ? extends Lexer> lexer;
    private final Entry<A> entry;
    private final Demands capacity;
    private final BiFunction<Lexer, RuntimeException, @Nullable Interval> rejection;

    private Gate(
            Function<CharStream, ? extends Lexer> lexer,
            Entry<A> entry,
            Demands capacity,
            BiFunction<Lexer, RuntimeException, @Nullable Interval> rejection) {
        this.lexer = lexer;
        this.entry = entry;
        this.capacity = capacity;
        this.rejection = rejection;
    }

    public static Gate<List<Lexeme>> lexer(Function<CharStream, ? extends Lexer> lexer) {
        return lexer(lexer, Token.DEFAULT_CHANNEL);
    }

    public static Gate<List<Lexeme>> lexer(Function<CharStream, ? extends Lexer> lexer, int channel) {
        return new Gate<>(
                lexer,
                (input, tokens, meter, stack) -> {
                    meter.lexerOnly(channel);
                    tokens.fill();
                    return () -> tokens.getTokens().stream()
                            .filter(token -> token.getChannel() == channel && token.getType() != Token.EOF)
                            .map(Lexeme::of)
                            .toList();
                },
                Demands.unlimited(),
                (scanner, failure) -> null);
    }

    public static <P extends Parser, C extends ParserRuleContext, A> Gate<A> of(
            Function<CharStream, ? extends Lexer> lexer,
            Function<TokenStream, P> parser,
            Function<P, C> rule,
            Function<C, A> lowering) {
        Objects.requireNonNull(lexer, "lexer");
        Objects.requireNonNull(parser, "parser");
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(lowering, "lowering");
        return new Gate<>(
                lexer,
                (input, tokens, meter, stack) -> {
                    P recognizer = parser.apply(tokens);
                    setup(recognizer, meter, stack);
                    C tree = returned(enter(rule, recognizer), "the entry rule", input, "");
                    String[] rules = recognizer.getRuleNames();
                    Token next = tokens.LT(1);
                    if (next.getType() != Token.EOF) {
                        throw meter.halt(new Stop(
                                Refused.Kind.TRAILING,
                                next,
                                "input continues after a complete " + rules[tree.getRuleIndex()]));
                    }
                    meter.tree(tree, rules);
                    return () -> returned(
                            lowering.apply(tree),
                            "the lowering",
                            input,
                            "; ANTLR visitors return null for rules they do not override");
                },
                Demands.unlimited(),
                (scanner, failure) -> null);
    }

    public <B> Gate<B> map(Function<? super A, ? extends B> next) {
        Objects.requireNonNull(next, "next");
        return new Gate<>(
                lexer,
                (input, tokens, meter, stack) -> {
                    Supplier<@NonNull A> run = entry.read(input, tokens, meter, stack);
                    return () -> returned(next.apply(run.get()), "the function given to map", input, "");
                },
                capacity,
                rejection);
    }

    <B> Gate<B> answering(@NonNull B answer) {
        return new Gate<>(
                lexer,
                (input, tokens, meter, stack) -> {
                    entry.read(input, tokens, meter, stack);
                    return () -> answer;
                },
                capacity,
                rejection);
    }

    public Demands capacity() {
        return capacity;
    }

    public Gate<A> capacity(UnaryOperator<Demands> adjust) {
        return new Gate<>(
                lexer,
                entry,
                Objects.requireNonNull(adjust.apply(capacity), "the capacity function returned null"),
                rejection);
    }

    public Gate<A> lexicalErrors(Class<? extends RuntimeException> type) {
        return lexicalErrors(type, (scanner, failure) -> consumed(scanner));
    }

    public <E extends RuntimeException> Gate<A> lexicalErrors(Class<E> type, Function<? super E, Interval> span) {
        return lexicalErrors(type, (scanner, failure) -> span.apply(failure));
    }

    public <E extends RuntimeException> Gate<A> lexicalErrors(
            Class<E> type, BiFunction<? super Lexer, ? super E, Interval> span) {
        Objects.requireNonNull(type, "type");
        return new Gate<>(lexer, entry, capacity, (scanner, failure) -> {
            if (!type.isInstance(failure)) {
                return rejection.apply(scanner, failure);
            }
            Interval interval = span.apply(scanner, type.cast(failure));
            Objects.checkFromToIndex(
                    interval.a, interval.b + 1, scanner.getInputStream().size());
            return interval;
        });
    }

    public Verdict<A> infer(String input) {
        Inference inference = new Inference(input);
        for (long stack = Stack.START; ; stack = Math.min(Stack.MOST, stack * Stack.GROWTH)) {
            Verdict<A> verdict = inference.decide(stack);
            if (verdict != null) {
                return verdict;
            }
        }
    }

    public Admitted<A> certify(String input, Answer<?, False> certificate) {
        Objects.requireNonNull(certificate, "certificate");
        Verdict<A> verdict = infer(input);
        if (verdict instanceof Admitted<A> ticket) {
            return ticket;
        }
        throw Refutation.of(input, verdict.toString(), verdict, certificate);
    }

    public Admitted<A> certify(String input, Meaning<A> meaning, Answer<?, False> certificate) {
        Objects.requireNonNull(meaning, "meaning");
        Objects.requireNonNull(certificate, "certificate");
        Verdict<A> verdict = infer(input);
        Demands demands = verdict.demands();
        if (!(verdict instanceof Admitted<A> ticket)) {
            String reason = Stack.pool(
                    demands,
                    () -> meaning.of(input)
                            .map(value -> "expected " + value + ", got " + verdict)
                            .orElse(verdict + "; the meaning refuses it too"));
            throw Refutation.of(input, reason, verdict, certificate);
        }
        String mismatch = Stack.pool(demands, () -> {
            Optional<A> expected = meaning.of(input);
            if (expected.isEmpty()) {
                return "the meaning refuses it, but the gate admits it";
            }
            A actual = ticket.run();
            return expected.get().equals(actual)
                    ? null
                    : "expected " + expected.get() + ", but the gate admits it as " + actual;
        });
        if (mismatch != null) {
            throw Refutation.of(input, mismatch, verdict, certificate);
        }
        return ticket;
    }

    private static <P extends Parser, C> C enter(Function<P, C> rule, P parser) {
        try {
            return rule.apply(parser);
        } catch (RecognitionException failure) {
            parser.setContext((ParserRuleContext) failure.getCtx());
            throw reported(parser, failure);
        }
    }

    static RecognitionException reported(Parser parser, RecognitionException failure) {
        parser.getErrorHandler().reportError(parser, failure);
        return failure;
    }

    private static void setup(Parser parser, Meter meter, long stack) {
        parser.removeErrorListeners();
        parser.addErrorListener(new BaseErrorListener() {
            @Override
            public void syntaxError(
                    Recognizer<?, ?> recognizer,
                    @Nullable Object symbol,
                    int line,
                    int column,
                    String message,
                    @Nullable RecognitionException e) {
                Token culprit = symbol instanceof Token token ? token : parser.getCurrentToken();
                throw meter.halt(new Stop(Refused.Kind.SYNTAX, culprit, message));
            }
        });
        parser.setErrorHandler(new DefaultErrorStrategy() {
            @Override
            protected Token singleTokenDeletion(Parser recognizer) {
                throw reported(recognizer, new InputMismatchException(recognizer));
            }

            @Override
            public void recover(Parser recognizer, RecognitionException failure) {
                throw reported(recognizer, failure);
            }

            @Override
            public Token recoverInline(Parser recognizer) {
                singleTokenInsertion(recognizer);
                throw reported(
                        recognizer,
                        nextTokensContext == null
                                ? new InputMismatchException(recognizer)
                                : new InputMismatchException(recognizer, nextTokensState, nextTokensContext));
            }
        });
        parser.setBuildParseTree(true);
        meter.attach(parser, stack);
    }

    private Tokens tokens(CharStream chars, Meter meter) {
        Lexer scanner = lexer.apply(chars);
        scanner.removeErrorListeners();
        scanner.addErrorListener(new BaseErrorListener() {
            @Override
            public void syntaxError(
                    Recognizer<?, ?> recognizer,
                    @Nullable Object symbol,
                    int line,
                    int column,
                    String message,
                    @Nullable RecognitionException e) {
                Interval span = e instanceof LexerNoViableAltException failure
                        ? Interval.of(failure.getStartIndex(), chars.index())
                        : consumed(scanner);
                throw meter.halt(stop(Refused.Kind.LEXICAL, span, chars, message));
            }
        });
        return new Tokens(scanner, chars, meter);
    }

    private final class Tokens extends CommonTokenStream {

        private final Lexer scanner;
        private final CharStream chars;
        private final Meter meter;
        private @Nullable Stop overflow;

        private Tokens(Lexer scanner, CharStream chars, Meter meter) {
            super(scanner);
            this.scanner = scanner;
            this.chars = chars;
            this.meter = meter;
        }

        @Override
        protected int fetch(int count) {
            int first = size();
            try {
                return super.fetch(count);
            } catch (StackOverflowError exhausted) {
                overflow = stop(
                        Refused.Kind.STACK,
                        consumed(scanner),
                        chars,
                        "the lexer overflows the stack, so a lexer action or predicate may recurse without end");
                throw meter.halt(exhausted);
            } catch (Stop stop) {
                throw stop;
            } catch (RuntimeException failure) {
                Interval span = rejection.apply(scanner, failure);
                if (span == null && failure instanceof RecognitionException) {
                    span = consumed(scanner);
                }
                throw meter.halt(
                        span == null
                                ? failure
                                : stop(
                                        Refused.Kind.LEXICAL,
                                        span,
                                        chars,
                                        Objects.requireNonNullElse(failure.getMessage(), failure.toString())));
            } catch (Error failure) {
                throw meter.halt(failure);
            } finally {
                for (int index = first; index < size(); index++) {
                    meter.count(get(index));
                }
            }
        }
    }

    private static Interval consumed(Lexer scanner) {
        CharStream chars = scanner.getInputStream();
        int start = Math.max(0, scanner._tokenStartCharIndex);
        return Interval.of(start, Math.min(chars.size() - 1, Math.max(start, chars.index() - 1)));
    }

    private static Stop stop(Refused.Kind kind, Interval span, CharStream chars, String reason) {
        return new Stop(kind, span.a, span.b, slice(chars, span.a, span.b), reason);
    }

    private final class Inference {

        private final String input;
        private final CharStream chars;
        private @MonotonicNonNull Tokens tokens;
        private @MonotonicNonNull Meter meter;

        private Inference(String input) {
            this.input = input;
            chars = CharStreams.fromString(input);
        }

        private @Nullable Verdict<A> decide(long stack) {
            try {
                return Stack.supply(stack, () -> attempt(stack));
            } catch (Stack.Unavailable unavailable) {
                return exhausted(unavailable.getMessage());
            } catch (StackOverflowError overflow) {
                return exhausted("the stack overflows even after a retry on a larger one, "
                        + "so an action or a predicate may recurse without end");
            }
        }

        private Verdict<A> exhausted(String reason) {
            Demands demands = meter == null ? Demands.zero() : meter.demands();
            if (tokens != null && tokens.overflow != null) {
                return refuse(chars, tokens.overflow, demands);
            }
            Stop stop = tokens == null || tokens.index() < 0
                    ? new Stop(Refused.Kind.STACK, 0, -1, "", reason)
                    : new Stop(Refused.Kind.STACK, tokens.get(tokens.index()), reason);
            return refuse(chars, stop, demands);
        }

        private @Nullable Verdict<A> attempt(long stack) {
            chars.seek(0);
            meter = new Meter(capacity, chars);
            tokens = tokens(chars, meter);
            try {
                Supplier<@NonNull A> run = entry.read(input, tokens, meter, stack);
                meter.verify();
                return new Admitted<>(meter.demands(), tokens.scanner.getVocabulary(), run);
            } catch (RuntimeException | Error failure) {
                Throwable halt = meter.halted();
                if (halt instanceof Stop stop) {
                    return refuse(chars, stop, meter.demands());
                }
                if (halt instanceof Deeper) {
                    return null;
                }
                meter.proceed();
                throw failure;
            }
        }
    }

    private static <A> Refused<A> refuse(CharStream chars, Stop stop, Demands demands) {
        String before = slice(chars, 0, stop.start - 1);
        int newline = before.lastIndexOf('\n');
        return new Refused<>(
                stop.kind,
                (int) before.chars().filter(c -> c == '\n').count() + 1,
                before.codePointCount(newline + 1, before.length()),
                before.strip(),
                stop.culprit,
                slice(chars, stop.stop + 1, chars.size() - 1).strip(),
                stop.reason,
                demands);
    }

    private static <T> @NonNull T returned(T value, String stage, String input, String hint) {
        if (value == null) {
            String source = Refutation.source(input);
            throw new NullPointerException(
                    stage + " returned null" + (source.isEmpty() ? "" : " for " + source) + hint);
        }
        return value;
    }

    static String slice(CharStream chars, int start, int stop) {
        int from = Math.max(0, start);
        int to = Math.min(chars.size() - 1, stop);
        return from > to ? "" : chars.getText(Interval.of(from, to));
    }

    public sealed interface Verdict<A> {
        Demands demands();
    }

    public static final class Admitted<A> implements Verdict<A> {

        private final Demands demands;
        private final Vocabulary vocabulary;
        private Supplier<CompletableFuture<@NonNull A>> start;

        private Admitted(Demands demands, Vocabulary vocabulary, Supplier<@NonNull A> machine) {
            this.demands = demands;
            this.vocabulary = vocabulary;
            start = () -> {
                CompletableFuture<@NonNull A> answer = Stack.once(demands, machine);
                start = () -> answer;
                return answer;
            };
        }

        public Demands demands() {
            return demands;
        }

        public @NonNull A run() {
            CompletableFuture<@NonNull A> answer;
            synchronized (this) {
                answer = start.get();
            }
            return Stack.join(answer);
        }

        String describe(Lexeme lexeme) {
            String name = vocabulary.getSymbolicName(lexeme.type());
            return lexeme.describe(name == null ? vocabulary.getDisplayName(lexeme.type()) : name);
        }

        @Override
        public String toString() {
            return "admitted with " + demands;
        }
    }

    public record Refused<A>(
            Kind kind,
            int line,
            int column,
            String prefix,
            String culprit,
            String suffix,
            String reason,
            Demands demands)
            implements Verdict<A> {

        public Refused {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(prefix, "prefix");
            Objects.requireNonNull(culprit, "culprit");
            Objects.requireNonNull(suffix, "suffix");
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(demands, "demands");
            if (line < 1 || column < 0) {
                throw new IllegalArgumentException(
                        "lines count from 1 and columns from 0, so " + line + ":" + column + " is no position");
            }
        }

        public enum Kind {
            LEXICAL,
            SYNTAX,
            TRAILING,
            CAPACITY,
            STACK
        }

        @Override
        public String toString() {
            return kind + " at " + line + ":" + column + " '" + culprit + "': " + reason;
        }
    }

    private interface Entry<A> {
        Supplier<@NonNull A> read(String input, CommonTokenStream tokens, Meter meter, long stack);
    }

    static final class Stop extends RuntimeException {

        final Refused.Kind kind;
        final int start;
        final int stop;
        final String culprit;
        final String reason;

        Stop(Refused.Kind kind, int start, int stop, String culprit, String reason) {
            super(reason, null, false, false);
            this.kind = kind;
            this.start = start;
            this.stop = stop;
            this.culprit = culprit;
            this.reason = reason;
        }

        Stop(Refused.Kind kind, Token token, String reason) {
            this(
                    kind,
                    token.getStartIndex(),
                    token.getStopIndex(),
                    Objects.requireNonNullElse(token.getText(), ""),
                    reason);
        }
    }

    static final class Deeper extends RuntimeException {

        Deeper() {
            super(null, null, false, false);
        }
    }
}
