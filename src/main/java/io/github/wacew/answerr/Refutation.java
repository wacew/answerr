package io.github.wacew.answerr;

import org.checkerframework.checker.nullness.qual.Nullable;

public final class Refutation extends AssertionError {

    private static final int[][] EAST_ASIAN_WIDE = {
        {0x1100, 0x115F},
        {0x2329, 0x232A},
        {0x2E80, 0x303E},
        {0x3040, 0xA4CF},
        {0xAC00, 0xD7A3},
        {0xF900, 0xFAFF},
        {0xFE10, 0xFE19},
        {0xFE30, 0xFE6F},
        {0xFF01, 0xFF60},
        {0xFFE0, 0xFFE6},
        {0x20000, 0x3FFFD}
    };

    private final Gate.Verdict<?> verdict;
    private final @Nullable Object claim;

    private Refutation(String input, String reason, Gate.Verdict<?> verdict, @Nullable Object claim) {
        super(subject(input, claim) + reason + snippet(input, verdict));
        this.verdict = verdict;
        this.claim = claim;
    }

    static Refutation of(String input, String reason, Gate.Verdict<?> verdict, Answer<?, False> certificate) {
        certificate.apply(claim -> {
            throw new Refutation(input, reason, verdict, claim);
        });
        return new Refutation(input, reason, verdict, null);
    }

    static String source(String input) {
        String line = input.strip();
        return line.lines().count() == 1 ? "'" + line + "'" : "";
    }

    private static String subject(String input, @Nullable Object claim) {
        if (claim == null || claim.equals(input)) {
            String source = source(input);
            return source.isEmpty() ? "" : source + ": ";
        }
        String line = String.valueOf(claim).strip();
        return line.lines().count() == 1 ? line + ": " : "";
    }

    private static String snippet(String input, Gate.Verdict<?> verdict) {
        if (!(verdict instanceof Gate.Refused<?> refused)) {
            return "";
        }
        int from = 0;
        for (int line = 1; line < refused.line(); line++) {
            from = input.indexOf('\n', from) + 1;
        }
        String text = lineFrom(input, from);
        StringBuilder marker = new StringBuilder();
        int at = 0;
        for (int column = 0; column < refused.column(); column++) {
            int character = at < text.length() ? text.codePointAt(at) : ' ';
            marker.append(character == '\t' ? "\t" : " ".repeat(width(character)));
            at += at < text.length() ? Character.charCount(character) : 1;
        }
        String culprit = refused.culprit().lines().findFirst().orElse("");
        boolean spelled = !culprit.isEmpty() && text.startsWith(culprit, at);
        marker.append("^"
                .repeat(Math.max(
                        1, spelled ? culprit.codePoints().map(Refutation::width).sum() : 1)));
        int width = String.valueOf(refused.line()).length();
        String shown = row(refused.line(), width, text);
        int last = Math.min(from + at, input.length()) - 1;
        while (last >= 0 && Character.isWhitespace(input.charAt(last))) {
            last--;
        }
        if (last >= 0 && last < from) {
            int line = refused.line()
                    - (int) input.substring(last, from)
                            .chars()
                            .filter(c -> c == '\n')
                            .count();
            shown = row(line, width, lineFrom(input, input.lastIndexOf('\n', last) + 1)) + shown;
        }
        return shown + "\n" + " ".repeat(width) + " | " + marker;
    }

    private static int width(int character) {
        int type = Character.getType(character);
        if (type == Character.NON_SPACING_MARK
                || type == Character.ENCLOSING_MARK
                || type == Character.FORMAT
                || (character >= 0x1160 && character <= 0x11FF)) {
            return 0;
        }
        if (Character.isEmojiPresentation(character)) {
            return 2;
        }
        for (int[] range : EAST_ASIAN_WIDE) {
            if (character >= range[0] && character <= range[1]) {
                return 2;
            }
        }
        return 1;
    }

    private static String lineFrom(String input, int from) {
        int to = input.indexOf('\n', from);
        return input.substring(from, to < 0 ? input.length() : to).stripTrailing();
    }

    private static String row(int line, int width, String text) {
        return String.format("\n%" + width + "d | %s", line, text);
    }

    public Gate.Verdict<?> verdict() {
        return verdict;
    }

    public @Nullable Object claim() {
        return claim;
    }
}
