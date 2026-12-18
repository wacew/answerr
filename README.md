# answerr

Strict parsing, demand limits, and specification-equivalence testing for
ANTLR 4.

## Install

Maven:

```xml
<dependency>
    <groupId>io.github.wacew</groupId>
    <artifactId>answerr</artifactId>
    <version>0.1.0</version>
    <scope>test</scope>
</dependency>
```

Gradle:

```kotlin
testImplementation("io.github.wacew:answerr:0.1.0")
```

Requires Java 21 or later. `antlr4-runtime` comes from your project.

## Example

```java
import static io.github.wacew.answerr.AppAssertions.*;
import static io.github.wacew.answerr.Gate.Refused.Kind.*;

class CalculatorTest {

    static final Precedence MATH =
            Precedence.lowestFirst().left("+", "-").left("*", "/").prefix("+", "-").right("^");

    static final Gate<Expr> CALCULATOR =
            Gate.of(calculatorLexer::new, calculatorParser::new, calculatorParser::expression, MATH::lower);

    @Test
    void calculator() {
        assertAdmits(CALCULATOR, "1 + 2 * 3", "(1 + (2 * 3))");
        assertRefuses(CALCULATOR, "1 + * 3", SYNTAX, "*");
        assertIff(CALCULATOR, MATH, Family.words("x - * ^ ( )", 6));
    }
}
```

`Gate.of` takes the generated lexer and parser, the entry rule, and a lowering
that turns an admitted parse tree into your own value. `assertIff` compares the
gate against `MATH` on every word of up to six tokens in order and stops at the
first counterexample. On `calculator.g4` the test fails, because the grammar
binds the sign tighter than the power:

```
- x ^ x (#493): expected (- (x ^ x)), got ((- x) ^ x)
```

## Overview

### Meaning

`Meaning<A>` maps an input to a value of type `A`, or to nothing, without
invoking the parser. `Precedence` builds one from an operator table, lowest
level first, and splits its input at spaces, parentheses, and symbolic
operators; `tokenizedBy(lexer)` splits it with an ANTLR lexer instead, which
keeps literals such as `1e-5` whole. `Precedence.lower` turns a parse tree over
the same operators into an `Expr`, folding flat operator chains to the left, and
throws `IllegalArgumentException` on shapes it does not recognize.

### Exact parsing

`gate.infer(input)` runs without error recovery and does not ignore trailing
input. It admits the input or refuses it as `LEXICAL`, `SYNTAX`, `TRAILING`, or
`CAPACITY` at the failing token, keeping the prefix before it and the suffix
after it.

The gate supplies its own stack: each parse, and each `run()` of an admitted
tree, happens on a thread sized for the input. Input that needs more than about
two million levels is refused as `STACK`, the only refusal that does not depend
on whether the input is valid.

### Demands and capacity

Every verdict records the `Demands` of the parse:

- `tokens`: tokens on the default channel
- `depth`: parse-tree depth
- `lookahead`: the most tokens a single prediction examined
- `fullContext`: predictions that needed full context
- `transitions`: ATN transitions taken by those predictions
- `ambiguities`: decisions where the input really has two derivations

Demands depend only on the input and the grammar.
`gate.capacity(c -> c.lookahead(1))` bounds them. Input that parses but exceeds
a bound is refused as `CAPACITY`, so `CAPACITY` always means valid input.
Nothing is bounded by default.

### Admitted trees

`Gate.Admitted` can only be created by a `Gate`. `run()` executes the lowering
function on the admitted tree.

### Certificates

`Answer<G, B>` is the answer monad `(G -> B) -> B`.
`gate.certify(input, certificate)` returns the gate's ticket; if the gate
refuses, the certificate receives the refutation and the call ends in
`Refutation`. `gate.certify(input, meaning, certificate)` also requires the
admitted value to equal the meaning's, which is what
`assertAdmits(gate, input, meaning)` checks.

### Input families

`Family.words(alphabet, n)` enumerates every word of up to `n` tokens in
shortlex order, and `Family.of(n, i -> ...)` builds any indexed family.
Reporting counterexample `k` takes `k + 1` queries.

## Tests

The tests run against `calculator`, `arithmetic`, `JSON`, and `tinyc` from
[grammars-v4](https://github.com/antlr/grammars-v4), plus two small grammars:
one that separates real ambiguity from a resolvable full-context conflict, and
one whose action exhausts the stack.

## License

[MIT-0](LICENSE).
