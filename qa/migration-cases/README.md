# Six migration problems, nine test invocations

These independently written Java inputs distil public reports. The `after` tree is a hand-written reference for acceptable behaviour. A tool must be run separately on a fresh copy of `before`. Keep both engines available until the last legacy user is gone.

| Report | What the example checks |
| --- | --- |
| [1167](https://github.com/openrewrite/rewrite-testing-frameworks/issues/1167) | A custom rule wraps the test and closes. A separate control can migrate while this class stays on Vintage. |
| [1126](https://github.com/openrewrite/rewrite-testing-frameworks/issues/1126) | The public superclass supplies both rows. |
| [1125](https://github.com/openrewrite/rewrite-testing-frameworks/issues/1125) | Both constructor arguments are available during the single setup for each row. |
| [1124](https://github.com/openrewrite/rewrite-testing-frameworks/issues/1124) | A typed matcher verifies the missing filename, beyond the exception type. |
| [1123](https://github.com/openrewrite/rewrite-testing-frameworks/issues/1123) | Two stubs share one static mock. The real method works after close. |
| [1207](https://github.com/openrewrite/rewrite-testing-frameworks/issues/1207) | Two setup methods depend on execution order. The reference makes that dependency explicit. JUnit 4 offers no general within-class order guarantee. |

From the repository root with Java 25, run these independent builds.

```sh
./mvnw -f qa/migration-cases -Dvariant=before clean test
./mvnw -f qa/migration-cases -Dvariant=after clean test
./mvnw -f qa/migration-cases -Dvariant=candidate -Dcase.sources=/absolute/path/to/copied/java clean test
```

Each variant has its own `target/<variant>/surefire-reports`. Expect 9 passes, 0 skips in each reference. The four explicit renames in [expected.json](expected.json) follow the two providers in declaration order under Surefire 3.7.0. Review them again for any other provider or output. Inspect class and engine changes too. Leaving the input entirely unchanged preserves the test inventory but migrates nothing. For a negative control change only the thrown filename to `other.csv` in a temporary copy. The matcher must reject it.
