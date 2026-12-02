package org.sandbox.quality;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class QualityGate {
    private static final String HEADER = "# sandbox-quality-baseline-v1";
    private static final Comparator<Finding> ORDER = Comparator.comparing(Finding::tool)
            .thenComparing(Finding::source).thenComparing(Finding::rule).thenComparing(Finding::identity);

    private QualityGate() { }

    public static void main(String[] args) throws IOException {
        if (args.length != 9 || !("verify".equals(args[0]) || "inventory".equals(args[0]))) {
            throw new IllegalArgumentException("Expected verify|inventory root module target classes testClasses packaging sources testSources; received " + args.length + " arguments");
        }
        Path root = Path.of(args[1]).toRealPath();
        Path module = Path.of(args[2]).toRealPath();
        Path target = Path.of(args[3]).toAbsolutePath().normalize();
        if (!module.startsWith(root) || !target.startsWith(module)) {
            throw new IOException("Quality evidence must belong to the repository module: " + module);
        }
        Path mainClasses = Path.of(args[4]);
        Path testClasses = Path.of(args[5]);
        boolean eclipse = args[6].startsWith("eclipse-");
        Map<Finding, Integer> findings = new HashMap<>(CompilerReports.read(root, module, target,
                mainClasses, testClasses, eclipse, Path.of(args[7]), Path.of(args[8])));
        StaticReports.spotbugs(root, target.resolve("quality-spotbugs.xml"), mainClasses, testClasses)
                .forEach((finding, count) -> findings.merge(finding, count, Math::addExact));
        CheckstyleReports.verify(root, target);
        Path candidate = target.resolve("quality-current.tsv");
        writeInventory(candidate, findings);
        if ("verify".equals(args[0])) {
            Path baseline = root.resolve("qa/code-quality/baseline").resolve(root.relativize(module)).resolve("findings.tsv");
            verify(readBaseline(baseline), findings);
        }
        System.out.println("Quality " + args[0] + ": " + findings.size() + " identities / "
                + findings.values().stream().mapToInt(Integer::intValue).sum() + " occurrences in " + module);
    }

    static Map<Finding, Integer> readBaseline(Path file) throws IOException {
        if (!Files.exists(file)) {
            return Map.of();
        }
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        if (lines.isEmpty() || !HEADER.equals(lines.getFirst())) {
            throw new IOException("Invalid quality baseline header: " + file);
        }
        Map<Finding, Integer> findings = new LinkedHashMap<>();
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] fields = line.split("\t", -1);
            if (fields.length != 5) {
                throw new IOException("Invalid quality baseline row: " + file);
            }
            try {
                int count = Integer.parseInt(fields[0]);
                Finding finding = new Finding(unescape(fields[1]), unescape(fields[2]),
                        unescape(fields[3]), unescape(fields[4]));
                validate(finding, count);
                if (findings.putIfAbsent(finding, count) != null) {
                    throw new IOException("Duplicate quality baseline identity: " + finding);
                }
            } catch (IllegalArgumentException ex) {
                throw new IOException("Invalid quality baseline row: " + file, ex);
            }
        }
        return Map.copyOf(findings);
    }

    static void writeInventory(Path file, Map<Finding, Integer> findings) throws IOException {
        List<String> lines = new ArrayList<>(findings.size() + 1);
        lines.add(HEADER);
        for (Finding finding : findings.keySet().stream().sorted(ORDER).toList()) {
            int count = findings.get(finding);
            validate(finding, count);
            lines.add(count + "\t" + escape(finding.tool()) + "\t" + escape(finding.source()) + "\t"
                    + escape(finding.rule()) + "\t" + escape(finding.identity()));
        }
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.write(file, lines, StandardCharsets.UTF_8);
    }

    static void verify(Map<Finding, Integer> expected, Map<Finding, Integer> actual) throws IOException {
        List<String> changes = new ArrayList<>();
        for (Finding finding : actual.keySet().stream().sorted(ORDER).toList()) {
            int extra = actual.get(finding) - expected.getOrDefault(finding, 0);
            if (extra > 0) {
                changes.add("New finding (" + extra + "): " + finding);
            }
        }
        for (Finding finding : expected.keySet().stream().sorted(ORDER).toList()) {
            int removed = expected.get(finding) - actual.getOrDefault(finding, 0);
            if (removed > 0) {
                changes.add("Prune obsolete allowance (" + removed + "): " + finding);
            }
        }
        if (!changes.isEmpty()) {
            throw new IOException("Quality inventory differs in " + changes.size() + " identities:\n"
                    + String.join("\n", changes.subList(0, Math.min(20, changes.size()))));
        }
    }

    private static void validate(Finding finding, int count) throws IOException {
        String source = finding.source();
        if (count < 1 || finding.tool().isBlank() || source.isBlank() || finding.rule().isBlank()
                || finding.identity().isBlank() || source.startsWith("/") || source.contains("\\")
                || source.matches("^[A-Za-z]:.*") || List.of(source.split("/")).contains("..")) {
            throw new IOException("Invalid source-specific quality allowance: " + finding);
        }
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r");
    }

    private static String unescape(String text) throws IOException {
        int length = text.length();
        StringBuilder result = new StringBuilder(length);
        boolean escaped = false;
        for (int i = 0; i < length; i++) {
            char current = text.charAt(i);
            if (escaped) {
                result.append(switch (current) {
                    case '\\' -> '\\';
                    case 't' -> '\t';
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    default -> throw new IOException("Unknown quality baseline escape: " + text);
                });
                escaped = false;
            } else if (current == '\\') {
                escaped = true;
            } else {
                result.append(current);
            }
        }
        if (escaped) {
            throw new IOException("Incomplete quality baseline escape: " + text);
        }
        return result.toString();
    }
}
