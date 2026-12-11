/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.Supplier;
import com.sun.management.ThreadMXBean;

/** Counts allocations on the calling Java thread strictly between two counter reads. */
public final class GuardedRootAllocations {
    private static volatile Object published;

    private GuardedRootAllocations() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 3 || !Arrays.asList("original", "generated").contains(args[1]))
            throw new IllegalArgumentException("Expected export directory, original/generated, and first endpoint");
        Path export = Path.of(args[0]);
        String other = switch (args[2]) {
            case "hashToCurve32" -> "sign32";
            case "sign32" -> "hashToCurve32";
            default -> throw new IllegalArgumentException("Unknown endpoint");
        };
        ThreadMXBean bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (bean == null || !bean.isThreadAllocatedMemorySupported()) throw new IllegalStateException("No thread allocation counter");
        bean.setThreadAllocatedMemoryEnabled(true);
        long tid = Thread.currentThread().threadId();
        for (String endpoint : new String[]{args[2],other}) {
            var bench = new GuardedRootBenchmark();
            bench.workload = endpoint;
            bench.exportDirectory = export.toString();
            bench.qualificationSha256 = CorpusFiles.sha256(export.resolve("root-qualification.properties"));
            String evidence = System.getProperty("sandbox.math.bc.root.runtimeEvidence", "");
            bench.binaryEvidenceDirectory = evidence.isBlank() ? "" : Path.of(evidence).resolve(endpoint).toString();
            bench.setup(GuardedRootAllocations.class.getName() + "." + args[1]);
            try {
                Supplier<Object> call = args[1].equals("original") ? bench::original : bench::generated;
                for (int i = 0; i < 512; i++) published = call.get();
                long[] blocks = new long[8];
                for (int block = 0; block < blocks.length; block++) {
                    long before = bean.getThreadAllocatedBytes(tid);
                    for (int i = 0; i < 64; i++) published = call.get();
                    long after = bean.getThreadAllocatedBytes(tid);
                    if (before < 0 || after < before || published == null) throw new IllegalStateException("Invalid measured call");
                    blocks[block] = after - before;
                }
                System.out.println(endpoint + " " + Arrays.toString(blocks));
            } finally {
                // Independent sample outputs and source/class hashes are checked outside every allocation window.
                bench.close();
            }
        }
    }
}
