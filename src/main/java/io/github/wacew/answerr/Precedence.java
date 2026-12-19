package io.github.wacew.answerr;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Function;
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

    private record Visit(ParseTree node, List<Object> items) {}

    private final List<Level> levels;
    private final List<String> symbols;
    private final Function<CharStream, ? extends Lexer> lexer;

    private Precedence(List<Level> levels, Function<CharStream, ? extends Lexer> lexer) {
        this.levels = levels;
        this.lexer = lexer;
        this.symbols = levels.stream()
                .flatMap(level -> level.operators().stream())
                .filter(operator -> operator.codePoints().noneMatch(Character::isLetterOrDigit))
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
        if (operators.length == 0) {
            throw new IllegalArgumentException("a precedence level needs at least one operator");
        }
        Set<String> declared = new HashSet<>();
        for (String operator : operators) {
            Objects.requireNonNull(operator, "operator");
            if (operator.isEmpty()
                    || operator.codePoints().anyMatch(c -> Character.isWhitespace(c) || c == '(' || c == ')')) {
                throw new IllegalArgumentException("invalid operator '" + operator
                        + "': an operator cannot be empty or contain spaces or parentheses");
            }
            if (level(operator, fixity == Fixity.PREFIX) >= 0 || !declared.add(operator)) {
                throw new IllegalArgumentException((fixity == Fixity.PREFIX ? "prefix" : "infix") + " operator '"
                        + operator + "' is declared twice");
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
                throw new IllegalArgumentException(
                        "cannot lower '" + leaf.getText() + "': an operator stands where an operand belongs");
            }
            return new Expr.Atom(leaf.getText());
        }
        Map<ParseTree, Expr> lowered = new IdentityHashMap<>();
        Deque<Visit> pending = new ArrayDeque<>(List.of(visit(tree)));
        while (!pending.isEmpty()) {
            Visit visit = pending.peek();
            List<ParseTree> waiting = visit.items().stream()
                    .filter(item -> item instanceof ParseTree part && !lowered.containsKey(part))
                    .map(ParseTree.class::cast)
                    .toList();
            if (waiting.isEmpty()) {
                pending.pop();
                lowered.put(visit.node(), combine(visit, lowered));
            } else {
                waiting.reversed().forEach(part -> pending.push(visit(part)));
            }
        }
        return lowered.get(tree);
    }

    private Visit visit(ParseTree node) {
        List<Object> items = new ArrayList<>();
        for (int i = 0; i < node.getChildCount(); i++) {
            ParseTree part = node.getChild(i);
            String token = token(part);
            if (part instanceof TerminalNode end && end.getSymbol().getType() == Token.EOF) {
                continue;
            }
            if (token != null && operator(token)) {
                items.add(token);
            } else if (part instanceof TerminalNode leaf) {
                items.add(new Expr.Atom(leaf.getText()));
            } else {
                items.add(part);
            }
        }
        return new Visit(node, items);
    }

    private Expr combine(Visit visit, Map<ParseTree, Expr> lowered) {
        List<Object> items = visit.items().stream()
                .map(item -> item instanceof ParseTree part ? lowered.get(part) : item)
                .toList();
        int[] at = {0};
        Expr expr = chain(items, at);
        if (expr == null || at[0] != items.size()) {
            StringJoiner text = new StringJoiner(" ");
            for (int i = 0; i < visit.node().getChildCount(); i++) {
                if (!(visit.node().getChild(i) instanceof TerminalNode end
                        && end.getSymbol().getType() == Token.EOF)) {
                    text.add(visit.node().getChild(i).getText());
                }
            }
            throw new IllegalArgumentException("cannot lower '" + text
                    + "': it is not an atom, a parenthesized expression, or an operator application from the table");
        }
        return expr;
    }

    private Expr chain(List<Object> items, int[] at) {
        Expr left = unit(items, at);
        while (left != null
                && at[0] < items.size()
                && items.get(at[0]) instanceof String operator
                && level(operator, false) >= 0) {
            at[0]++;
            Expr right = unit(items, at);
            left = right == null ? null : new Expr.Binary(operator, left, right);
        }
        return left;
    }

    private Expr unit(List<Object> items, int[] at) {
        List<String> prefixes = new ArrayList<>();
        while (at[0] < items.size() && items.get(at[0]) instanceof String operator && level(operator, true) >= 0) {
            prefixes.add(operator);
            at[0]++;
        }
        Expr operand = null;
        if (at[0] < items.size() && items.get(at[0]) instanceof Expr expr) {
            operand = expr;
            at[0]++;
        } else if (at[0] < items.size() && "(".equals(items.get(at[0]))) {
            at[0]++;
            operand = chain(items, at);
            if (operand == null || at[0] == items.size() || !")".equals(items.get(at[0]))) {
                return null;
            }
            at[0]++;
        }
        for (int i = prefixes.size() - 1; operand != null && i >= 0; i--) {
            operand = new Expr.Unary(prefixes.get(i), operand);
        }
        return operand;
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
        } catch (RuntimeException refused) {
            return Optional.empty();
        }
        return Optional.of(tokens);
    }

    private List<String> tokens(String input) {
        List<String> tokens = new ArrayList<>();
        for (String word : input.strip().split("\\p{javaWhitespace}+")) {
            int from = 0;
            int at = 0;
            while (at < word.length()) {
                String symbol = symbol(word, at);
                if (symbol == null) {
                    at += Character.charCount(word.codePointAt(at));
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
