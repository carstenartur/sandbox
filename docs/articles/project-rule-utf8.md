# Turn a code review comment into a reusable refactoring

“Use `StandardCharsets.UTF_8` here.” The reviewer points to a call on a
`String`. A few files away, the same spelling occurs on a device API.
Both APIs accept a `Charset`, so even a clean build could hide the wrong edit.
In our [demo](../../qa/demos/rule), changing the device overload turns byte
`2A` into `63`.

## Keep the literal, generalize the receiver

Copy the three files from `qa/demos/rule/src` into an Eclipse Java project.
Change `text.getBytes("UTF-8")` in Export to
`text.getBytes(java.nio.charset.StandardCharsets.UTF_8)`. Leave the edit
unsaved and choose **Sandbox TriggerPattern → Generalize this change…**.
Narrow both expressions to the calls. In **Choose variables to generalize…**,
select only `text`. Add the guard shown in the [saved rule](../../qa/demos/rule/utf8.sandbox-hint).

```text
<!binding-policy: required>

$text.getBytes("UTF-8")
:: $text instanceof java.lang.String && sourceVersionGE(7)
=> $text.getBytes(java.nio.charset.StandardCharsets.UTF_8)
;;
```

The placeholder accepts both `text` and `label`. Keeping the literal protects
Latin-1. Requiring a resolved String receiver excludes Device. The source
level check covers the Java 7 introduction of StandardCharsets.

## Inspect the proposal and test the bytes

With Bash and JDK 25, run these checks from the repository root.
The first uses only the JDK. It verifies the original bytes for `é` and the
device response. Expect `C3 A9` twice, then `E9` and `2A`.

```bash
cd qa/demos/rule
out=$(mktemp -d)
javac -encoding UTF-8 -Xlint:all -Werror -d "$out" src/*.java Bytes.java
java -cp "$out" Bytes
```

For the actual rule preview, set `CLI` to the unpacked Sandbox 1.3.12 CLI
directory containing `plugins`. Continue in the same shell. This example
uses internal authoring and matching APIs from that release.

```bash
p="$CLI/plugins"
cp=$(printf '%s:' "$p"/{sandbox_common,sandbox_triggerpattern,sandbox_common_core,org.eclipse.jdt.core,org.eclipse.jdt.core.compiler.batch,org.eclipse.core.runtime,org.eclipse.equinox.common,org.eclipse.osgi}_*.jar)
javac -encoding UTF-8 -Xlint:all -Werror -cp "$cp" -d "$out" Preview.java
java -cp "$out:$p/*" Preview
```

The preview generates and checks the rule, resolves the Java bindings and
asks TriggerPattern for replacements. It proposes one call each in Export
and Label, zero in Other. It leaves the files untouched.

In Eclipse, discard the example edit before testing the saved rule on
the original project. Choose **Try on my code…**, review both files and
apply the change. Rerun the byte check against the applied sources. Check
callers for obsolete exception handlers as the Charset overload removes
a checked exception. A second preview should be empty. Undo should restore
all three files. The [Eclipse regression test](../../sandbox_triggerpattern_test/src/org/sandbox/jdt/internal/ui/wizard/EncodingRuleProjectTest.java)
checks the project edits, compiler diagnostics and Undo.
