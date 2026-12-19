package io.github.wacew.answerr;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.Deque;
import java.util.List;
import java.util.function.Supplier;
import org.antlr.v4.runtime.BufferedTokenStream;
import org.antlr.v4.runtime.CharStream;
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

final class Meter {

    private static final Supplier<String> NOTHING = () -> "";

    private final Demands capacity;
    private final CharStream chars;
    private long tokens;
    private long depth;
    private long deepest;
    private long lookahead;
    private long fullContext;
    private long transitions;
    private long ambiguities;
    private String[] rules;
    private Token excess;
    private String reason;

    Meter(Demands capacity, CharStream chars) {
        this.capacity = capacity;
        this.chars = chars;
    }

    Demands demands() {
        return new Demands(tokens, deepest, lookahead, fullContext, transitions, ambiguities);
    }

    void count(BufferedTokenStream stream) {
        for (Token token : stream.getTokens()) {
            if (token.getChannel() == Token.DEFAULT_CHANNEL && token.getType() != Token.EOF) {
                exceed("tokens", ++tokens, capacity.tokens(), token, -1, NOTHING);
            }
        }
    }

    void attach(Parser parser, long stack, boolean last) {
        rules = parser.getRuleNames();
        lookahead = 1;
        exceed("lookahead", lookahead, capacity.lookahead(), parser.getCurrentToken(), -1, NOTHING);
        parser.addParseListener(new ParseTreeListener() {
            @Override
            public void enterEveryRule(ParserRuleContext context) {
                deepest = Math.max(deepest, ++depth);
                if (depth > stack) {
                    if (!last) {
                        throw new Gate.Deeper();
                    }
                    throw new Gate.Stop(
                            Gate.Refused.Kind.STACK,
                            parser.getCurrentToken(),
                            stack == Stack.MOST
                                    ? tooDeep(stack)
                                    : "the parse is deeper than " + count(stack, "level") + ", which "
                                            + count(rules.length, "rule") + " reach over " + count(tokens, "token")
                                            + " and <EOF> only if a rule recurses without consuming input");
                }
            }

            @Override
            public void exitEveryRule(ParserRuleContext context) {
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
                } finally {
                    int rule = atn.getDecisionState(decision).ruleIndex;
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

    void tree(ParserRuleContext root) {
        Deque<ParserRuleContext> nodes = new ArrayDeque<>(List.of(root));
        Deque<Long> levels = new ArrayDeque<>(List.of(1L));
        while (!nodes.isEmpty()) {
            ParserRuleContext node = nodes.pop();
            long level = levels.pop();
            if (level > Stack.MOST) {
                throw new Gate.Stop(Gate.Refused.Kind.STACK, node.getStart(), tooDeep(Stack.MOST));
            }
            deepest = Math.max(deepest, level);
            exceed("depth", level, capacity.depth(), node.getStart(), node.getRuleIndex(), NOTHING);
            for (int i = node.getChildCount() - 1; i >= 0; i--) {
                if (node.getChild(i) instanceof ParserRuleContext child) {
                    nodes.push(child);
                    levels.push(level + 1);
                }
            }
        }
    }

    void verify() {
        if (excess != null) {
            throw new Gate.Stop(Gate.Refused.Kind.CAPACITY, excess, reason);
        }
    }

    String rule(ParserRuleContext context) {
        return rules[context.getRuleIndex()];
    }

    private void exceed(String demand, long amount, long limit, Token at, int rule, Supplier<String> detail) {
        if (amount > limit && (excess == null || at.getTokenIndex() < excess.getTokenIndex())) {
            excess = at;
            reason = demand + " " + amount + (rule < 0 ? "" : " in rule " + rules[rule]) + ", over the capacity of "
                    + limit + detail.get();
        }
    }

    private static String count(long amount, String noun) {
        return amount + " " + noun + (amount == 1 ? "" : "s");
    }

    private static String tooDeep(long stack) {
        return "the parse is deeper than " + stack + " levels, the most the gate supports";
    }

    private String tie(AmbiguityInfo ambiguity) {
        BitSet tied = ambiguity.ambigAlts != null ? ambiguity.ambigAlts : ambiguity.configs.getAlts();
        List<String> numbers = tied.stream().mapToObj(String::valueOf).toList();
        String reading = "after reading '" + span(ambiguity.input, ambiguity.startIndex, ambiguity.stopIndex) + "'";
        if (numbers.size() < 2) {
            return "ANTLR reports an ambiguity " + reading;
        }
        return "alternatives " + String.join(", ", numbers.subList(0, numbers.size() - 1)) + " and " + numbers.getLast()
                + (numbers.size() == 2 ? " both" : " all") + " fit " + reading + ", and ANTLR takes "
                + numbers.getFirst();
    }

    private String span(TokenStream input, int start, int stop) {
        int from = -1;
        int to = -1;
        boolean end = false;
        for (int index = start; index <= Math.max(start, stop) && !end; index++) {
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
