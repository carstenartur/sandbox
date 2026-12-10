package org.sandbox.math.qa;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/** Measures the complete current getSecret call, including copied shares and their clearing. */
@State(Scope.Thread) @BenchmarkMode(Mode.AverageTime) @OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(value = 3, jvmArgsAppend = {"-Xms256m", "-Xmx512m"})
@Warmup(iterations = 4, time = 1) @Measurement(iterations = 5, time = 1)
public class BinaryFieldShamirBenchmark {
    @Param({"original", "generated"}) public String variant;
    @Param({"0", "1"}) public int field;
    @Param({"3", "8", "16"}) public int shares;
    @Param({"32", "256"}) public int bytes;
    @Param({"qa/math-optimization/target/current-byte-field"}) public String qualification;
    private URLClassLoader loader;
    private Supplier<?> task;

    @Setup public void setup() throws Exception {
        var receipt = new Properties();
        try (var input = Files.newInputStream(Path.of(qualification).resolve("qualification.properties"))) { receipt.load(input); }
        if (!"156bb51e412b7a2d087282b0fd53c2122a2653ef".equals(receipt.getProperty("commit")))
            throw new IllegalArgumentException("Current source qualification is required");
        Path classes = Path.of(receipt.getProperty(variant));
        loader = new URLClassLoader(new URL[] {classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
        Object value = loader.loadClass("org.bouncycastle.crypto.threshold.ByteFieldProbe")
            .getMethod("task", int.class, int.class, int.class).invoke(null, field, shares, bytes);
        if (!(value instanceof Supplier<?> supplied)) throw new IllegalStateException("Probe contract");
        task = supplied;
    }
    @Benchmark public Object reconstruct() { return task.get(); }
    @TearDown public void close() throws Exception { if (loader != null) loader.close(); }
}
