package io.github.wacew.answerr;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;

public final class Precedence implements Meaning<Expr> {

    private enum Fixity {
        LEFT,
        RIGHT,
        NONASSOC,
        PREFIX
    }

    private record Level(Fixity fixity, Set<String> operators) {}

    private final List<Level> levels;
    private final List<String> symbols;
    private final Function<CharStream, ? extends Lexer> lexer;

    private Precedence(List<Level> levels, Function<CharStream, ? extends Lexer> lexer) {
        this.levels = levels;
        this.lexer = lexer;
        this.symbols = levels.stream()
                .flatMap(level -> level.operators().stream())
                .filter(operator -> operator.chars().noneMatch(Character::isLetterOrDigit))
                .distinct()
                .toList();
    }

    public static Precedence lowestFirst() {
        return new Precedence(List.of(), null);
    }

    public Precedence tokenizedBy(Function<CharStream, ? extends Lexer> lexer) {
        return new Precedence(levels, Objects.requireNonNull(lexer, "lexer"));
    }

    public Precedence left(String... operators) {
        return then(Fixity.LEFT, operators);
    }

    public Precedence right(String... operators) {
        return then(Fixity.RIGHT, operators);
    }

    public Precedence nonassoc(String... operators) {
        return then(Fixity.NONASSOC, operators);
    }

    public Precedence prefix(String... operators) {
        return then(Fixity.PREFIX, operators);
    }

    private Precedence then(Fixity fixity, String... operators) {
        for (String operator : operators) {
            if (operator.isEmpty()
                    || operator.chars().anyMatch(c -> Character.isWhitespace(c) || c == '(' || c == ')')) {
                throw new IllegalArgumentException("invalid operator '" + operator + "'");
            }
            if (level(operator, fixity == Fixity.PREFIX) >= 0) {
                throw new IllegalArgumentException("operator '" + operator + "' declared twice");
            }
        }
        List<Level> next = new ArrayList<>(levels);
        next.add(new Level(fixity, Set.of(operators)));
        return new Precedence(List.copyOf(next), lexer);
    }

    @Override
    public Optional<Expr> of(String input) {
        Optional<List<String>> lexed = lexer == null ? Optional.of(tokens(input)) : lex(input);
        if (lexed.isEmpty()) {
            return Optional.empty();
        }
        List<String> tokens = lexed.get();
        return Stack.supply(tokens.size() + 1, () -> {
            int[] at = {0};
            Expr expr = expression(tokens, at, 0);
            return expr != null && at[0] == tokens.size() ? Optional.of(expr) : Optional.empty();
        });
    }

    public Expr lower(ParseTree tree) {
        if (tree instanceof TerminalNode leaf) {
            if (operator(leaf.getText())) {
                throw new IllegalArgumentException("operator '" + leaf.getText() + "' in operand position");
            }
            return new Expr.Atom(leaf.getText());
        }
        List<ParseTree> parts = new ArrayList<>();
        for (int i = 0; i < tree.getChildCount(); i++) {
            if (!(tree.getChild(i) instanceof TerminalNode end
                    && end.getSymbol().getType() == Token.EOF)) {
                parts.add(tree.getChild(i));
            }
        }
        int last = parts.size() - 1;
        if (parts.size() == 1) {
            return lower(parts.get(0));
        }
        if (parts.size() == 3 && "(".equals(token(parts.get(0))) && ")".equals(token(parts.get(2)))) {
            return lower(parts.get(1));
        }
        if (parts.size() >= 2
                && operand(parts.get(last))
                && parts.subList(0, last).stream().allMatch(part -> level(token(part), true) >= 0)) {
            Expr operand = lower(parts.get(last));
            for (int i = last - 1; i >= 0; i--) {
                operand = new Expr.Unary(token(parts.get(i)), operand);
            }
            return operand;
        }
        if (parts.size() >= 3 && parts.size() % 2 == 1 && chain(parts)) {
            Expr left = lower(parts.get(0));
            for (int i = 1; i < last; i += 2) {
                left = new Expr.Binary(token(parts.get(i)), left, lower(parts.get(i + 1)));
            }
            return left;
        }
        throw new IllegalArgumentException(
                "cannot lower '" + parts.stream().map(ParseTree::getText).collect(Collectors.joining(" ")) + "'");
    }

