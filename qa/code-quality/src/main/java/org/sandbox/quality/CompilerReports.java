package org.sandbox.quality;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;
import javax.tools.ToolProvider;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.LineMap;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import org.w3c.dom.Element;

/** Reads the diagnostics from the compilers that actually built this module. */
public final class CompilerReports {
    private static final Pattern JAVAC = Pattern.compile("(warning|error|Note): (.*)");
    private static final Pattern LOCATION = Pattern.compile("(.+?\\.java):(\\d++): (?=warning: |error: |Note: )");
    private static final Pattern CATEGORY = Pattern.compile("\\[([\\w-]+)] (.*)");
    private static final Pattern WARNINGS = Pattern.compile("(\\d+) warnings?");
    private static final Pattern TOTAL = Pattern.compile("\\[total \\d+ms]");
    private final Map<Finding, Integer> findings = new HashMap<>();
    private final Map<Path, Source> sources = new HashMap<>();
    private final Path root;
    private final Path module;

    private CompilerReports(Path root, Path module) {
        this.root = root.toAbsolutePath().normalize();
        this.module = module.toAbsolutePath().normalize();
    }

    public static Map<Finding, Integer> read(Path root, Path module, Path target, Path mainClasses, Path testClasses,
            boolean eclipse) throws IOException {
        return read(root, module, target, mainClasses, testClasses, eclipse, module.resolve("src/main/java"), module.resolve("src/test/java"));
    }

    public static Map<Finding, Integer> read(Path root, Path module, Path target, Path mainClasses, Path testClasses,
            boolean eclipse, Path mainSources, Path testSources) throws IOException {
        var reader = new CompilerReports(root, module);
        try {
            reader.scope(target, "main", mainClasses, mainSources, eclipse);
            reader.scope(target, "test", testClasses, testSources, eclipse);
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid " + reader, e);
        }
        return Map.copyOf(reader.findings);
    }

    @Override public String toString() {
        return "compiler reports in " + module;
    }

    private void scope(Path target, String scope, Path classes, Path sourceDirectory, boolean eclipse) throws IOException {
        String execution = "main".equals(scope) ? "compile" : "testCompile";
        Path inputs = target.resolve("maven-status/maven-compiler-plugin/" + execution + "/default-" + execution + "/inputFiles.lst");
        boolean expected = filesEndingIn(classes, ".class") || Files.isRegularFile(inputs) && Files.size(inputs) > 0;
        if (!eclipse) {
            Path report = target.resolve("quality-javac-" + scope + ".log");
            if (Files.exists(report)) readJavac(report, scope);
            else if (expected || filesEndingIn(sourceDirectory, ".java"))
                throw new IOException("Missing javac report " + report);
            return;
        }
        Path directory = target.resolve("quality-ecj-" + scope);
        List<Path> reports = List.of();
        if (Files.isDirectory(directory)) {
            try (var files = Files.list(directory)) {
                reports = files.filter(p -> p.toString().endsWith(".xml")).toList();
            }
        }
        if (reports.isEmpty() && (expected || "main".equals(scope) && hasBundleSources()))
            throw new IOException("Missing ECJ report in " + directory);
        for (Path report : reports) readEcj(report, scope);
    }

    private boolean hasBundleSources() throws IOException {
        Path build = module.resolve("build.properties");
        if (!Files.isRegularFile(build)) return false;
        var properties = new Properties();
        try (var input = Files.newInputStream(build)) { properties.load(input); }
        for (String key : properties.stringPropertyNames()) {
            if (key.startsWith("source.")) {
                for (String folder : properties.getProperty(key).split(",")) {
                    if (filesEndingIn(module.resolve(folder.strip()), ".java")) return true;
                }
            }
        }
        return false;
    }

    private static boolean filesEndingIn(Path directory, String suffix) throws IOException {
        if (!Files.isDirectory(directory)) return false;
        try (var entries = Files.walk(directory)) {
            return entries.anyMatch(p -> p.toString().endsWith(suffix) && Files.isRegularFile(p));
        }
    }

