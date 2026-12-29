/* SPDX-License-Identifier: EPL-2.0 */
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Check the two saved Maven runs without executing or modifying the project. */
public final class VerifyMavenCleanup {
    private static final String EXPECTED = """
            package demo;

            import java.nio.charset.Charset;
            import java.nio.charset.StandardCharsets;

            public class Demo {
                public Charset encoding() {
                    return StandardCharsets.UTF_8;
                }
            }
            """;

    private VerifyMavenCleanup() {}

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("Expected the directory with both Maven pass logs and source snapshots");
        }
        Path work = Path.of(args[0]);
        for (String pass : List.of("first", "second")) {
            Path log = work.resolve(pass + ".log");
            String output = Files.readString(log);
            if (output.contains("[ERROR]") || !output.contains("BUILD SUCCESS")) {
                throw new AssertionError("Maven did not complete cleanly. Inspect " + log);
            }
        }
        Path first = work.resolve("first.java");
        if (!EXPECTED.equals(Files.readString(first).replace("\r\n", "\n"))) {
            throw new AssertionError("Expected only the StandardCharsets import and UTF_8 replacement in " + first);
        }
        long mismatch = Files.mismatch(first, work.resolve("second.java"));
        if (mismatch != -1) {
            throw new AssertionError("The second cleanup changed the source at byte " + mismatch);
        }
        System.out.println("Tycho applied the edit. The second pass produced identical Java source.");
    }
}
