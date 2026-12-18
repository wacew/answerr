package io.github.wacew.answerr;

public record Demands(long tokens, long depth, long lookahead, long fullContext, long transitions, long ambiguities) {

    public Demands {
        if (tokens < 0 || depth < 0 || lookahead < 0 || fullContext < 0 || transitions < 0 || ambiguities < 0) {
            throw new IllegalArgumentException("demands cannot be negative");
        }
    }

    public static Demands unlimited() {
        long most = Long.MAX_VALUE;
        return new Demands(most, most, most, most, most, most);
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
