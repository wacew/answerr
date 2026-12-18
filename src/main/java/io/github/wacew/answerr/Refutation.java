package io.github.wacew.answerr;

public final class Refutation extends AssertionError {

    private final Gate.Verdict<?> verdict;
    private final Object claim;

    Refutation(String input, String reason, Gate.Verdict<?> verdict, Object claim) {
        super(input + ": " + reason + (claim == null ? "" : ", refuting the certificate for " + claim));
        this.verdict = verdict;
        this.claim = claim;
    }

    public Gate.Verdict<?> verdict() {
        return verdict;
    }

    public Object claim() {
        return claim;
    }
}
