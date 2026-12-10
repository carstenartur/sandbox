/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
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

/** Measures complete encapsulation/decapsulation after setup, on independently loaded source cohorts. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(value = 3, jvmArgsAppend = {"-Xms256m", "-Xmx512m"})
public class HqcWorkspaceBenchmark {
    @Param({"qa/math-optimization/target/hqc-workspace"}) public String cohort;
    @Param({"baseline", "optimized"}) public String variant;
    @Param({"128", "192", "256"}) public int strength;
    private URLClassLoader loader;
    private MethodHandle encapsulation, decapsulation;

    @Setup public void setup() throws Exception {
        Path root = Path.of(cohort);
        loader = new URLClassLoader(new URL[] {root.resolve(variant).toUri().toURL(), root.resolve("baseline").toUri().toURL(),
            HqcWorkspaceHarness.class.getProtectionDomain().getCodeSource().getLocation()}, ClassLoader.getPlatformClassLoader());
        Class<?> type = loader.loadClass(HqcWorkspaceHarness.class.getName());
        Object harness = type.getConstructor(int.class).newInstance(strength);
        encapsulation = MethodHandles.publicLookup().findVirtual(type, "encapsulate", MethodType.methodType(byte[].class)).bindTo(harness);
        decapsulation = MethodHandles.publicLookup().findVirtual(type, "decapsulate", MethodType.methodType(byte[].class)).bindTo(harness);
    }
    @TearDown public void close() throws Exception { loader.close(); }
    @Benchmark public byte[] encapsulate() throws Throwable { return (byte[]) encapsulation.invokeExact(); }
    @Benchmark public byte[] decapsulate() throws Throwable { return (byte[]) decapsulation.invokeExact(); }
}
