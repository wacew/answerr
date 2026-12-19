# answerr

Strict parsing, demand limits, and specification-equivalence testing for
ANTLR 4.

## Install

<details>

<summary>Using Maven</summary>

<h6 align="right">pom.xml</h6>

```xml
<dependency>
    <groupId>io.github.wacew</groupId>
    <artifactId>answerr</artifactId>
    <version>0.2.0</version>
    <scope>test</scope>
</dependency>
```

</details>

<details>

<summary>Using Gradle (Kotlin)</summary>

<h6 align="right">build.gradle.kts</h6>

```kotlin
testImplementation("io.github.wacew:answerr:0.2.0")
```

</details>

Requires Java 21 or later. `antlr4-runtime` comes from your project.

## Usage

### 1. Define a `Precedence` and a `Gate`

```java
import static io.github.wacew.answerr.AppAssertions.*;
import static io.github.wacew.answerr.Gate.Refused.Kind.*;

static final Precedence MATH =
        Precedence.lowestFirst().left("+", "-").left("*", "/").prefix("+", "-").right("^");

static final Gate<Expr> CALCULATOR =
        Gate.of(calculatorLexer::new, calculatorParser::new, calculatorParser::expression, MATH::lower);
```

### 2. Parse or assert inputs

```java
assertAdmits(CALCULATOR, "1 + 2 * 3", "(1 + (2 * 3))");
assertRefuses(CALCULATOR, "1 + * 3", SYNTAX, "*");
```

`gate.infer(input)` returns `Gate.Admitted<A>` or `Gate.Refused<A>` with no
error recovery and no trailing input. `Admitted.run()` lowers once and caches
the result; `gate.map(f)` chains onto it.

### 3. Check equivalence against a `Meaning`

```java
assertIff(CALCULATOR, MATH, Family.words("x - * ^ ( )", 6));
```

#### Result:

```text
least counterexample '- x ^ x' (#493): expected (- (x ^ x)), got ((- x) ^ x)
```

> [!WARNING]
> Lowerings and `map` run on the gate's thread, so avoid caller `ThreadLocal`
> state. Returning `null` throws `NullPointerException`.

## Refusal Kinds

Every `Gate.Refused<A>` carries `kind`, `line` (1-based), `column` (0-based code
points), `prefix`, `culprit`, `suffix`, `reason`, and `demands`.

- `LEXICAL`: lexer error or thrown `RuntimeException`[^lexer_ex]
- `SYNTAX`: first parser error, without recovery
- `TRAILING`: input remains after the entry rule
- `CAPACITY`: valid parse exceeding configured `Demands`[^post_parse]
- `STACK`: depth over 2,097,152 levels, stack overflow, or thread creation
  failure[^stack_note]

[^lexer_ex]: The reason is the exception's message, or `toString()` if null.

[^post_parse]: Checked after parsing at the earliest offending token; does not
    abort costly parses early.

[^stack_note]: Each parse and `Admitted.run()` uses a dedicated daemon thread
    sized from 4,096 up to 2,097,152 (`1 << 21`) levels, capped at
    `rules * onChannelTokens`.

> [!IMPORTANT]
> Only `LEXICAL`, `SYNTAX`, and `TRAILING` mean invalid input. `CAPACITY` always
> means valid input; `STACK` is undecided.

## Demands

Every verdict records six component-wise metrics (`Demands.zero()`,
`Demands.unlimited()` by default, `within`, `max`, and fluent setters):

- `tokens`: default-channel tokens, excluding `<EOF>`
- `depth`: parse-tree rule depth (root is 1)
- `lookahead`: max default-channel tokens examined by one prediction (min 1,
  `<EOF>` included)
- `fullContext`: full-context fallbacks (`LL_Fallback`)
- `transitions`: ATN transitions in full-context predictions
  (`LL_ATNTransitions`)
- `ambiguities`: decisions with multiple valid derivations
  (`LL_EXACT_AMBIG_DETECTION`)

```java
TINYC.capacity(c -> c.ambiguities(0)).infer("if (a) if (b) c; else d;");
```

#### Result:

```text
CAPACITY at 1:0 'if': ambiguities 1 in rule statement, over the capacity of 0: alternatives 1 and 2 both fit after reading 'if (a) if (b) c; else d;', and ANTLR takes 1
```

## Meaning and Precedence

- `Meaning<A>`: `Optional<A> of(String)` without invoking the parser;
  `Meaning.always(v)` returns `v` for all inputs
- `Precedence`: `lowestFirst()` with `left`, `right`, `nonassoc`[^nonassoc], and
  `prefix`[^prefix]; splits on whitespace, parentheses, and symbolic operators[^lexer_split]
- `Precedence.lower(ParseTree)`: folds flat chains left-to-right into `Expr`
  (`Atom`, `Unary`, `Binary`)[^lower_note]

[^nonassoc]: Rejects unparenthesized chains at the same level (`a == b == c`);
    allows `a == (b == c)`.

[^prefix]: Operand spans its own level and higher levels: `x ^ - y ^ z` becomes
    `(x ^ (- (y ^ z)))`.

[^lexer_split]: Use `tokenizedBy(lexer)` to split with an ANTLR lexer instead
    (keeps literals like `1e-5` whole). Operators cannot be empty, contain
    whitespace or parentheses, or repeat within prefix or infix levels.

[^lower_note]: Iterative (safe on deep trees); ignores `<EOF>`; throws
    `IllegalArgumentException` on unknown shapes or bare operator leaves.

## Certificates

`Answer<G, B>` is `(G -> B) -> B` (`of`, `map`, `flatMap`).
`gate.certify(input, meaning, cert)` also checks the lowered value against
`meaning`[^claim_note].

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

[^claim_note]: `Refutation` exposes `verdict()` and `claim()`. Single-line
    claims prefix the message; multi-line claims are omitted.

## Families and Assertions

- `Family.words(alphabet, maxLength)`: shortlex order starting at `""`
- `Family.of(list)` / `Family.of(size, index -> ...)`: custom indexed families
- `family.check(gate, meaning)`: returns
  `Check(queries, admitted, peak, divergence)`[^check_note]

[^check_note]: Counterexample `k` takes `k + 1` queries. Empty meaning agrees
    only with `LEXICAL`, `SYNTAX`, or `TRAILING` (no lowering runs on admitted
    mismatches). `peak()` joins the demands of admitted words checked. Ambiguous
    counterexamples say so; use `capacity(c -> c.ambiguities(0))` to reject them
    all.

Static methods in `io.github.wacew.answerr.AppAssertions`:

- `assertAdmits(gate, input)` / `(gate, input, meaning)` /
  `(gate, input, expected [, cert])`
- `assertRefuses(gate, input, kind, culprit [, cert])`
- `assertIff(gate, meaning, family)`
- `assertCounterexample(gate, meaning, family, input)`

## Tests

Tested against `calculator`, `arithmetic`, `JSON`, and `tinyc` from
[grammars-v4](https://github.com/antlr/grammars-v4), plus three small grammars
(full-context conflict vs real ambiguity, stack-exhausting action, and
leading-only signs).

## License

`answerr` is licensed under [MIT-0](LICENSE).
