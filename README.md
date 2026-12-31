# answerr

Strict parsing, demand limits, and specification-equivalence testing for
ANTLR 4.

`assertIff` finds the first input where grammar and specification disagree:

```java
assertIff(CALCULATOR, MATH, Family.words("x - * ^ ( )", 6));
```

```text
least counterexample '- x ^ x' (#493): expected (- (x ^ x)), got ((- x) ^ x)
```

## Install

<details>

<summary>Using Maven</summary>

<h6 align="right">pom.xml</h6>

```xml
<dependency>
    <groupId>io.github.wacew</groupId>
    <artifactId>answerr</artifactId>
    <version>0.3.0</version>
    <scope>test</scope>
</dependency>
```

</details>

<details>

<summary>Using Gradle (Kotlin)</summary>

<h6 align="right">build.gradle.kts</h6>

```kotlin
testImplementation("io.github.wacew:answerr:0.3.0")
```

</details>

Requires Java 21 or later. `antlr4-runtime` comes from your project.

## Usage

### 1. Define a `Precedence` and a `Gate`

```java
import io.github.wacew.answerr.*;
import java.util.List;
import static io.github.wacew.answerr.GateAssertions.*;
import static io.github.wacew.answerr.Gate.Refused.Kind.*;

static final Precedence MATH =
        Precedence.lowestFirst().left("+", "-").left("*", "/").prefix("+", "-").right("^");

static final Gate<Expr> CALCULATOR =
        Gate.of(calculatorLexer::new, calculatorParser::new, calculatorParser::expression, MATH::lower);
```

### 2. Parse or assert inputs

```java
assertAdmits(CALCULATOR, "1 + 2 * 3", "(1 + (2 * 3))");
assertValue(CALCULATOR, "x", new Expr.Atom("x"));
assertRefuses(CALCULATOR, "1 + * 3", SYNTAX, 1, 4, "*");
```

`assertValue` uses `equals`. In `assertRefuses`, you can omit the position, the
offending text or both. `assertAdmits(gate, input)` alone parses without
lowering.

`gate.infer(input)` requests tokens on demand, stops at the first error, and
returns `Gate.Admitted<A>` or `Gate.Refused<A>`. Admission requires a complete
parse through `<EOF>` without recovery. `Admitted.run()` lowers once, through
any `map` steps, and keeps its value or its exception.

> [!WARNING]
>
> - The gate lexes, parses, and lowers on its own threads, so avoid caller
>   `ThreadLocal` state.
> - Grammar actions can run more than once: a retry on a deeper stack starts
>   over with a fresh lexer and parser.
> - Parser actions can guide the lexer only for tokens that lookahead has yet to
>   buffer.
> - A `catch` can hide errors that the generated parser throws itself, such as a
>   failed predicate, `{...}?`, or a stack overflow.

## Lexers

```java
var json = Gate.lexer(JSONLexer::new);
assertTokens(json, "1e3\n-2",
        token(JSONLexer.NUMBER, "1e3"),
        token(JSONLexer.NUMBER, "-2").at(2, 0));
assertRefuses(json, "1\n@", LEXICAL, 2, 0);
```

`Gate.lexer` returns default-channel tokens as a `List<Lexeme>`, excluding EOF.
Each retains its type, emitted text and position. Positions start at `1:0`. Pass
a channel, as in `Gate.lexer(JavaLexer::new, Token.HIDDEN_CHANNEL)`, to read
that one instead.

## Refusal Kinds

- `LEXICAL`: lexer error, or an exception declared with
  `gate.lexicalErrors(type)`; any other propagates
- `SYNTAX`: first parser error
- `TRAILING`: input left after the entry rule
- `CAPACITY`: valid input over the configured `Demands`
- `STACK`: deeper than 2,097,152 levels, endless recursion in an action or a
  predicate, or no thread to run on

An exception that knows where the error is can say so:
`gate.lexicalErrors(BadNumber.class, BadNumber::span)` takes an inclusive ANTLR
`Interval` of code points. Each call declares one more type.

> [!IMPORTANT]
> Only `LEXICAL`, `SYNTAX`, and `TRAILING` mean invalid input. `CAPACITY` always
> means valid input; `STACK` is undecided.

## Demands

`gate.capacity(...)` checks demands after successful recognition. The limits
never stop a scan or parse early.

- `tokens`: tokens read on the gate's channel, including lookahead and excluding
  `<EOF>`
- `depth`: rule nesting, with the root at 1
- `lookahead`: the most tokens one prediction reads, `<EOF>` included
- `fullContext`: full-context fallbacks
- `transitions`: ATN transitions in full-context predictions
- `ambiguities`: decisions with more than one valid derivation

`assertIff(gate, meaning, family).peak()` is the smallest capacity that admits
every valid input in the family.

```java
TINYC.capacity(c -> c.ambiguities(0)).infer("if (a) if (b) c; else d;");
```

#### Result:

```text
CAPACITY at 1:0 'if': the ambiguities demand is 1 in rule statement, over the capacity of 0: alternatives 1 and 2 both fit after reading 'if (a) if (b) c; else d;', and ANTLR takes 1
```

## Meaning and Precedence

- `Meaning<A>`: `Optional<A> of(String)`, computed without the parser
- `Precedence.lowestFirst()`: levels from loosest to tightest, with `left`,
  `right`, `nonassoc`, `prefix`, `postfix`, and `mixfix`, where `_` marks a
  hole, as in `mixfix("_", "?", "_", ":", "_")`
- `tokenizedBy(lexer)`: splits the input with the grammar's lexer
- `lower(tree)`: folds a parse tree into `Expr`, each flat node from left to
  right

## Certificates

`Answer<G, B>` is `(G -> B) -> B`. `gate.certify(input, cert)` throws a
`Refutation` that leads with the claim:

```java
for (Path path : programs) {
    PROGRAM.certify(Files.readString(path), Answer.of(path));
}
```

#### Result:

```text
config.json: SYNTAX at 3:10 ',': mismatched input ',' expecting {'{', '[', 'true', 'false', 'null', STRING, NUMBER}
3 |   "port": ,
  |           ^
```

## Families and Assertions

```java
var ops = List.of("+", "-", "*", "/");
var expressions = Family.product(List.of("x"), ops, List.of("y"), ops, List.of("z"));
assertIff(CALCULATOR, MATH, expressions);
```

- `Family.words(alphabet, maxLength)`: every word up to `maxLength`, in shortlex
  order
- `Family.words(symbols, separator, maxLength)`: the same with a separator; `""`
  fuses tokens
- `Family.of(list)` / `Family.of(size, index -> ...)`: any indexed inputs
- `Family.product(...)` combines lists or families, varying the last factor
  fastest. Pass a separator first to override the default space.
- `family.repeat(n, separator)` takes the product of `n` copies. The separator
  defaults to a space.
- `family.map(f)` transforms inputs lazily. `family.concat(other)` appends a
  family.
- `family.check(gate, meaning)` / `family.checkLanguage(gate, predicate)`: the
  first divergence in family order
- `family.parallel()`: the same result on every core, for thread-safe callbacks

`assertCounterexample` matches the first divergence, including `CAPACITY` and
`STACK`. Its `verdict()` gives the cause.

## Tests

Tested against `calculator`, `arithmetic`, `JSON`, and `tinyc` from
[grammars-v4](https://github.com/antlr/grammars-v4), plus six small grammars.

## License

`answerr` is licensed under [MIT-0](LICENSE).
