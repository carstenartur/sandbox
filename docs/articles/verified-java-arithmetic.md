# When can Java factor out a multiplier?

For three local `int` values, replacing `x * y + x * z` with `x * (y + z)`
preserves the result even when a product overflows. Change all three variables
to `double` and the same edit can turn `NaN` into zero.

Try `x = Double.MAX_VALUE`, `y = 2.0` and `z = -2.0`. The two products
overflow to opposite infinities. Adding them yields `NaN`. In the factored
expression, the addition happens first and yields zero. Multiplying that
zero by the largest finite positive double gives `0.0`.

## What the verifier checks

Java's ordinary [integer arithmetic](https://docs.oracle.com/javase/specs/jls/se25/html/jls-4.html#jls-4.2.2)
keeps the low 32 bits of each `int` sum and product. The distributive law
holds modulo 2³². The [demo](../../qa/demos/math/VerifiedJavaArithmetic.java)
gives the Regelsuche SDK the original typed expression and asks it to search
under `PRESERVE_JAVA`. It checks that the returned expression tree contains
the expected factorization, then calls `reverify` on that candidate.

A separate Java loop compares both forms for every triple drawn from
`Integer.MIN_VALUE`, −2, −1, 0, 1, 2 and `Integer.MAX_VALUE`. These 343
examples exercise overflow and sign changes. The SDK verification and the
sample comparisons are separate checks.

## Replay with Sandbox 1.3.12

Use JDK 25 and the [released mathematics plug-in](https://github.com/carstenartur/sandbox/tree/gh-pages/releases/1.3.12/plugins).
Set `CLI` to the extracted Sandbox installation containing `plugins/`.
The [runtime manifest](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_math_cleanup/lib/qualification.json)
identifies the embedded Regelsuche optimization SDK 0.5.5.
Run these commands from the repository root on Linux or macOS.

```bash
work=$(mktemp -d)
unzip -qj "$CLI/plugins/sandbox_math_cleanup_1.3.12.jar" 'lib/*.jar' -d "$work"
javac -J-XX:+UseSerialGC -J-Xmx100m -J-XX:ActiveProcessorCount=1 \
  -Xlint:all -Werror -cp "$work/*" -d "$work" qa/demos/math/VerifiedJavaArithmetic.java
java -XX:+UseSerialGC -Xmx100m -XX:ActiveProcessorCount=1 \
  -cp "$work:$work/*" VerifiedJavaArithmetic
```

The run on Temurin 25.0.5 printed

```text
Verified int candidate: x * (y + z)
Matching int triples: 343
double: NaN vs 0.0
```

## From arithmetic to a source edit

If `x` were `readNext()`, factoring it out would remove a call. A Java
cleanup must account for evaluation order, exceptions and observable effects.
Sandbox's [source regression](../../sandbox_math_cleanup_test/src/org/sandbox/jdt/math/tests/JavaTaskOptimizationTest.java)
illustrates this with two writes to an array. The optimized method returns
the original value directly, but keeps both writes. Even a one-element array
must retain the first write when the second throws.

The standalone demo exercises the SDK directly. The Eclipse cleanup has its
own source checks. Neither the number of arithmetic operations nor this
experiment measures elapsed time.
