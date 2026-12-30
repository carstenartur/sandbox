# What a green build can miss

A passing build can hide an extra test invocation, a change of overload or a different byte sequence. The examples below separate observations about archived code from checks that run on a fresh checkout.

## Compare the Java implementations

Use a full JDK 25. From the repository root run

```sh
cd qa/demos/refactoring-review
java ReviewExamples.java
```

The program compiles the original and generated PNG filters in isolated directories. It invokes the two implementations with identical input, stops on a disagreement and deletes its temporary classes. No Eclipse workspace, network or build server is required.

On OpenJDK 25.0.5.1 the results were

```text
Apache Commons Imaging Paeth: 16,777,216 byte triples and 60 scanlines agree
Stream and loop [boxed:1, boxed:2], primitive control [primitive:1, primitive:2]
UTF-8 C3 A4, Latin-1 E4
```

Numeric separators depend on the default locale. The overload control deliberately changes the argument type. The encoding check compares bytes for U+00E4 and tests how a mismatched decoder reads a UTF-8 word.

## Paeth source and provenance

The [input](paeth/before/ScanlineFilterPaeth.java) is from Apache Commons Imaging 1.0.0-alpha6. The [generated file](paeth/after/ScanlineFilterPaeth.java) is the modified version produced by a Sandbox 1.3.13 development build with Regelsuche 0.5.5 under `PRESERVE_JAVA`. Both files retain their original bytes for comparison with the [recorded checksums and results](paeth/review-summary.json). The summary selects fields from the archived review report. It contains no timing data.

To verify the source files with a SHA-256 utility, run the following command from this directory and compare the two digests with `sourceEntrySha256` and `generatedSha256`, respectively.

```sh
sha256sum paeth/before/ScanlineFilterPaeth.java paeth/after/ScanlineFilterPaeth.java
```

The [release test](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_math_cleanup_test/src/org/sandbox/jdt/math/tests/NewUpstreamMathPilotTest.java#L53-L118) generates a candidate again. This replay compiles the saved candidate. It compares all 256 cubed byte triples and samples rows of five lengths at six pixel widths with and without a previous row. The [PNG specification](https://www.w3.org/TR/png-3/#9Filters-filter-type-4-Paeth) defines the tie order. [libpng already used the two differences](https://github.com/pnggroup/libpng/blob/v1.6.39/pngrutil.c#L4012-L4031).

The files from Apache Commons Imaging and the modified filter retain the Apache License 2.0. See the [license](paeth/LICENSE.txt) and [notice](paeth/NOTICE.txt). The replay program and setup script use EPL-2.0.

## Further checks

- [Compare the six JDT UI tests](../../../docs/qa/eclipse-community-java-modernization.md#the-three-file-pilot) and [review the separate suite rehearsal](../../../docs/qa/eclipse-community-java-modernization.md#rechecking-the-migration). These are records of historical runs. The [discovery demo](../../../docs/articles/junit-test-inventory.md) reproduces the separate three, four, three result.
- [Inspect the original workbench capture and checksum](../../../docs/qa/eclipse-community-java-modernization.md#native-eclipse-captures-for-figures-1-and-2) and the [Sandbox 1.3.12 overload test](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/StreamChainToLoopTest.java#L329-L337).
- [Try the full UTF-8 rule with two positive and two negative cases](../../../docs/articles/project-rule-utf8.md). The input here is U+00E9.
- [Check the released CLI and build a local 1.3.12 runtime](runtime.md). This uses the Eclipse sample supplied with the release.
