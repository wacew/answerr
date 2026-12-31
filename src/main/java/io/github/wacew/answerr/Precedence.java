package io.github.wacew.answerr;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Function;
import java.util.function.Predicate;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public final class Precedence implements Meaning<Expr> {

    private enum Fixity {
        LEFT,
        RIGHT,
        NONASSOC,
        PREFIX,
        POSTFIX,
        MIXFIX
    }

    private record Level(Fixity fixity, Set<String> operators, List<String> template) {
        boolean leading() {
            return fixity == Fixity.PREFIX
                    || fixity == Fixity.MIXFIX && !template.getFirst().equals("_");
        }
    }

    private static final class Visit {
        final ParseTree node;
        final List<Object> items = new ArrayList<>();
        int next;

        Visit(ParseTree node) {
            this.node = node;
        }
    }

    private final List<Level> levels;
    private final Set<String> literals;
    private final List<String> symbols;
    private final @Nullable Function<CharStream, ? extends Lexer> lexer;
    private final Predicate<RuntimeException> rejection;

    private Precedence(
            List<Level> levels,
            @Nullable Function<CharStream, ? extends Lexer> lexer,
            Predicate<RuntimeException> rejection) {
        this.levels = levels;
        this.lexer = lexer;
        this.rejection = rejection;
        Set<String> literals = new HashSet<>(Set.of("(", ")"));
        for (Level level : levels) {
            literals.addAll(level.operators());
            level.template().stream().filter(part -> !part.equals("_")).forEach(literals::add);
        }
        this.literals = Set.copyOf(literals);
        this.symbols = this.literals.stream()
                .filter(literal -> literal.codePoints().noneMatch(Character::isLetterOrDigit))
                .toList();
    }

    public static Precedence lowestFirst() {
        return new Precedence(List.of(), null, failure -> false);
    }

    public Precedence tokenizedBy(Function<CharStream, ? extends Lexer> lexer) {
        return new Precedence(levels, Objects.requireNonNull(lexer, "lexer"), rejection);
    }

    public Precedence lexicalErrors(Class<? extends RuntimeException> type) {
        Objects.requireNonNull(type, "type");
        return new Precedence(levels, lexer, rejection.or(type::isInstance));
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

    public Precedence postfix(String... operators) {
        return then(Fixity.POSTFIX, operators);
    }

    public Precedence mixfix(String... template) {
        List<String> parts = List.of(template);
        if (!parts.contains("_") || parts.stream().allMatch("_"::equals)) {
            throw new IllegalArgumentException("a mixfix template needs a hole '_' and a literal");
        }
        for (int i = 0; i < parts.size(); i++) {
            String part = parts.get(i);
            if (part.equals("_") && i > 0 && parts.get(i - 1).equals("_")) {
                throw new IllegalArgumentException("two holes in a row need a literal between them");
            }
            if (part.isEmpty() || part.codePoints().anyMatch(Character::isWhitespace)) {
                throw new IllegalArgumentException(
                        "invalid literal '" + part + "': a literal cannot be empty or contain spaces");
            }
        }
        boolean leading = !parts.getFirst().equals("_");
        String start = parts.get(leading ? 0 : 1);
        if (start.equals(")") || leading && start.equals("(")) {
            throw new IllegalArgumentException("'" + start + "' cannot start a template where it groups");
        }
        return then(new Level(Fixity.MIXFIX, Set.of(start), parts));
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
            if (!declared.add(operator)) {
                throw twice(operator, fixity == Fixity.PREFIX);
            }
        }
        return then(new Level(fixity, Set.copyOf(declared), List.of()));
    }

    private Precedence then(Level level) {
        for (String operator : level.operators()) {
            if (level(operator, level.leading()) >= 0) {
                throw twice(operator, level.leading());
            }
        }
        List<Level> next = new ArrayList<>(levels);
        next.add(level);
        return new Precedence(List.copyOf(next), lexer, rejection);
    }

    private static IllegalArgumentException twice(String operator, boolean leading) {
        return new IllegalArgumentException(
                "'" + operator + "' already " + (leading ? "starts" : "follows") + " an operand");
    }

    @Override
    public Optional<Expr> of(String input) {
        Optional<List<String>> lexed =
                lexer == null ? Optional.of(tokens(input)) : lex(lexer.apply(CharStreams.fromString(input)));
        if (lexed.isEmpty()) {
            return Optional.empty();
        }
        List<String> tokens = lexed.get();
        return Stack.supply(tokens.size() + 1, () -> {
            int[] at = {0};
            Expr expr = expression(tokens, at, 0, null);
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
        Deque<Visit> parents = new ArrayDeque<>();
        Visit visit = new Visit(tree);
        while (true) {
            if (visit.next == visit.node.getChildCount()) {
                if (parents.isEmpty()) {
                    return combine(visit);
                }
                Visit done = visit;
                visit = parents.pop();
                if (!done.items.isEmpty()) {
                    visit.items.add(combine(done));
                }
                continue;
            }
            ParseTree part = visit.node.getChild(visit.next++);
            if (part instanceof TerminalNode end && end.getSymbol().getType() == Token.EOF) {
                continue;
            }
            String token = token(part);
            if (token != null && operator(token)) {
                visit.items.add(token);
            } else if (part instanceof TerminalNode leaf) {
                visit.items.add(new Expr.Atom(leaf.getText()));
            } else {
                parents.push(visit);
                visit = new Visit(part);
            }
        }
    }

    private Expr combine(Visit visit) {
        int[] at = {0};
        Expr expr = chain(visit.items, at, null);
        if (expr == null || at[0] != visit.items.size()) {
            StringJoiner text = new StringJoiner(" ");
            for (int i = 0; i < visit.node.getChildCount(); i++) {
                if (!(visit.node.getChild(i) instanceof TerminalNode end
                        && end.getSymbol().getType() == Token.EOF)) {
                    text.add(visit.node.getChild(i).getText());
                }
            }
            throw new IllegalArgumentException("cannot lower '" + text
                    + "': it is not an atom, a parenthesized expression, or an operator application from the table");
        }
        return expr;
    }

    private @Nullable Expr chain(List<@NonNull ?> items, int[] at, @Nullable String stop) {
        Expr left = unit(items, at, stop);
        while (left != null
                && at[0] < items.size()
                && items.get(at[0]) instanceof String token
                && !token.equals(stop)
                && level(token, false) >= 0) {
            at[0]++;
            left = follow(level(token, false), token, left, items, at, stop, true);
        }
        return left;
    }

    private @Nullable Expr unit(List<@NonNull ?> items, int[] at, @Nullable String stop) {
        List<String> prefixes = new ArrayList<>();
        while (at[0] < items.size() && items.get(at[0]) instanceof String token && prefix(token)) {
            prefixes.add(token);
            at[0]++;
        }
        Expr operand = at[0] < items.size() ? start(items, at, stop, true) : null;
        for (int i = prefixes.size() - 1; operand != null && i >= 0; i--) {
            operand = new Expr.Unary(prefixes.get(i), operand);
        }
        return operand;
    }

    private @Nullable Expr expression(List<@NonNull ?> items, int[] at, int min, @Nullable String stop) {
        Expr left = operand(items, at, stop);
        int previous = -1;
        while (left != null
                && at[0] < items.size()
                && items.get(at[0]) instanceof String token
                && !token.equals(stop)) {
            int rank = level(token, false);
            if (rank < min) {
                break;
            }
            if (rank == previous && levels.get(rank).fixity() == Fixity.NONASSOC) {
                return null;
            }
            at[0]++;
            left = follow(rank, token, left, items, at, stop, false);
            previous = rank;
        }
        return left;
    }

    private @Nullable Expr operand(List<@NonNull ?> items, int[] at, @Nullable String stop) {
        if (at[0] == items.size()) {
            return null;
        }
        if (items.get(at[0]) instanceof String token && prefix(token)) {
            at[0]++;
            Expr operand = expression(items, at, level(token, true), stop);
            return operand == null ? null : new Expr.Unary(token, operand);
        }
        return start(items, at, stop, false);
    }

    private @Nullable Expr start(List<@NonNull ?> items, int[] at, @Nullable String stop, boolean flat) {
        Object item = items.get(at[0]++);
        if (item instanceof Expr expr) {
            return expr;
        }
        String token = (String) item;
        int rank = level(token, true);
        if (rank >= 0) {
            return rest(levels.get(rank), rank, null, items, at, stop, flat);
        }
        if (token.equals("(")) {
            Expr inner = flat ? chain(items, at, ")") : expression(items, at, 0, ")");
            return inner != null && at[0] < items.size() && ")".equals(items.get(at[0]++)) ? inner : null;
        }
        return operator(token) ? null : new Expr.Atom(token);
    }

    private @Nullable Expr follow(
            int rank, String token, Expr left, List<@NonNull ?> items, int[] at, @Nullable String stop, boolean flat) {
        Level level = levels.get(rank);
        return switch (level.fixity()) {
            case POSTFIX -> new Expr.Postfix(token, left);
            case MIXFIX -> rest(level, rank, left, items, at, stop, flat);
            default -> {
                Expr right = flat
                        ? unit(items, at, stop)
                        : expression(items, at, level.fixity() == Fixity.RIGHT ? rank : rank + 1, stop);
                yield right == null ? null : new Expr.Binary(token, left, right);
            }
        };
    }

    private @Nullable Expr rest(
            Level level,
            int rank,
            @Nullable Expr left,
            List<@NonNull ?> items,
            int[] at,
            @Nullable String stop,
            boolean flat) {
        List<String> template = level.template();
        List<Expr> operands = new ArrayList<>();
        if (left != null) {
            operands.add(left);
        }
        for (int i = left == null ? 1 : 2; i < template.size(); i++) {
            String part = template.get(i);
            if (!part.equals("_")) {
                if (at[0] == items.size() || !part.equals(items.get(at[0]))) {
                    return null;
                }
                at[0]++;
                continue;
            }
            boolean last = i == template.size() - 1;
            String until = last ? stop : template.get(i + 1);
            Expr operand = !flat
                    ? expression(items, at, last ? rank : 0, until)
                    : last ? unit(items, at, until) : chain(items, at, until);
            if (operand == null) {
                return null;
            }
            operands.add(operand);
        }
        return new Expr.Mixfix(template, operands);
    }

    private boolean prefix(String token) {
        int rank = level(token, true);
        return rank >= 0 && levels.get(rank).fixity() == Fixity.PREFIX;
    }

    private boolean operator(String token) {
        return literals.contains(token);
    }

    private static @Nullable String token(ParseTree part) {
        ParseTree node = part;
        while (!(node instanceof TerminalNode)) {
            if (node.getChildCount() != 1) {
                return null;
            }
            node = node.getChild(0);
        }
        return node.getText();
    }

    private Optional<List<String>> lex(Lexer scanner) {
        scanner.removeErrorListeners();
        scanner.addErrorListener(new BaseErrorListener() {
            @Override
            public void syntaxError(
                    Recognizer<?, ?> recognizer,
                    @Nullable Object symbol,
                    int line,
                    int column,
                    String message,
                    @Nullable RecognitionException e) {
                throw new Rejected();
            }
        });
        List<String> tokens = new ArrayList<>();
        try {
            for (Token token = scanner.nextToken(); token.getType() != Token.EOF; token = scanner.nextToken()) {
                if (token.getChannel() == Token.DEFAULT_CHANNEL) {
                    tokens.add(token.getText());
                }
            }
        } catch (Rejected | RecognitionException refused) {
            return Optional.empty();
        } catch (RuntimeException failure) {
            if (rejection.test(failure)) {
                return Optional.empty();
            }
            throw failure;
        }
        return Optional.of(tokens);
    }

    private static final class Rejected extends RuntimeException {

        private Rejected() {
            super(null, null, false, false);
        }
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

    private @Nullable String symbol(String word, int at) {
        String longest = null;
        for (String symbol : symbols) {
            if (word.startsWith(symbol, at) && (longest == null || symbol.length() > longest.length())) {
                longest = symbol;
            }
        }
        return longest;
    }

    private int level(String token, boolean leading) {
        for (int i = 0; i < levels.size(); i++) {
            Level level = levels.get(i);
            if (level.leading() == leading && level.operators().contains(token)) {
                return i;
            }
        }
        return -1;
    }
}
