// Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Replays the recorded fork schedule for the exploratory method-layout comparison. */
public final class Replay {
    private static final String UPSTREAM = "d3c481dc69471e0c47ff6f67f33d53bde941675e";
    private static final String HOT_BLOCK = "7870db5217bde324c28ac76daedecbd5fe1812b337ca01218ec2139e383b901b";
    private static final String FAST = "            if (tableSafe) {";
    private static final String DRIVER = "ReedSolomonEncodingBaseline";
    private static final String LONG_DRIVER = "LongWarmupBaseline";
    private static final Path SOURCES = Path.of("src/main/java");

    public static void main(String[] args) throws Exception {
        String usage = "java Replay.java --java-home JDK --upstream CHECKOUT --output NEW_DIRECTORY [--cpus 7,8]";
        Map<String, String> options = new HashMap<>();
        for (int i = 0; i < args.length; i += 2) {
            if (i + 1 == args.length || !List.of("--java-home", "--upstream", "--output", "--cpus").contains(args[i])
                    || options.put(args[i], args[i + 1]) != null) {
                throw new IllegalArgumentException(usage);
            }
        }
        if (!options.keySet().containsAll(List.of("--java-home", "--upstream", "--output"))) {
            throw new IllegalArgumentException(usage);
        }
        Path here = Path.of(System.getProperty("jdk.launcher.sourcefile")).toAbsolutePath().getParent();
        Path jdk = Path.of(options.get("--java-home")).toAbsolutePath();
        Path upstream = Path.of(options.get("--upstream")).toAbsolutePath();
        Path output = Path.of(options.get("--output")).toAbsolutePath();
        if (!run(upstream, List.of("git", "rev-parse", "HEAD")).strip().equals(UPSTREAM)
                || !run(upstream, List.of("git", "status", "--porcelain", "--", SOURCES.toString())).isBlank()) {
            throw new IllegalArgumentException("Expected unchanged Backblaze sources at " + UPSTREAM);
        }
        Files.createDirectory(output);
        prepare(here, jdk, upstream, output);
        runForks(here, jdk, output, options.getOrDefault("--cpus", "7,8"));
    }

    private static void prepare(Path here, Path jdk, Path upstream, Path output) throws Exception {
        Path completeRegion = here.getParent().getParent();
        String driver = Files.readString(completeRegion.getParent().resolve("baseline").resolve(DRIVER + ".java"));
        Path overlay = output.resolve("previous-apply");
        copySources(upstream.resolve(SOURCES), overlay.resolve(SOURCES));
        run(overlay, List.of("git", "apply", "--no-index", completeRegion.resolve("interchange/generated.patch").toString()));
        for (String mode : List.of("original", "inline", "helper")) {
            Path work = output.resolve(mode);
            Path sources = work.resolve("src");
            copySources((mode.equals("original") ? upstream : overlay).resolve(SOURCES), sources);
            if (mode.equals("helper")) {
                extractKernels(sources);
            }
            Files.writeString(sources.resolve(DRIVER + ".java"), driver);
            String duration = "window == 0 ? 400 : 250";
            if (!driver.contains(duration)) {
                throw new IllegalStateException("The recorded warm-up duration is missing");
            }
            Files.writeString(sources.resolve(LONG_DRIVER + ".java"),
                    driver.replace(DRIVER, LONG_DRIVER).replace(duration, "window == 0 ? 3000 : 250"));
            Path classes = Files.createDirectory(work.resolve("classes"));
            List<String> command = new ArrayList<>(List.of(jdk.resolve("bin/javac").toString(),
                    "--release", "21", "-d", classes.toString()));
            try (var paths = Files.walk(sources)) {
                paths.filter(path -> path.toString().endsWith(".java")).sorted().map(Path::toString).forEach(command::add);
            }
            run(work, command);
        }
    }

