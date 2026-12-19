package io.github.wacew.answerr;

public record Demands(long tokens, long depth, long lookahead, long fullContext, long transitions, long ambiguities) {

    public Demands {
        natural("tokens", tokens);
        natural("depth", depth);
        natural("lookahead", lookahead);
        natural("fullContext", fullContext);
        natural("transitions", transitions);
        natural("ambiguities", ambiguities);
    }

    public static Demands zero() {
        return new Demands(0, 0, 0, 0, 0, 0);
    }

    public static Demands unlimited() {
        long most = Long.MAX_VALUE;
        return new Demands(most, most, most, most, most, most);
    }

    public boolean within(Demands capacity) {
        return tokens <= capacity.tokens
                && depth <= capacity.depth
                && lookahead <= capacity.lookahead
                && fullContext <= capacity.fullContext
                && transitions <= capacity.transitions
                && ambiguities <= capacity.ambiguities;
    }

    public Demands max(Demands other) {
        return new Demands(
                Math.max(tokens, other.tokens),
                Math.max(depth, other.depth),
                Math.max(lookahead, other.lookahead),
                Math.max(fullContext, other.fullContext),
                Math.max(transitions, other.transitions),
                Math.max(ambiguities, other.ambiguities));
    }

    private static void natural(String demand, long amount) {
        if (amount < 0) {
            throw new IllegalArgumentException(demand + " cannot be negative: " + amount);
        }
    }

    public Demands tokens(long tokens) {
        return new Demands(tokens, depth, lookahead, fullContext, transitions, ambiguities);
    }

    public Demands depth(long depth) {
        return new Demands(tokens, depth, lookahead, fullContext, transitions, ambiguities);
    }

    public Demands lookahead(long lookahead) {
        return new Demands(tokens, depth, lookahead, fullContext, transitions, ambiguities);
    }

    public Demands fullContext(long fullContext) {
        return new Demands(tokens, depth, lookahead, fullContext, transitions, ambiguities);
    }

    public Demands transitions(long transitions) {
        return new Demands(tokens, depth, lookahead, fullContext, transitions, ambiguities);
    }

    public Demands ambiguities(long ambiguities) {
        return new Demands(tokens, depth, lookahead, fullContext, transitions, ambiguities);
    }
}
