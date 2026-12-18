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
import org.antlr.v4.runtime.tree.ParseTree;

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
        long rules = parser.apply(new CommonTokenStream(new ListTokenSource(List.of())))
                .getRuleNames()
                .length;
        return new Gate<>(
                lexer,
                (tokens, setup) -> {
                    P recognizer = parser.apply(tokens);
                    setup.accept(recognizer);
                    C tree = rule.apply(recognizer);
                    return new Parse<>(tree, () -> lowering.apply(tree));
                },
                rules,
                Demands.unlimited());
    }

    public Demands capacity() {
        return capacity;
    }

    public Gate<A> capacity(UnaryOperator<Demands> adjust) {
        return new Gate<>(lexer, entry, rules, Objects.requireNonNull(adjust.apply(capacity), "capacity"));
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
        } catch (Stop stop) {
            Meter meter = new Meter(capacity);
            meter.count(tokens);
            return refuse(chars, stop, meter);
        }
        long bound = Math.min(rules * tokens.getNumberOfOnChannelTokens(), Stack.MOST);
        for (long stack = Math.min(bound, Stack.START); ; stack = Math.min(bound, stack * 16)) {
            Verdict<A> verdict = decide(chars, tokens, stack, stack == bound);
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
        throw refute(input, verdict.toString(), verdict, certificate);
    }

    public Admitted<A> certify(String input, Meaning<A> meaning, Answer<?, False> certificate) {
        Objects.requireNonNull(meaning, "meaning");
        Objects.requireNonNull(certificate, "certificate");
        Verdict<A> verdict = infer(input);
        Demands demands = verdict.demands();
        String mismatch = Stack.pool(Math.max(demands.tokens() + 1, demands.depth()), () -> {
            Optional<A> expected = meaning.of(input);
            if (verdict instanceof Admitted<A> ticket) {
                A actual = ticket.run();
                if (expected.isPresent() && expected.get().equals(actual)) {
                    return null;
                }
                return "admitted as " + actual + " but means "
                        + expected.map(String::valueOf).orElse("nothing");
            }
            return verdict + " but means " + expected.map(String::valueOf).orElse("nothing");
        });
        if (mismatch == null && verdict instanceof Admitted<A> ticket) {
            return ticket;
        }
        throw refute(input, mismatch, verdict, certificate);
    }

    private static Refutation refute(String input, String reason, Verdict<?> verdict, Answer<?, False> certificate) {
        certificate.apply(claim -> {
            throw new Refutation(input, reason, verdict, claim);
        });
        return new Refutation(input, reason, verdict, null);
    }

    private Verdict<A> decide(CharStream chars, CommonTokenStream tokens, long stack, boolean last) {
        try {
            return Stack.supply(stack, () -> attempt(chars, tokens, stack, last));
        } catch (Stack.Unavailable unavailable) {
            tokens.seek(0);
            return exhausted(chars, tokens, unavailable.getMessage());
        } catch (StackOverflowError overflow) {
            return exhausted(chars, tokens, "stack overflow even on a larger stack");
        }
    }

    private Verdict<A> exhausted(CharStream chars, CommonTokenStream tokens, String reason) {
        Meter meter = new Meter(capacity);
        meter.count(tokens);
        return refuse(chars, new Stop(Refused.Kind.STACK, tokens.LT(1), reason), meter);
    }

    private Verdict<A> attempt(CharStream chars, CommonTokenStream tokens, long stack, boolean last) {
        tokens.seek(0);
        Meter meter = new Meter(capacity);
        meter.count(tokens);
        try {
            Parse<A> parse = entry.parse(tokens, parser -> {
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
                        Refused.Kind.TRAILING, next, "extraneous input '" + next.getText() + "' expecting <EOF>");
            }
            meter.tree(parse.tree());
            meter.verify();
            return new Admitted<>(parse.tree(), meter.demands(), parse.run());
        } catch (Stop stop) {
            return refuse(chars, stop, meter);
        } catch (Deeper deeper) {
            return null;
        }
    }

    private static <A> Refused<A> refuse(CharStream chars, Stop stop, Meter meter) {
        return new Refused<>(
                stop.kind,
                slice(chars, 0, stop.start - 1).strip(),
                stop.culprit,
                slice(chars, stop.stop + 1, chars.size() - 1).strip(),
                stop.reason,
                meter.demands());
    }

    private static String slice(CharStream chars, int start, int stop) {
        int from = Math.max(0, start);
        int to = Math.min(chars.size() - 1, stop);
        return from > to ? "" : chars.getText(Interval.of(from, to));
    }

    public sealed interface Verdict<A> {
        Demands demands();
    }

    public static final class Admitted<A> implements Verdict<A> {

        private final ParseTree plan;
        private final Demands demands;
        private final Supplier<A> machine;

        private Admitted(ParseTree plan, Demands demands, Supplier<A> machine) {
            this.plan = plan;
            this.demands = demands;
            this.machine = machine;
        }

        public ParseTree plan() {
            return plan;
        }

        public Demands demands() {
            return demands;
        }

        public A run() {
            return Stack.supply(demands.depth(), machine);
        }

        @Override
        public String toString() {
            return "admitted with " + demands;
        }
    }

    public record Refused<A>(Kind kind, String prefix, String culprit, String suffix, String reason, Demands demands)
            implements Verdict<A> {

        public enum Kind {
            LEXICAL,
            SYNTAX,
            TRAILING,
            CAPACITY,
            STACK
        }

        @Override
        public String toString() {
            return kind + " at '" + culprit + "' after '" + prefix + "': " + reason;
        }
    }

    private interface Entry<A> {
        Parse<A> parse(TokenStream tokens, Consumer<Parser> setup);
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
            this(kind, token.getStartIndex(), token.getStopIndex(), token.getText(), reason);
        }
    }

    static final class Deeper extends RuntimeException {

        Deeper() {
            super(null, null, false, false);
        }
    }
}
