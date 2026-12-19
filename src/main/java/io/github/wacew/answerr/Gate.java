package io.github.wacew.answerr;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.DefaultErrorStrategy;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.LexerNoViableAltException;
import org.antlr.v4.runtime.ListTokenSource;
import org.antlr.v4.runtime.Parser;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStream;
import org.antlr.v4.runtime.misc.Interval;

public final class Gate<A> {

    private final Function<CharStream, ? extends Lexer> lexer;
    private final Entry<A> entry;
    private final long rules;
    private final Demands capacity;

    private Gate(Function<CharStream, ? extends Lexer> lexer, Entry<A> entry, long rules, Demands capacity) {
        this.lexer = lexer;
        this.entry = entry;
        this.rules = rules;
        this.capacity = capacity;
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
        long rules = parser.apply(new CommonTokenStream(new ListTokenSource(List.of())))
                .getRuleNames()
                .length;
        return new Gate<>(
                lexer,
                (input, tokens, setup) -> {
                    P recognizer = parser.apply(tokens);
                    setup.accept(recognizer);
                    C tree = rule.apply(recognizer);
                    return new Parse<>(
                            tree,
                            () -> returned(
                                    lowering.apply(tree),
                                    "the lowering",
                                    input,
                                    "; ANTLR visitors return null for rules they do not override"));
                },
                rules,
                Demands.unlimited());
    }

    public <B> Gate<B> map(Function<? super A, ? extends B> next) {
        Objects.requireNonNull(next, "next");
        return new Gate<>(
                lexer,
                (input, tokens, setup) -> {
                    Parse<A> parse = entry.parse(input, tokens, setup);
                    return new Parse<>(
                            parse.tree(),
                            () -> returned(next.apply(parse.run().get()), "the function given to map", input, ""));
                },
                rules,
                capacity);
    }

    public Demands capacity() {
        return capacity;
    }

    public Gate<A> capacity(UnaryOperator<Demands> adjust) {
        return new Gate<>(
                lexer,
                entry,
                rules,
                Objects.requireNonNull(adjust.apply(capacity), "the capacity function returned null"));
    }