    private static void copySources(Path source, Path destination) throws IOException {
        try (var paths = Files.walk(source)) {
            for (Path path : paths.toList()) {
                Path target = destination.resolve(source.relativize(path));
                if (Files.isDirectory(path)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(path, target);
                }
            }
        }
    }

    private static void extractKernels(Path sources) throws Exception {
        int count = 0;
        try (var files = Files.newDirectoryStream(sources.resolve("com/backblaze/erasure"), "*.java")) {
            for (Path file : files) {
                String source = Files.readString(file);
                int guard = source.indexOf(FAST);
                if (guard < 0) {
                    continue;
                }
                int start = guard + FAST.length();
                int end = source.indexOf("\n            } else {", start);
                String body = source.substring(start, end);
                byte[] hash = MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8));
                if (!HexFormat.of().formatHex(hash).equals(HOT_BLOCK)) {
                    throw new IllegalArgumentException("Unexpected inline kernel in " + file);
                }
                String call = "\n                interchangeKernel(table, matrixRows, inputs, inputCount, outputs, outputCount, offset, tableEnd);";
                String wrapper = source.substring(0, start) + call + source.substring(end);
                int brace = wrapper.lastIndexOf('}');
                String signature = "\n    private static void interchangeKernel(byte[][] table, byte[][] matrixRows, "
                        + "byte[][] inputs, int inputCount, byte[][] outputs, int outputCount, int offset, int tableEnd) {";
                Files.writeString(file, wrapper.substring(0, brace) + signature + body + "\n    }\n" + wrapper.substring(brace));
                count++;
            }
        }
        if (count != 4) {
            throw new IllegalStateException("Expected four guarded sources, found " + count);
        }
    }

    private static void runForks(Path here, Path jdk, Path output, String cpus) throws Exception {
        List<String> schedule = Files.readAllLines(here.resolve("forks.csv"));
        if (schedule.size() != 71 || !schedule.getFirst().startsWith("seq,started_utc,warmup_ms,replicate,variant,arm,")) {
            throw new IllegalArgumentException("Expected the recorded 70-fork schedule");
        }
        try (BufferedWriter writer = Files.newBufferedWriter(output.resolve("windows.csv"))) {
            writer.write("seq,warmup_ms,replicate,variant,arm,window,operations,elapsed_ns,thread_allocated_bytes\r\n");
            for (String record : schedule.subList(1, schedule.size())) {
                String[] fields = record.split(",", -1);
                String profile = fields[2], variant = fields[4], arm = fields[5];
                String driver = switch (profile) {
                    case "400" -> DRIVER;
                    case "3000" -> LONG_DRIVER;
                    default -> throw new IllegalArgumentException("Unknown warm-up " + profile);
                };
                List<String> command = List.of("taskset", "-c", cpus, jdk.resolve("bin/java").toString(),
                        "-XX:ActiveProcessorCount=2", "-Xms512m", "-Xmx512m", "-cp", output.resolve(arm).resolve("classes").toString(),
                        driver, variant + "TableCodingLoop", "17", "3", "200000", "0");
                List<String> windows = run(output, command).lines().toList();
                if (windows.size() != 3) {
                    throw new IllegalStateException("Missing benchmark windows from fork " + fields[0]);
                }
                for (int i = 0; i < windows.size(); i++) {
                    String window = windows.get(i);
                    if (!window.matches((i + 1) + ",[0-9]+,[0-9]+,-?[0-9]+")) {
                        throw new IllegalStateException("Unexpected window from fork " + fields[0] + ": " + window);
                    }
                    writer.write(String.join(",", fields[0], profile, fields[3], variant, arm, window) + "\r\n");
                }
                writer.flush();
            }
        }
    }

    private static String run(Path directory, List<String> command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).directory(directory.toFile())
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (process.waitFor() != 0) {
                throw new IOException("Command failed: " + String.join(" ", command));
            }
            return output;
        } finally {
            process.destroy();
        }
    }
}
