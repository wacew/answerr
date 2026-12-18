package io.github.wacew.answerr;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import org.antlr.v4.runtime.BufferedTokenStream;
import org.antlr.v4.runtime.Parser;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStream;
import org.antlr.v4.runtime.atn.ATN;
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

    private final Demands capacity;
    private long tokens;
    private long depth;
    private long deepest;
    private long lookahead;
    private long fullContext;
    private long transitions;
    private long ambiguities;
    private Token excess;
    private String reason;

    Meter(Demands capacity) {
        this.capacity = capacity;
    }

    Demands demands() {
        return new Demands(tokens, deepest, lookahead, fullContext, transitions, ambiguities);
    }

    void count(BufferedTokenStream stream) {
        for (Token token : stream.getTokens()) {
            if (token.getChannel() == Token.DEFAULT_CHANNEL && token.getType() != Token.EOF) {
                exceed("tokens", ++tokens, capacity.tokens(), token);
            }
        }
    }

    void attach(Parser parser, long stack, boolean last) {
        lookahead = 1;
        exceed("lookahead", lookahead, capacity.lookahead(), parser.getCurrentToken());
        parser.addParseListener(new ParseTreeListener() {
            @Override
            public void enterEveryRule(ParserRuleContext context) {
                deepest = Math.max(deepest, ++depth);
                if (depth > stack) {
                    if (!last) {
                        throw new Gate.Deeper();
                    }
                    throw new Gate.Stop(
                            Gate.Refused.Kind.STACK, parser.getCurrentToken(), "depth " + depth + " > stack " + stack);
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
        DFA[] cache = new DFA[atn.getNumberOfDecisions()];
        for (int decision = 0; decision < cache.length; decision++) {
            cache[decision] = new DFA(atn.getDecisionState(decision), decision);
        }
        parser.setInterpreter(new ParserATNSimulator(parser, atn, cache, new PredictionContextCache()));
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
                    int stop = Math.max(_sllStopIndex, _llStopIndex);
                    if (stop - start + 1 > lookahead) {
                        lookahead = Math.max(lookahead, onChannel(input, start, stop));
                    }
                    fullContext += info.LL_Fallback - fallbacks;
                    transitions += info.LL_ATNTransitions - steps;
                    ambiguities += info.ambiguities.size() - ambiguous;
                    exceed("lookahead", lookahead, capacity.lookahead(), at);
                    exceed("fullContext", fullContext, capacity.fullContext(), at);
                    exceed("transitions", transitions, capacity.transitions(), at);
                    exceed("ambiguities", ambiguities, capacity.ambiguities(), at);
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
                throw new Gate.Stop(
                        Gate.Refused.Kind.STACK, node.getStart(), "depth " + level + " > stack " + Stack.MOST);
            }
            deepest = Math.max(deepest, level);
            exceed("depth", level, capacity.depth(), node.getStart());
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

    private void exceed(String demand, long amount, long limit, Token at) {
        if (amount > limit && (excess == null || at.getTokenIndex() < excess.getTokenIndex())) {
            excess = at;
            reason = demand + " " + amount + " > " + limit;
        }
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
