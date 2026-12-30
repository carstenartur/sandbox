// SPDX-License-Identifier: EPL-2.0
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.function.Function;
import javax.tools.ToolProvider;

/** Compares the archived Paeth sources and checks overload selection and encoding. */
public class ReviewExamples {
    private static final String PAETH_CLASS =
            "org.apache.commons.imaging.formats.png.scanlinefilters.ScanlineFilterPaeth";

    public static void main(String[] args) throws Throwable {
        Path sources = args.length == 0 ? Path.of("paeth") : Path.of(args[0]);
        Path work = Files.createTempDirectory("javapro-paeth-");
        try (var before = compile(sources, "before", work); var after = compile(sources, "after", work)) {
            compareFilters(before.loadClass(PAETH_CLASS), after.loadClass(PAETH_CLASS));
        } finally {
            try (var files = Files.walk(work)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
        checkLengths();
        checkEncoding();
    }

    private static URLClassLoader compile(Path root, String version, Path work) throws IOException {
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("Start with a JDK that includes javac.");
        }
        Path output = Files.createDirectory(work.resolve(version));
        Path source = root.resolve(version).resolve("ScanlineFilterPaeth.java");
        int status = compiler.run(null, null, null, "-proc:none", "-d", output.toString(),
                root.resolve("ImagingException.java").toString(), root.resolve("ScanlineFilter.java").toString(),
                source.toString());
        if (status != 0) {
            throw new IllegalStateException("Compilation failed for " + source);
        }
        return new URLClassLoader(new URL[] { output.toUri().toURL() }, ClassLoader.getPlatformClassLoader());
    }

    private static MethodHandle predictor(Class<?> type) throws ReflectiveOperationException {
        Method method = type.getDeclaredMethod("paethPredictor", int.class, int.class, int.class);
        Object filter = type.getConstructor(int.class).newInstance(1);
        return MethodHandles.privateLookupIn(type, MethodHandles.lookup()).unreflect(method).bindTo(filter);
    }

    private static void compareFilters(Class<?> original, Class<?> generated) throws Throwable {
        var left = predictor(original);
        var right = predictor(generated);
        long triples = 0;
        for (int a = 0; a < 256; a++) {
            for (int b = 0; b < 256; b++) {
                for (int c = 0; c < 256; c++) {
                    if ((int) left.invokeExact(a, b, c) != (int) right.invokeExact(a, b, c)) {
                        throw new AssertionError("Paeth mismatch at " + a + ", " + b + ", " + c);
                    }
                    triples++;
                }
            }
        }
        Method originalRow = original.getMethod("unfilter", byte[].class, byte[].class, byte[].class);
        Method generatedRow = generated.getMethod("unfilter", byte[].class, byte[].class, byte[].class);
        var random = new SplittableRandom(0x5041455448L);
        int rows = 0;
        for (int width : new int[] {1, 2, 3, 4, 6, 8}) {
            Object oldFilter = original.getConstructor(int.class).newInstance(width);
            Object newFilter = generated.getConstructor(int.class).newInstance(width);
            for (int length : new int[] {0, 1, 7, 32, 257}) {
                for (boolean hasPrevious : new boolean[] {false, true}) {
                    byte[] source = new byte[length];
                    byte[] previous = hasPrevious ? new byte[length] : null;
                    random.nextBytes(source);
                    if (hasPrevious) {
                        random.nextBytes(previous);
                    }
                    byte[] oldRow = new byte[length];
                    byte[] newRow = new byte[length];
                    originalRow.invoke(oldFilter, source.clone(), oldRow, hasPrevious ? previous.clone() : null);
                    generatedRow.invoke(newFilter, source.clone(), newRow, hasPrevious ? previous.clone() : null);
                    if (!Arrays.equals(oldRow, newRow)) {
                        throw new AssertionError("Scanline mismatch at width " + width + ", length " + length);
                    }
                    rows++;
                }
            }
        }
        expect(16_777_216L, triples);
        expect(60, rows);
        System.out.printf("Apache Commons Imaging Paeth: %,d byte triples and %d scanlines agree%n", triples, rows);
    }

    private static void checkLengths() {
        List<String> items = List.of(" a ", "bb");
        var streamOutput = capture(() -> items.stream()
                .map(String::trim)
                .map(String::length)
                .forEach(n -> select(n)));
        var loopOutput = capture(() -> {
            Function<? super String, ? extends String> function = String::trim;
            Function<? super String, ? extends Integer> function1 = String::length;
            for (String element : items) {
                String mapped = function.apply(element);
                Integer mapped1 = function1.apply(mapped);
                select(mapped1);
            }
        });
        expect(List.of("boxed:1", "boxed:2"), streamOutput);
        expect(streamOutput, loopOutput);
        var primitiveOutput = capture(() -> {
            for (String element : items) {
                int length = element.trim().length();
                select(length);
            }
        });
        expect(List.of("primitive:1", "primitive:2"), primitiveOutput);
        System.out.println("Stream and loop " + loopOutput + ", primitive control " + primitiveOutput);
    }

    private static void select(Integer n) { System.out.println("boxed:" + n); }
    private static void select(int n) { System.out.println("primitive:" + n); }

    private static List<String> capture(Runnable run) {
        PrintStream previous = System.out;
        var bytes = new ByteArrayOutputStream();
        try (var capture = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            System.setOut(capture);
            run.run();
        } finally {
            System.setOut(previous);
        }
        return bytes.toString(StandardCharsets.UTF_8).lines().toList();
    }

    private static void checkEncoding() throws IOException {
        var hex = java.util.HexFormat.ofDelimiter(" ").withUpperCase();
        String text = "\u00e4";
        String utf8 = hex.formatHex(text.getBytes(StandardCharsets.UTF_8));
        String latin1 = hex.formatHex(text.getBytes(StandardCharsets.ISO_8859_1));
        expect("C3 A4", utf8);
        expect("E4", latin1);
        expect(utf8, hex.formatHex(text.getBytes("UTF-8")));
        expect(latin1, hex.formatHex(text.getBytes("ISO-8859-1")));
        expect("caf\u00c3\u00a9", new String("caf\u00e9".getBytes(StandardCharsets.UTF_8),
                StandardCharsets.ISO_8859_1));
        System.out.println("UTF-8 " + utf8 + ", Latin-1 " + latin1);
    }

    private static void expect(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }
}
