package io.github.wacew.answerr;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Supplier;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.NoViableAltException;
import org.antlr.v4.runtime.Parser;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStream;
import org.antlr.v4.runtime.atn.ATN;
import org.antlr.v4.runtime.atn.AmbiguityInfo;
import org.antlr.v4.runtime.atn.DecisionInfo;
import org.antlr.v4.runtime.atn.ParserATNSimulator;
import org.antlr.v4.runtime.atn.PredictionContextCache;
import org.antlr.v4.runtime.atn.PredictionMode;
import org.antlr.v4.runtime.atn.ProfilingATNSimulator;
import org.antlr.v4.runtime.dfa.DFA;
import org.antlr.v4.runtime.tree.ErrorNode;
import org.antlr.v4.runtime.tree.ParseTreeListener;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.checkerframework.checker.nullness.qual.Nullable;

final class Meter {

    private static final Supplier<String> NOTHING = () -> "";

    private final Demands capacity;
    private final CharStream chars;
    private boolean lexerOnly;
    private int channel = Token.DEFAULT_CHANNEL;
    private long tokens;
    private long depth;
    private long deepest;
    private long lookahead;
    private long fullContext;
    private long transitions;
    private long ambiguities;
    private @Nullable Excess excess;
    private @Nullable Throwable halt;

    private record Excess(Token token, String reason) {}

    Meter(Demands capacity, CharStream chars) {
        this.capacity = capacity;
        this.chars = chars;
    }

    Demands demands() {
        return new Demands(tokens, deepest, lookahead, fullContext, transitions, ambiguities);
    }

    <T extends Throwable> T halt(T signal) {
        if (halt == null) {
            halt = signal;
        }
        return signal;
    }

    @Nullable
    Throwable halted() {
        return halt;
    }

    void proceed() {
        if (halt instanceof RuntimeException failure) {
            throw failure;
        }
        if (halt instanceof Error failure) {
            throw failure;
        }
    }

    void lexerOnly(int channel) {
        lexerOnly = true;
        this.channel = channel;
    }

    void count(Token token) {
        if (token.getChannel() != channel && token.getType() != Token.EOF) {
            return;
        }
        if (token.getType() != Token.EOF) {
            exceed("tokens", ++tokens, capacity.tokens(), token, null, NOTHING);
        }
        if (!lexerOnly && lookahead == 0) {
            lookahead = 1;
            exceed("lookahead", lookahead, capacity.lookahead(), token, null, NOTHING);
        }
    }

    void attach(Parser parser, long stack) {
        String[] rules = parser.getRuleNames();
        parser.addParseListener(new ParseTreeListener() {
            @Override
            public void enterEveryRule(ParserRuleContext context) {
                measureDepth(context, ++depth, rules);
                if (depth > stack) {
                    if (stack < Stack.MOST) {
                        throw halt(new Gate.Deeper());
                    }
                    throw halt(new Gate.Stop(
                            Gate.Refused.Kind.STACK,
                            parser.getCurrentToken(),
                            tooDeep()
                                    + (rules.length * (tokens + 1) < depth
                                            ? "; its rules cannot nest that deep over this input unless one"
                                                    + " recurses without consuming input"
                                            : "")));
                }
            }

            @Override
            public void exitEveryRule(ParserRuleContext context) {
                proceed();
                depth--;
            }

            @Override
            public void visitTerminal(TerminalNode node) {}

            @Override
            public void visitErrorNode(ErrorNode node) {}
        });
        ATN atn = parser.getATN();
        freshCaches(parser, atn);
        ProfilingATNSimulator simulator = new ProfilingATNSimulator(parser) {
            @Override
            public int adaptivePredict(TokenStream input, int decision, ParserRuleContext outerContext) {
                DecisionInfo info = getDecisionInfo()[decision];
                long fallbacks = info.LL_Fallback;
                long steps = info.LL_ATNTransitions;
                int ambiguous = info.ambiguities.size();
                int start = input.index();
                Token at = input.LT(1);
                try {
                    return super.adaptivePredict(input, decision, outerContext);
                } catch (NoViableAltException failure) {
                    throw Gate.reported(parser, failure);
                } finally {
                    String rule = rules[atn.getDecisionState(decision).ruleIndex];
                    int stop = Math.max(_sllStopIndex, _llStopIndex);
                    long read = stop - start + 1 > lookahead ? onChannel(input, start, stop) : 0;
                    if (read > lookahead) {
                        lookahead = read;
                        exceed(
                                "lookahead",
                                lookahead,
                                capacity.lookahead(),
                                at,
                                rule,
                                () -> ": choosing an alternative reads '" + span(input, start, stop) + "'");
                    }
                    if (info.LL_Fallback > fallbacks) {
                        fullContext += info.LL_Fallback - fallbacks;
                        exceed("fullContext", fullContext, capacity.fullContext(), at, rule, NOTHING);
                    }
                    if (info.LL_ATNTransitions > steps) {
                        transitions += info.LL_ATNTransitions - steps;
                        exceed("transitions", transitions, capacity.transitions(), at, rule, NOTHING);
                    }
                    if (info.ambiguities.size() > ambiguous) {
                        ambiguities += info.ambiguities.size() - ambiguous;
                        AmbiguityInfo ambiguity = info.ambiguities.getLast();
                        exceed(
                                "ambiguities",
                                ambiguities,
                                capacity.ambiguities(),
                                at,
                                rule,
                                () -> ": " + tie(ambiguity));
                    }
                }
            }
        };
        simulator.setPredictionMode(PredictionMode.LL_EXACT_AMBIG_DETECTION);
        parser.setInterpreter(simulator);
    }

