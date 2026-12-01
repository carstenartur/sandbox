# Sandbox JMH Benchmarks

This module contains JMH (Java Microbenchmark Harness) performance benchmarks for the Sandbox project. It provides continuous performance tracking and visualization through GitHub Actions and GitHub Pages.

## Overview

The benchmark suite includes:

- **ASTParsingBenchmark** - Measures Eclipse JDT AST parsing performance for various code sizes
- **PatternMatchingBenchmark** - Compares AST visitor vs regex approaches for pattern detection
- **LoopTransformBenchmark** - Benchmarks loop model construction and stream code generation

## Running Benchmarks Locally

### Prerequisites

- Java 25
- Maven 3.6 or later

### Build the Benchmark JAR

```bash
# From project root
mvn clean package -pl sandbox-benchmarks

# Or from this directory
cd sandbox-benchmarks
mvn clean package
```

This creates `target/benchmarks.jar` (uber-jar with all dependencies).

### Run All Benchmarks

Run the suite from the repository root so the registered mathematics fixture
paths resolve. The Maven `run-benchmarks` profile uses this directory as well.

```bash
java -jar sandbox-benchmarks/target/benchmarks.jar -foe true
```

### Run Specific Benchmark

```bash
# Run only ASTParsingBenchmark
java -jar sandbox-benchmarks/target/benchmarks.jar ASTParsingBenchmark

# Run specific method
java -jar sandbox-benchmarks/target/benchmarks.jar ASTParsingBenchmark.parseASTWithoutBindings
```

### Retained array publication

`ArrayAppendPublicationBenchmark` compares repeated `Arrays.copyOf` with the
cleanup's `ArrayList` builder and final `toArray(new String[0])`. It checks
the published values before timing and includes empty inputs, duplicates and
null elements. To reproduce the short allocation run from #1381:

```bash
java -jar sandbox-benchmarks/target/benchmarks.jar ArrayAppendPublicationBenchmark \
  -f 2 -wi 2 -w 250ms -i 3 -r 250ms -t 1 -jvmArgs '-Xms64m -Xmx128m' \
  -prof gc -foe true -rf json -rff array-append.json
```

On OpenJDK 25.0.5 with JMH 1.37, the normalized allocated bytes per
operation (rounded) were:

| Input elements | Repeated array copy | List with array return |
| ---: | ---: | ---: |
| 0 | 16 | 16 |
| 1 | 40 | 96 |
| 16 | 848 | 336 |
| 256 | 136,209 | 5,576 |
| 1,024 | 2,117,723 | 19,128 |

For `n` appended elements, repeated growth copies `n * (n - 1) / 2` existing
references before the tail writes. The list grows its backing array as needed
and copies the final `n` elements to the returned array. A one-element run
allocated more with the builder on this JVM. The benchmark has no elapsed-time
or allocation threshold.

### Generate JSON Output

```bash
java -jar sandbox-benchmarks/target/benchmarks.jar -foe true -rf json -rff results.json
```

### Common JMH Options

```bash
# Quick run with fewer iterations
java -jar sandbox-benchmarks/target/benchmarks.jar -foe true -i 3 -wi 2 -f 1

# Run with specific thread count
java -jar sandbox-benchmarks/target/benchmarks.jar -foe true -t 4

# List all available benchmarks
java -jar sandbox-benchmarks/target/benchmarks.jar -l

# Help
java -jar sandbox-benchmarks/target/benchmarks.jar -h
```

## Adding New Benchmarks

1. Create a new class in `src/main/java/org/sandbox/benchmarks/`
2. Add JMH annotations:

```java
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3)
@Measurement(iterations = 5)
@Fork(1)
@State(Scope.Benchmark)
public class MyBenchmark {
    
    @Setup
    public void setup() {
        // Initialize benchmark state
    }
    
    @Benchmark
    public void myBenchmarkMethod() {
        // Code to benchmark
    }
}
```

3. Rebuild the benchmark JAR: `mvn clean package`
4. Run your new benchmark: `java -jar target/benchmarks.jar MyBenchmark`

## CI/CD Integration

### GitHub Actions Workflow

The `.github/workflows/benchmark.yml` workflow:

- Triggers on push/PR to main when the parent POM, benchmark modules, or covered core modules change
- Can be manually triggered via `workflow_dispatch`
- Builds and runs all benchmarks with JSON output
- Uses `benchmark-action/github-action-benchmark@v1` to:
  - Store results in the `gh-pages` branch
  - Generate interactive performance charts
  - Alert on 15% performance regression
  - Comment on PRs when regressions are detected

### Viewing Performance Charts

Performance charts are available at:
```
https://carstenartur.github.io/sandbox/dev/bench/
```

The visualization shows:
- Performance trends over time
- Comparison between commits
- Regression alerts
- Historical data

### Triggering Benchmarks Manually

1. Go to Actions tab in GitHub
2. Select "Benchmark" workflow
3. Click "Run workflow"
4. Select branch and click "Run workflow"

### Comparing hosted runs

Four verified JMH artifacts from November 30, 2026 shared all 58 case identities, units, and
settings. They used JMH 1.37, Temurin 25.0.5+8, and Ubuntu 26.04 runner image `20261122.9.1`.

