# OpenRewrite on the six JUnit migration cases

On 29 December 2026 the input module ran **nine invocations successfully**.
OpenRewrite applied `org.openrewrite.java.testing.junit5.JUnit4to5Migration`
in one invocation on the module. It changed seven of eight Java files and removed
JUnit 4 and Vintage from the POM. The recipe completed successfully. A fresh
build of its output stopped at test compilation with **26 errors**.

These are deliberately difficult cases derived from public issue reports.
They measure specific behaviors of the pinned versions. They do not measure
the success rate on arbitrary projects. The [IDE protocol](../ide-protocol.md)
uses the same Java inputs.

## What happened in each case

For diagnosis, each case was compiled and tested separately with the generated
POM and the corresponding unmodified output sources. No recipe was rerun on
an isolated case. The [Maven excerpts](observed/maven.txt) include exit codes
and the combined compiler diagnostics. The [baseline](observed/before) and
[isolated](observed/isolated) Surefire reports omit machine properties. Logs use
relative paths. Only compilable cases produced post-migration test reports.

| Issue | Isolated result | Evidence in the generated code or test report |
| --- | --- | --- |
| [#1123](https://github.com/openrewrite/rewrite-testing-frameworks/issues/1123) | 6 compiler errors | This fixture has a nested lookup class and an existing static mock handle. References to an undeclared `mockIssue1123Test` prevent compilation before the duplicate registrations can run. |
| [#1124](https://github.com/openrewrite/rewrite-testing-frameworks/issues/1124) | 1 compiler error | The generated `Throwable` variable is incompatible with `CustomMatcher<NoSuchFileException>`. |
| [#1125](https://github.com/openrewrite/rewrite-testing-frameworks/issues/1125) | [2 setup errors](observed/isolated/TEST-cases.Issue1125Test.xml) | In both constructor-injected rows, `prepareLabel()` reads a null field before the test calls the generated initializer. |
| [#1126](https://github.com/openrewrite/rewrite-testing-frameworks/issues/1126) | 6 compiler errors | The unchanged superclass still imports `Parameters`. The converted subclass retains `RunWith` and `Parameterized`. All three require JUnit 4. |
| [#1167](https://github.com/openrewrite/rewrite-testing-frameworks/issues/1167) | 13 compiler errors | The custom rule still needs JUnit 4. The independent [control](observed/isolated/TEST-cases.Issue1167ControlTest.xml) passes when run alone on Jupiter. |
| [#1207](https://github.com/openrewrite/rewrite-testing-frameworks/issues/1207) | [1 setup error](observed/isolated/TEST-cases.Issue1207Test.xml) | The second hook ran before initialization. Ordering of peer hooks within one class is unspecified. The failure demonstrates a fragile dependency in this fixture. |

## Reproduce the combined run

Use Bash, Maven 3.10.2, Temurin 25.0.5 and `sha256sum`. The compiler targets Java
21 with all lint checks enabled and warnings treated as errors. The [POM](pom.xml)
pins Maven plugin 6.46.1 and testing recipes 3.44.0. The run used Rewrite Java
8.89.0, JUnit 4.13.2, Jupiter and Vintage 6.1.3, Hamcrest 3.0 and Mockito 5.25.0.
The [tool checksums](tools.sha256) are relative to the Maven local repository.

Start in this directory. Set `CASES_CHECKOUT` to the root of the unpacked
[fixture revision](https://github.com/carstenartur/sandbox/archive/6029452409e2ae835ab28f6f6c3bbc3525773b96.zip).
Only its [before sources](https://github.com/carstenartur/sandbox/tree/6029452409e2ae835ab28f6f6c3bbc3525773b96/qa/migration-cases/src/before/java/cases)
enter the run. The POM here enables the recipe and uses the conventional
`src/test/java` directory. Every write goes to a fresh trial directory or the
Maven cache. Allow Maven Central access for dependencies.

```bash
set -eu
evidence=$PWD
root=$(cd "${CASES_CHECKOUT:?Set the fixture checkout root}" && pwd)
sources="$root/qa/migration-cases/src/before/java/cases"
trial=$(mktemp -d)
cd "$trial"
mkdir -p baseline/src/test/java candidate checked
cp "$evidence/pom.xml" baseline/
cp -R "$sources" baseline/src/test/java/
(cd baseline && sha256sum -c "$evidence/input.sha256")
mvn -B -ntp -f baseline/pom.xml test
cp -R baseline/pom.xml baseline/src candidate/
MAVEN_OPTS="-Xmx280m -XX:ActiveProcessorCount=2 -XX:+UseSerialGC -XX:TieredStopAtLevel=1" \
  mvn -B -ntp -f candidate/pom.xml org.openrewrite.maven:rewrite-maven-plugin:6.46.1:run \
  -Drewrite.pomCacheEnabled=false -Drewrite.failOnInvalidActiveRecipes=true
(cd candidate && sha256sum -c "$evidence/output.sha256")
cp -R candidate/pom.xml candidate/src checked/
```

The recipe goal compiles the original sources before rewriting them. Building
a clean copy prevents those class files from affecting the result. Inspect the
diff and run the combined check. The recorded compilation exit code was 1.

```bash
diff -ru --exclude=target baseline candidate > migration.diff || test "$?" -eq 1
mvn -B -ntp -f checked/pom.xml test || echo "Combined check exited with $?"
```

## Isolate symptoms without editing the generated files

Continue in the same shell and trial directory. The file selection includes
the inherited provider for #1126 and both classes for #1167. The extra
`1167Control` run checks the independent class alone.

```bash
for issue in 1123 1124 1125 1126 1167 1167Control 1207
do
  dir="separate/$issue"
  mkdir -p "$dir/src/test/java/cases"
  cp candidate/pom.xml "$dir/"
  cp candidate/src/test/java/cases/Issue"$issue"*.java "$dir/src/test/java/cases/"
  result=0
  mvn -B -ntp -f "$dir/pom.xml" test > "$dir/build.log" 2>&1 || result=$?
  printf '%s exit %s\n' "$issue" "$result"
done
```

Compare each build log and any files under `target/test/surefire-reports`
with the recorded evidence. A checksum mismatch means the inputs or output
differ. Record that run separately before interpreting its diagnostics.
