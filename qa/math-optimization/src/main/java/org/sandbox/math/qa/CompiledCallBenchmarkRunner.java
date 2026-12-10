/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.openjdk.jmh.profile.GCProfiler;
import org.openjdk.jmh.results.format.ResultFormatType;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.OptionsBuilder;

/** Pins compiled consumers and prepared inputs in every JMH result. */
public final class CompiledCallBenchmarkRunner {
    private CompiledCallBenchmarkRunner() { }
    public static void main(String[] args) throws Exception {
        if (args.length != 5) throw new IllegalArgumentException("Supply original/candidate classpaths, bridge class, input directory, fresh output JSON");
        Path output = Path.of(args[4]).toAbsolutePath();
        if (Files.exists(output)) throw new IOException("Refusing to overwrite an earlier measurement");
        new Runner(new OptionsBuilder().include("^org\\.sandbox\\.math\\.qa\\.CompiledCallBenchmark\\..*$")
            .param("originalClassPath", args[0]).param("candidateClassPath", args[1]).param("bridgeClass", args[2])
            .param("inputDirectory", args[3]).param("originalDigest", CompiledCallBenchmark.digestClassPath(args[0]))
            .param("candidateDigest", CompiledCallBenchmark.digestClassPath(args[1]))
            .param("inputDigest", CompiledCallBenchmark.digestDirectory(Path.of(args[3]), false))
            .shouldFailOnError(true).addProfiler(GCProfiler.class)
            .resultFormat(ResultFormatType.JSON).result(output.toString()).build()).run();
    }
}