    void tree(ParserRuleContext root, String[] rules) {
        Deque<ParserRuleContext> nodes = new ArrayDeque<>(List.of(root));
        Deque<Long> levels = new ArrayDeque<>(List.of(1L));
        while (!nodes.isEmpty()) {
            ParserRuleContext node = nodes.pop();
            long level = levels.pop();
            if (level > Stack.MOST) {
                throw halt(new Gate.Stop(Gate.Refused.Kind.STACK, node.getStart(), tooDeep()));
            }
            measureDepth(node, level, rules);
            for (int i = node.getChildCount() - 1; i >= 0; i--) {
                if (node.getChild(i) instanceof ParserRuleContext child) {
                    nodes.push(child);
                    levels.push(level + 1);
                }
            }
        }
    }

    private void measureDepth(ParserRuleContext node, long level, String[] rules) {
        deepest = Math.max(deepest, level);
        int rule = node.getRuleIndex();
        exceed("depth", level, capacity.depth(), node.getStart(), rule < 0 ? null : rules[rule], NOTHING);
    }

    void verify() {
        proceed();
        if (excess != null) {
            throw halt(new Gate.Stop(Gate.Refused.Kind.CAPACITY, excess.token(), excess.reason()));
        }
    }

    private void exceed(
            String demand, long amount, long limit, Token at, @Nullable String rule, Supplier<String> detail) {
        Excess previous = excess;
        if (amount > limit
                && (previous == null || at.getTokenIndex() < previous.token().getTokenIndex())) {
            String reason = "the " + demand + " demand is " + amount + (rule == null ? "" : " in rule " + rule)
                    + ", over the capacity of " + limit + detail.get();
            excess = new Excess(at, reason);
        }
    }

    private static String tooDeep() {
        return "the parse is deeper than " + Stack.MOST + " levels, the most the gate supports";
    }

    private String tie(AmbiguityInfo ambiguity) {
        List<String> numbers =
                ambiguity.ambigAlts.stream().mapToObj(String::valueOf).toList();
        String reading = "after reading '" + span(ambiguity.input, ambiguity.startIndex, ambiguity.stopIndex) + "'";
        return "alternatives " + String.join(", ", numbers.subList(0, numbers.size() - 1)) + " and " + numbers.getLast()
                + (numbers.size() == 2 ? " both" : " all") + " fit " + reading + ", and ANTLR takes "
                + numbers.getFirst();
    }

    private String span(TokenStream input, int start, int stop) {
        int from = -1;
        int to = -1;
        boolean end = false;
        for (int index = start; index <= stop && !end; index++) {
            Token token = input.get(index);
            end = token.getType() == Token.EOF;
            if (!end && token.getChannel() == Token.DEFAULT_CHANNEL) {
                from = from < 0 ? token.getStartIndex() : from;
                to = token.getStopIndex();
            }
        }
        String text = from < 0 ? "" : Gate.slice(chars, from, to).strip().replaceAll("\\p{javaWhitespace}+", " ");
        return end ? (text.isEmpty() ? "<EOF>" : text + " <EOF>") : text;
    }

    private static void freshCaches(Parser parser, ATN atn) {
        DFA[] cache = new DFA[atn.getNumberOfDecisions()];
        for (int decision = 0; decision < cache.length; decision++) {
            cache[decision] = new DFA(atn.getDecisionState(decision), decision);
        }
        parser.setInterpreter(new ParserATNSimulator(parser, atn, cache, new PredictionContextCache()));
    }

    private static long onChannel(TokenStream input, int start, int stop) {
        long count = 0;
        for (int i = start; i <= stop; i++) {
            if (input.get(i).getChannel() == Token.DEFAULT_CHANNEL) {
                count++;
            }
        }
        return count;
    }
}