    private boolean chain(List<ParseTree> parts) {
        for (int i = 0; i < parts.size(); i++) {
            if (i % 2 == 0 ? !operand(parts.get(i)) : level(token(parts.get(i)), false) < 0) {
                return false;
            }
        }
        return true;
    }

    private boolean operand(ParseTree part) {
        String token = token(part);
        return token == null || !operator(token);
    }

    private boolean operator(String token) {
        return token.equals("(") || token.equals(")") || level(token, true) >= 0 || level(token, false) >= 0;
    }

    private static String token(ParseTree part) {
        ParseTree node = part;
        while (!(node instanceof TerminalNode)) {
            if (node.getChildCount() != 1) {
                return null;
            }
            node = node.getChild(0);
        }
        return node.getText();
    }

    private Optional<List<String>> lex(String input) {
        Lexer scanner = lexer.apply(CharStreams.fromString(input));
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
                throw new ParseCancellationException(message);
            }
        });
        List<String> tokens = new ArrayList<>();
        try {
            for (Token token = scanner.nextToken(); token.getType() != Token.EOF; token = scanner.nextToken()) {
                if (token.getChannel() == Token.DEFAULT_CHANNEL) {
                    tokens.add(token.getText());
                }
            }
        } catch (ParseCancellationException refused) {
            return Optional.empty();
        }
        return Optional.of(tokens);
    }

    private List<String> tokens(String input) {
        List<String> tokens = new ArrayList<>();
        for (String word : input.strip().split("\\s+")) {
            int from = 0;
            int at = 0;
            while (at < word.length()) {
                String symbol = symbol(word, at);
                if (symbol == null) {
                    at++;
                    continue;
                }
                if (at > from) {
                    tokens.add(word.substring(from, at));
                }
                tokens.add(symbol);
                at += symbol.length();
                from = at;
            }
            if (from < word.length()) {
                tokens.add(word.substring(from));
            }
        }
        return tokens;
    }

    private String symbol(String word, int at) {
        if (word.charAt(at) == '(' || word.charAt(at) == ')') {
            return word.substring(at, at + 1);
        }
        String longest = null;
        for (String symbol : symbols) {
            if (word.startsWith(symbol, at) && (longest == null || symbol.length() > longest.length())) {
                longest = symbol;
            }
        }
        return longest;
    }

    private Expr expression(List<String> tokens, int[] at, int min) {
        Expr left = operand(tokens, at);
        int previous = -1;
        while (left != null && at[0] < tokens.size()) {
            int level = level(tokens.get(at[0]), false);
            if (level < min) {
                break;
            }
            Fixity fixity = levels.get(level).fixity();
            if (fixity == Fixity.NONASSOC && level == previous) {
                return null;
            }
            String operator = tokens.get(at[0]++);
            Expr right = expression(tokens, at, fixity == Fixity.RIGHT ? level : level + 1);
            left = right == null ? null : new Expr.Binary(operator, left, right);
            previous = level;
        }
        return left;
    }

    private Expr operand(List<String> tokens, int[] at) {
        if (at[0] == tokens.size()) {
            return null;
        }
        String token = tokens.get(at[0]++);
        int level = level(token, true);
        if (level >= 0) {
            Expr operand = expression(tokens, at, level);
            return operand == null ? null : new Expr.Unary(token, operand);
        }
        if (token.equals("(")) {
            Expr inner = expression(tokens, at, 0);
            return inner != null && at[0] < tokens.size() && tokens.get(at[0]++).equals(")") ? inner : null;
        }
        return operator(token) ? null : new Expr.Atom(token);
    }

    private int level(String token, boolean prefix) {
        if (token == null) {
            return -1;
        }
        for (int i = 0; i < levels.size(); i++) {
            Level level = levels.get(i);
            if ((level.fixity() == Fixity.PREFIX) == prefix && level.operators().contains(token)) {
                return i;
            }
        }
        return -1;
    }
}
