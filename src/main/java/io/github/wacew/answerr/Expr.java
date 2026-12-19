package io.github.wacew.answerr;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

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
        public boolean equals(Object other) {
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
        public boolean equals(Object other) {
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
                case String literal -> text.append(literal);
                default -> throw new IllegalStateException();
            }
        }
        return text.toString();
    }
}