    private void readJavac(Path report, String scope) throws IOException {
        var lines = Files.readAllLines(report);
        int warnings = 0, summary = 0, totals = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            var count = WARNINGS.matcher(line);
            if (i == lines.size() - 1 && count.matches()) {
                summary = Integer.parseInt(count.group(1));
                continue;
            }
            if (TOTAL.matcher(line).matches()) {
                totals++;
                continue;
            }
            var location = LOCATION.matcher(line);
            boolean located = location.lookingAt();
            var diagnostic = JAVAC.matcher(line).region(located ? location.end() : 0, line.length());
            if (!diagnostic.matches()) {
                if (totals > 0 && !line.isBlank()) throw new IOException("Unexpected javac trailer in " + report + ": " + line);
                continue; // verbose compiler events and diagnostic continuation lines
            }
            String kind = diagnostic.group(1);
            if ("error".equals(kind)) throw new IOException("javac failed: " + line);
            if ("warning".equals(kind)) warnings++;
            String detail = portableDiagnostic(diagnostic.group(2));
            var category = CATEGORY.matcher(detail);
            boolean categorized = category.matches();
            String rule = categorized ? category.group(1) : kind;
            String message = categorized ? category.group(2) : detail;
            if (!located) {
                add("javac", module, rule, scope + " | " + message);
            } else {
                int column = i + 2 < lines.size() ? Math.max(1, lines.get(i + 2).indexOf('^') + 1) : 1;
                addSource("javac", scope, location.group(1), Integer.parseInt(location.group(2)), column, -1, rule, message);
                if (i + 2 < lines.size() && "^".equals(lines.get(i + 2).strip())) i += 2;
            }
        }
        if (totals != 1 || warnings != summary)
            throw new IOException("Incomplete javac report " + report + " (completion markers=" + totals
                    + ", warnings=" + warnings + ", summary=" + summary + ")");
    }

    private String portableDiagnostic(String message) {
        Path repository = Path.of(System.getProperty("maven.repo.local",
                Path.of(System.getProperty("user.home"), ".m2", "repository").toString()));
        String portable = replacePathPrefix(message, repository, "<maven-repository>/");
        portable = replacePathPrefix(portable, Path.of(System.getProperty("java.home")), "<java-home>/");
        return replacePathPrefix(portable, root, "");
    }

    private static String replacePathPrefix(String message, Path directory, String replacement) {
        String prefix = directory.toAbsolutePath().normalize().toString().replace('\\', '/');
        Pattern path = Pattern.compile(Pattern.quote(prefix).replace("/", "\\E[/\\\\]\\Q") + "[/\\\\]([^\\s\"']*)");
        return path.matcher(message).replaceAll(match -> java.util.regex.Matcher.quoteReplacement(
                replacement + match.group(1).replace('\\', '/')));
    }

    private void readEcj(Path report, String scope) throws IOException {
        try {
            Element compiler = ReportXml.read(report).getDocumentElement();
            if (!"compiler".equals(compiler.getTagName()) || !elements(compiler, "exception").isEmpty()
                    || elements(compiler, "sources").size() != 1 || elements(compiler, "stats").size() != 1
                    || elements(compiler, "source").isEmpty()) throw new IOException("Incomplete ECJ report " + report);
            int warnings = 0, infos = 0, tasks = 0;
            for (Element source : elements(compiler, "source")) {
                if (source.getAttribute("path").isBlank()) throw new IOException("Missing ECJ source path in " + report);
                int previousWarnings = warnings, previousInfos = infos;
                for (Element problem : elements(source, "problem")) {
                    switch (problem.getAttribute("severity")) {
                        case "WARNING" -> warnings++;
                        case "INFO" -> infos++;
                        default -> throw new IOException("ECJ error or unknown severity in " + report + ": " + problem.getAttribute("id"));
                    }
                    addEcj(scope, source, problem, problem.getAttribute("id"), problem.getAttribute("severity"));
                }
                for (Element task : elements(source, "task")) {
                    tasks++;
                    addEcj(scope, source, task, "task", "TASK");
                }
                for (Element problems : elements(source, "problems")) {
                    // ECJ counts INFO separately here; the global problem total includes INFO.
                    checkCounts(problems, warnings - previousWarnings, infos - previousInfos, warnings - previousWarnings, report);
                }
            }
            var summaries = elements(compiler, "problem_summary");
            if (warnings + infos + tasks == 0 && summaries.isEmpty()) return; // ECJ emits <stats/> on a clean compile.
            if (summaries.size() != 1) throw new IOException("Missing or repeated ECJ summary in " + report);
            var summary = summaries.getFirst();
            checkCounts(summary, warnings, infos, warnings + infos + tasks, report);
            if (tasks != Integer.parseInt(summary.getAttribute("tasks"))) throw new IOException("Incomplete ECJ tasks in " + report);
        } catch (NumberFormatException e) {
            throw new IOException("Invalid ECJ report " + report, e);
        }
    }

    private static void checkCounts(Element counts, int warnings, int infos, int problems, Path report) throws IOException {
        if (!"0".equals(counts.getAttribute("errors")) || warnings != Integer.parseInt(counts.getAttribute("warnings"))
                || infos != Integer.parseInt(counts.getAttribute("infos"))
                || problems != Integer.parseInt(counts.getAttribute("problems")))
            throw new IOException("Inconsistent ECJ counts in " + report);
    }

    private void addEcj(String scope, Element source, Element diagnostic, String rule, String severity) throws IOException {
        var messages = elements(diagnostic, "message");
        if (rule.isBlank() || messages.size() != 1 || messages.getFirst().getAttribute("value").isBlank())
            throw new IOException("Incomplete ECJ diagnostic in " + source.getAttribute("path"));
        addSource("ecj", scope, source.getAttribute("path"), Integer.parseInt(diagnostic.getAttribute("line")),
                1, Long.parseLong(diagnostic.getAttribute("charStart")), rule,
                severity + " " + portableDiagnostic(messages.getFirst().getAttribute("value")));
    }

    private static List<Element> elements(Element root, String tag) {
        var list = root.getElementsByTagName(tag);
        var result = new ArrayList<Element>(list.getLength());
        for (int i = 0; i < list.getLength(); i++) result.add((Element) list.item(i));
        return result;
    }

    private void addSource(String tool, String scope, String filename, int line, int column, long offset,
            String rule, String message) throws IOException {
        Path file = module.resolve(filename).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) throw new IOException("Invalid diagnostic source " + file);
        Source source = sources.get(file);
        if (source == null) {
            source = Source.parse(file);
            sources.put(file, source);
        }
        if (line < 1 || line > source.lines().size()) throw new IOException("Invalid diagnostic line " + line + " in " + file);
        long position = offset >= 0 ? offset : source.positions().getPosition(line, column);
        String owner = "";
        for (Declaration declaration : source.declarations()) {
            if (position >= declaration.start() && position < declaration.end()) owner = declaration.name();
        }
        add(tool, file, rule, scope + " | " + owner + " | " + source.lines().get(line - 1).strip() + " | " + message);
    }

    private void add(String tool, Path file, String rule, String identity) {
        findings.merge(new Finding(tool, root.relativize(file).toString().replace('\\', '/'), rule, identity), 1, Integer::sum);
    }

    private record Declaration(long start, long end, String name) {}
    private record Source(List<String> lines, LineMap positions, List<Declaration> declarations) {
        // Only parse syntax for diagnostic ownership. Never resolve a classpath or generate diagnostics here.
        static Source parse(Path file) throws IOException {
            var compiler = ToolProvider.getSystemJavaCompiler();
            try (var manager = compiler.getStandardFileManager(null, null, java.nio.charset.StandardCharsets.UTF_8)) {
                var task = (JavacTask) compiler.getTask(null, manager, ignored -> {}, List.of("-proc:none"), null,
                        manager.getJavaFileObjects(file));
                var unit = task.parse().iterator().next();
                var positions = Trees.instance(task).getSourcePositions();
                var owners = new ArrayList<Declaration>();
                new TreeScanner<Void, String>() {
                    String declaration(Tree tree, String name) {
                        owners.add(new Declaration(positions.getStartPosition(unit, tree), positions.getEndPosition(unit, tree), name));
                        return name;
                    }
                    @Override public Void visitClass(ClassTree tree, String parent) {
                        return super.visitClass(tree, declaration(tree, parent + "/" + tree.getSimpleName()));
                    }
                    @Override public Void visitMethod(MethodTree tree, String parent) {
                        var signature = tree.getParameters().stream().map(p -> p.getType().toString()).toList();
                        return super.visitMethod(tree, declaration(tree, parent + "#" + tree.getName() + signature));
                    }
                }.scan(unit, "");
                return new Source(Files.readAllLines(file), unit.getLineMap(), owners);
            }
        }
    }
}
