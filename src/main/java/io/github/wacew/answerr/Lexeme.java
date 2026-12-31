package io.github.wacew.answerr;

import org.antlr.v4.runtime.Token;

public record Lexeme(int type, String text, int line, int column) {

    public Lexeme {
        if (!(line == 0 && column == -1) && (line < 1 || column < 0)) {
            throw new IllegalArgumentException("invalid token position " + line + ":" + column);
        }
    }

    public Lexeme(int type, String text) {
        this(type, text, 0, -1);
    }

    static Lexeme of(Token token) {
        return new Lexeme(token.getType(), token.getText(), token.getLine(), token.getCharPositionInLine());
    }

    public Lexeme at(int line, int column) {
        return new Lexeme(type, text, line, column);
    }

    boolean matches(Lexeme actual) {
        return type == actual.type
                && text.equals(actual.text)
                && (line == 0 || line == actual.line && column == actual.column);
    }

    String describe(String name) {
        String quoted = "'" + text + "'";
        return (name.equals(quoted) ? quoted : name + " " + quoted) + (line == 0 ? "" : " at " + line + ":" + column);
    }

    @Override
    public String toString() {
        return describe(String.valueOf(type));
    }
}