    public Verdict<A> infer(String input) {
        CharStream chars = CharStreams.fromString(input);
        Lexer scanner = lexer.apply(chars);
        scanner.removeErrorListeners();
        scanner.addErrorListener(new BaseErrorListener() {
            @Override
            public void syntaxError(
                    Recognizer<?, ?> recognizer,
                    Object symbol,
                    int line,
                    int column,
                    String message,
                    RecognitionException e) {
                int start = e instanceof LexerNoViableAltException failure
                        ? failure.getStartIndex()
                        : scanner._tokenStartCharIndex;
                throw new Stop(Refused.Kind.LEXICAL, start, chars.index(), slice(chars, start, chars.index()), message);
            }
        });
        CommonTokenStream tokens = new CommonTokenStream(scanner);
        try {
            tokens.fill();
        } catch (RuntimeException | StackOverflowError failure) {
            int start = scanner._tokenStartCharIndex;
            String culprit = slice(chars, start, chars.index());
            Stop stop = switch (failure) {
                case Stop thrown -> thrown;
                case StackOverflowError overflow ->
                    new Stop(
                            Refused.Kind.STACK,
                            start,
                            chars.index(),
                            culprit,
                            "the lexer overflows the stack, so a lexer action or predicate may recurse"
                                    + " without end");
                default ->
                    new Stop(
                            Refused.Kind.LEXICAL,
                            start,
                            chars.index(),
                            culprit,
                            Objects.requireNonNullElse(failure.getMessage(), failure.toString()));
            };
            Meter meter = new Meter(capacity, chars);
            meter.count(tokens);
            return refuse(chars, stop, meter);
        }
        long bound = Math.min(rules * tokens.getNumberOfOnChannelTokens(), Stack.MOST);
        for (long stack = Math.min(bound, Stack.START); ; stack = Math.min(bound, stack * Stack.GROWTH)) {
            Verdict<A> verdict = decide(input, chars, tokens, stack, stack == bound);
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
        String mismatch = Stack.pool(Math.max(demands.tokens() + 1, demands.depth()), () -> {
            Optional<A> expected = meaning.of(input);
            if (!(verdict instanceof Admitted<A> ticket)) {
                return expected.map(value -> "expected " + value + ", got " + verdict)
                        .orElse(verdict + "; the meaning refuses it too");
            }
            if (expected.isEmpty()) {
                return "the meaning refuses it, but the gate admits it";
            }
            A actual = ticket.run();
            return expected.get().equals(actual)
                    ? null
                    : "expected " + expected.get() + ", but the gate admits it as " + actual;
        });
        if (mismatch == null && verdict instanceof Admitted<A> ticket) {
            return ticket;
        }
        throw Refutation.of(input, mismatch, verdict, certificate);
    }

    private Verdict<A> decide(String input, CharStream chars, CommonTokenStream tokens, long stack, boolean last) {
        try {
            return Stack.supply(stack, () -> attempt(input, chars, tokens, stack, last));
        } catch (Stack.Unavailable unavailable) {
            tokens.seek(0);
            return exhausted(chars, tokens, unavailable.getMessage());
        } catch (StackOverflowError overflow) {
            return exhausted(
                    chars,
                    tokens,
                    "the stack overflows even after a retry on a larger one, "
                            + "so an action or a predicate may recurse without end");
        }
    }

    private Verdict<A> exhausted(CharStream chars, CommonTokenStream tokens, String reason) {
        Meter meter = new Meter(capacity, chars);
        meter.count(tokens);
        return refuse(chars, new Stop(Refused.Kind.STACK, tokens.LT(1), reason), meter);
    }

    private Verdict<A> attempt(String input, CharStream chars, CommonTokenStream tokens, long stack, boolean last) {
        tokens.seek(0);
        Meter meter = new Meter(capacity, chars);
        meter.count(tokens);
        try {
            Parse<A> parse = entry.parse(input, tokens, parser -> {
                parser.removeErrorListeners();
                parser.addErrorListener(new BaseErrorListener() {
                    @Override
                    public void syntaxError(
                            Recognizer<?, ?> recognizer,
                            Object symbol,
                            int line,
                            int column,
                            String message,
                            RecognitionException e) {
                        Token culprit = symbol instanceof Token token ? token : parser.getCurrentToken();
                        throw new Stop(Refused.Kind.SYNTAX, culprit, message);
                    }
                });
                parser.setErrorHandler(new DefaultErrorStrategy());
                parser.setBuildParseTree(true);
                meter.attach(parser, stack, last);
            });
            Token next = tokens.LT(1);
            if (next.getType() != Token.EOF) {
                throw new Stop(
                        Refused.Kind.TRAILING, next, "input continues after a complete " + meter.rule(parse.tree()));
            }
            meter.tree(parse.tree());
            meter.verify();
            return new Admitted<>(meter.demands(), parse.run());
        } catch (Stop stop) {
            return refuse(chars, stop, meter);
        } catch (Deeper deeper) {
            return null;
        }
    }

    private static <A> Refused<A> refuse(CharStream chars, Stop stop, Meter meter) {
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
                meter.demands());
    }

    private static <T> T returned(T value, String stage, String input, String hint) {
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
        private Supplier<A> machine;
        private A answer;

        private Admitted(Demands demands, Supplier<A> machine) {
            this.demands = demands;
            this.machine = machine;
        }

        public Demands demands() {
            return demands;
        }

        public synchronized A run() {
            if (machine != null) {
                answer = Stack.supply(demands.depth(), machine);
                machine = null;
            }
            return answer;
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
        Parse<A> parse(String input, TokenStream tokens, Consumer<Parser> setup);
    }

    private record Parse<A>(ParserRuleContext tree, Supplier<A> run) {}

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