| Source | Runner | Cases over 1.15× baseline | Median ratio | `queryIsOptional` (ns/op) |
| --- | --- | ---: | ---: | ---: |
| [`7678667` baseline](https://github.com/carstenartur/sandbox/actions/runs/46461006481) | Azure `centralus` | — | — | 0.241 |
| [First PR #2044 run](https://github.com/carstenartur/sandbox/actions/runs/46509000613) | AWS `us-west-2` | 32 | 1.216× | 11.745 |
| [Final PR #2044 run](https://github.com/carstenartur/sandbox/actions/runs/46513489759) | Azure `westus3` | 55 | 1.607× | 0.373 |
| [`5989cf5` after merge](https://github.com/carstenartur/sandbox/actions/runs/46527705640) | AWS `us-west-2` | 31 | 1.170× | 11.768 |

The first PR and post-merge runs agreed within a factor of 1.15 on 53 of 58 cases. Compared with
the earlier `7678667` baseline, their four largest ratios ranged from 47.6× to 48.9× and came from
fixed-input queries. The same group of higher timings already appeared in
[earlier main results](https://carstenartur.github.io/sandbox/dev/bench/).
Runner assignment and source revision varied together. The artifacts establish run-to-run
variation and leave its exact cause unresolved. Most cases had one JVM fork, so the five
measurement iterations in those cases capture within-fork variation.

The AST API boolean checks use matching and nonmatching inputs prepared at trial setup.
The paired manual and fluent checks use the same underlying inputs. The older cases timed
literal expressions that could include builder work. JMH includes the new parameters in the
result keys, giving the query cases a separate series in the historical charts.

### Reproducing a comparison on one host

Build the two revisions in separate checkouts using the same JDK and a separate Maven local
repository for each checkout. Both builds can install dependencies with the same snapshot version.
Set `maven_repo` to the absolute path for the current checkout and run these commands from each
checkout's root.

```bash
./mvnw -Dmaven.repo.local="$maven_repo" -N -DskipTests install
./mvnw -Dmaven.repo.local="$maven_repo" -f sandbox-functional-converter-core/pom.xml clean install -DskipTests
./mvnw -Dmaven.repo.local="$maven_repo" -f sandbox-ast-api/pom.xml clean install -DskipTests
./mvnw -Dmaven.repo.local="$maven_repo" -f sandbox-benchmarks/pom.xml clean package
```

Record `java -version` and `lscpu`. Run the following four times on the same host in baseline,
candidate, candidate, baseline order. Set `result_file` to a different absolute path for each
run. Compare the per-fork times and `gc.alloc.rate.norm` for matching case identities.

```bash
java -jar sandbox-benchmarks/target/benchmarks.jar \
  '.*(TypeInfoBenchmark\.(queryIsOptional|oldStyleTypeCheck|createSimpleType)|ASTParsingBenchmark\.parseASTWithBindings)$' \
  -p codeSize=small -f 3 -wi 3 -w 2s -i 5 -r 2s -t 1 -foe true -prof gc \
  -rf json -rff "$result_file"
```

## Benchmark Best Practices

1. **Avoid Dead Code Elimination**: JMH will warn if your benchmark result is unused
   - Return values from `@Benchmark` methods
   - Use `Blackhole.consume()` for side effects

2. **Warm-up is Essential**: JVM JIT compilation needs warm-up
   - Default: 3 warm-up iterations
   - Adjust with `@Warmup(iterations = N)`

3. **Fork JVMs**: Run benchmarks in separate JVM instances
   - Default: `@Fork(1)`
   - Use `@Fork(0)` only for debugging

4. **State Management**: Use `@State` for benchmark data
   - `Scope.Benchmark` - shared across threads
   - `Scope.Thread` - one instance per thread
   - `Scope.Group` - shared within thread group

5. **Time Units**: Choose appropriate units
   - `NANOSECONDS` for very fast operations (< 1μs)
   - `MICROSECONDS` for typical operations (1μs - 1ms)
   - `MILLISECONDS` for slow operations (> 1ms)

## Module Architecture

This is a standalone Maven module (not Tycho/OSGi):

- **Packaging**: JAR (not eclipse-plugin)
- **Build**: Standard Maven with Shade plugin
- **Dependencies**:
  - JMH 1.37 (core + annotation processor)
  - `sandbox-functional-converter-core` (for loop transformation benchmarks)
  - Eclipse JDT Core standalone (for AST operations without OSGi)

## Dependencies

The benchmark module depends on:

1. **sandbox-functional-converter-core** - Plain Java module for loop transformations
2. **Eclipse JDT Core** - Standalone JAR for AST parsing (no OSGi required)

Build the core module first:
```bash
mvn clean install -pl sandbox-functional-converter-core
```

## Troubleshooting

### Build Fails with "Could not find artifact"

Make sure the core module is installed:
```bash
mvn clean install -pl sandbox-functional-converter-core
```

### Benchmarks Run Too Slowly

Reduce iterations for quick testing:
```bash
java -jar sandbox-benchmarks/target/benchmarks.jar -foe true -i 2 -wi 1 -f 1
```

### Out of Memory Errors

Increase JVM heap:
```bash
java -Xmx2g -jar sandbox-benchmarks/target/benchmarks.jar -foe true
```

## References

- [JMH Documentation](https://github.com/openjdk/jmh)
- [JMH Samples](https://hg.openjdk.java.net/code-tools/jmh/file/tip/jmh-samples/src/main/java/org/openjdk/jmh/samples/)
- [github-action-benchmark](https://github.com/benchmark-action/github-action-benchmark)
