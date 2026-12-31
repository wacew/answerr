package io.github.wacew.answerr;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import org.checkerframework.checker.nullness.qual.Nullable;

public sealed interface Expr {

    record Atom(String text) implements Expr {
        public Atom {
            Objects.requireNonNull(text, "text");
        }

        @Override
        public String toString() {
            return text;
        }
    }

    record Unary(String operator, Expr operand) implements Expr {
        public Unary {
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(operand, "operand");
        }

        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof Expr expr && same(this, expr);
        }

        @Override
        public int hashCode() {
            return hash(this);
        }

        @Override
        public String toString() {
            return render(this);
        }
    }

    record Binary(String operator, Expr left, Expr right) implements Expr {
        public Binary {
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }

        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof Expr expr && same(this, expr);
        }

        @Override
        public int hashCode() {
            return hash(this);
        }

        @Override
        public String toString() {
            return render(this);
        }
    }

    record Postfix(String operator, Expr operand) implements Expr {
        public Postfix {
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(operand, "operand");
        }

        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof Expr expr && same(this, expr);
        }

        @Override
        public int hashCode() {
            return hash(this);
        }

        @Override
        public String toString() {
            return render(this);
        }
    }

    record Mixfix(List<String> template, List<Expr> operands) implements Expr {
        public Mixfix {
            template = List.copyOf(template);
            operands = List.copyOf(operands);
            long holes = template.stream().filter("_"::equals).count();
            if (holes != operands.size()) {
                throw new IllegalArgumentException("'" + String.join(" ", template)
                        + "' needs as many operands as holes: " + holes + ", not " + operands.size());
            }
        }

        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof Expr expr && same(this, expr);
        }

        @Override
        public int hashCode() {
            return hash(this);
        }

        @Override
        public String toString() {
            return render(this);
        }
    }

    private static boolean same(Expr first, Expr second) {
        Deque<Expr> lefts = new ArrayDeque<>();
        Deque<Expr> rights = new ArrayDeque<>();
        lefts.push(first);
        rights.push(second);
        while (!lefts.isEmpty()) {
            Expr right = rights.pop();
            switch (lefts.pop()) {
                case Atom atom -> {
                    if (!atom.equals(right)) {
                        return false;
                    }
                }
                case Unary unary -> {
                    if (!(right instanceof Unary other) || !unary.operator().equals(other.operator())) {
                        return false;
                    }
                    lefts.push(unary.operand());
                    rights.push(other.operand());
                }
                case Binary binary -> {
                    if (!(right instanceof Binary other) || !binary.operator().equals(other.operator())) {
                        return false;
                    }
                    lefts.push(binary.left());
                    rights.push(other.left());
                    lefts.push(binary.right());
                    rights.push(other.right());
                }
                case Postfix postfix -> {
                    if (!(right instanceof Postfix other) || !postfix.operator().equals(other.operator())) {
                        return false;
                    }
                    lefts.push(postfix.operand());
                    rights.push(other.operand());
                }
                case Mixfix mixfix -> {
                    if (!(right instanceof Mixfix other) || !mixfix.template().equals(other.template())) {
                        return false;
                    }
                    mixfix.operands().forEach(lefts::push);
                    other.operands().forEach(rights::push);
                }
            }
        }
        return true;
    }

    private static int hash(Expr root) {
        int hash = 1;
        Deque<Expr> nodes = new ArrayDeque<>();
        nodes.push(root);
        while (!nodes.isEmpty()) {
            switch (nodes.pop()) {
                case Atom atom -> hash = 31 * hash + atom.text().hashCode();
                case Unary unary -> {
                    hash = 31 * hash + unary.operator().hashCode() + 1;
                    nodes.push(unary.operand());
                }
                case Binary binary -> {
                    hash = 31 * hash + binary.operator().hashCode() + 2;
                    nodes.push(binary.right());
                    nodes.push(binary.left());
                }
                case Postfix postfix -> {
                    hash = 31 * hash + postfix.operator().hashCode() + 3;
                    nodes.push(postfix.operand());
                }
                case Mixfix mixfix -> {
                    hash = 31 * hash + mixfix.template().hashCode() + 4;
                    mixfix.operands().reversed().forEach(nodes::push);
                }
            }
        }
        return hash;
    }

    private static String render(Expr root) {
        StringBuilder text = new StringBuilder();
        Deque<Object> parts = new ArrayDeque<>();
        parts.push(root);
        while (!parts.isEmpty()) {
            switch (parts.pop()) {
                case Atom atom -> text.append(atom.text());
                case Unary unary -> {
                    parts.push(")");
                    parts.push(unary.operand());
                    parts.push("(" + unary.operator() + " ");
                }
                case Binary binary -> {
                    parts.push(")");
                    parts.push(binary.right());
                    parts.push(" " + binary.operator() + " ");
                    parts.push(binary.left());
                    parts.push("(");
                }
                case Postfix postfix -> {
                    parts.push(" " + postfix.operator() + ")");
                    parts.push(postfix.operand());
                    parts.push("(");
                }
                case Mixfix mixfix -> {
                    parts.push(")");
                    int operand = mixfix.operands().size();
                    for (int i = mixfix.template().size() - 1; i >= 0; i--) {
                        String part = mixfix.template().get(i);
                        parts.push(part.equals("_") ? mixfix.operands().get(--operand) : part);
                        parts.push(i == 0 ? "(" : " ");
                    }
                }
                case String literal -> text.append(literal);
                default -> throw new IllegalStateException();
            }
        }
        return text.toString();
    }
}
