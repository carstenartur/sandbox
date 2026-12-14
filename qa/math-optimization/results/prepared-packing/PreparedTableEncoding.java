/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
import com.backblaze.erasure.CodingLoop;
import com.backblaze.erasure.ReedSolomon;
import java.lang.management.ManagementFactory;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.TimeUnit;

/** Fresh-fork complete-call driver. The independent original class path is never overlaid. */
public final class PreparedTableEncoding {
    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--variants")) {
            for (CodingLoop loop : CodingLoop.ALL_CODING_LOOPS) System.out.println(loop.getClass().getSimpleName());
            return;
        }
        if (args.length != 6) throw new IllegalArgumentException("variant,data,parity,bytes,offset,original-classes");
        CodingLoop selected = Arrays.stream(CodingLoop.ALL_CODING_LOOPS)
                .filter(loop -> loop.getClass().getSimpleName().equals(args[0])).findFirst().orElseThrow();
        int data = Integer.parseInt(args[1]), parity = Integer.parseInt(args[2]);
        int count = Integer.parseInt(args[3]), offset = Integer.parseInt(args[4]);
        ReedSolomon codec = new ReedSolomon(data, parity, selected);
        byte[][][] buffers = new byte[4][data + parity][offset + count + 11];
        byte[][][] expected = new byte[4][data + parity][];
        Random input = new Random(381691);
        for (int set = 0; set < buffers.length; set++) for (int i = 0; i < data + parity; i++) {
            input.nextBytes(buffers[set][i]); expected[set][i] = buffers[set][i].clone();
        }
        var allocations = ManagementFactory.getPlatformMXBean(com.sun.management.ThreadMXBean.class);
        boolean track = allocations != null && allocations.isThreadAllocatedMemorySupported();
        if (track && !allocations.isThreadAllocatedMemoryEnabled()) allocations.setThreadAllocatedMemoryEnabled(true);
        long coldBefore = track ? allocations.getCurrentThreadAllocatedBytes() : -1;
        long coldStart = System.nanoTime();
        codec.encodeParity(buffers[0], offset, count);
        long coldNs = System.nanoTime() - coldStart;
        long coldBytes = track ? allocations.getCurrentThreadAllocatedBytes() - coldBefore : -1;
        try (var originals = new URLClassLoader(new URL[]{Path.of(args[5]).toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            var type = originals.loadClass("com.backblaze.erasure.ReedSolomon");
            var reference = type.getMethod("create", int.class, int.class).invoke(null, data, parity);
            var encode = type.getMethod("encodeParity", byte[][].class, int.class, int.class);
            for (int set = 0; set < buffers.length; set++) {
                encode.invoke(reference, expected[set], offset, count);
                if (set > 0) codec.encodeParity(buffers[set], offset, count);
                if (!Arrays.deepEquals(buffers[set], expected[set])) throw new AssertionError("First complete encode");
            }
            System.out.println("cold," + coldNs + "," + coldBytes);
            int cursor = 0;
            for (int window = 0; window <= 3; window++) {
                long duration = TimeUnit.MILLISECONDS.toNanos(window == 0 ? 400 : 250);
                long before = track ? allocations.getCurrentThreadAllocatedBytes() : -1;
                long start = System.nanoTime(), elapsed, calls = 0;
                do {
                    codec.encodeParity(buffers[cursor], offset, count);
                    cursor = (cursor + 1) % buffers.length;
                    calls++; elapsed = System.nanoTime() - start;
                } while (elapsed < duration);
                long bytes = track ? allocations.getCurrentThreadAllocatedBytes() - before : -1;
                if (window > 0) System.out.println(window + "," + calls + "," + elapsed + "," + bytes);
            }
            for (int set = 0; set < buffers.length; set++) {
                if (!Arrays.deepEquals(buffers[set], expected[set]) || !codec.isParityCorrect(buffers[set], offset, count))
                    throw new AssertionError("Repeated complete encode");
                boolean[] present = new boolean[data + parity]; Arrays.fill(present, true);
                present[0] = present[data + parity - 1] = false;
                Arrays.fill(buffers[set][0], offset, offset + count, (byte) 0);
                Arrays.fill(buffers[set][data + parity - 1], offset, offset + count, (byte) 0);
                codec.decodeMissing(buffers[set], present, offset, count);
                if (!Arrays.deepEquals(buffers[set], expected[set])) throw new AssertionError("Complete recovery");
            }
        }
    }
}
