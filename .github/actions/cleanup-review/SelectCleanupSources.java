/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

/** Local Eclipse source entries only; unsupported model features fail before cleanup. */
public final class SelectCleanupSources {
    private record SourceRoot(Path path, List<Pattern> includes, List<Pattern> excludes, List<Path> outputs) {
        boolean accepts(Path file) {
            if (!file.startsWith(path) || file.equals(path)) return false;
            if (outputs.stream().anyMatch(output -> !output.equals(path) && file.startsWith(output))) return false;
            String relative = path.relativize(file).toString().replace('\\', '/');
            return (includes.isEmpty() || includes.stream().anyMatch(p -> p.matcher(relative).matches()))
                    && excludes.stream().noneMatch(p -> p.matcher(relative).matches());
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 5) throw new IllegalArgumentException("Expected repository, project, input, selected, excluded");
        Path repository = Path.of(args[0]).toRealPath();
        Path project = Path.of(args[1]).toRealPath();
        if (!project.startsWith(repository)) throw new IOException("Project is outside the repository");
        Document description = xml(project.resolve(".project"), "projectDescription");
        if (description.getElementsByTagName("link").getLength() != 0) {
            throw new IOException("Linked Eclipse resources are unsupported by classpath filtering");
        }
        List<SourceRoot> roots = new ArrayList<>();
        List<Path> outputs = new ArrayList<>();
        boolean explicitOutput = false;
        var entries = xml(project.resolve(".classpath"), "classpath").getDocumentElement().getChildNodes();
        for (int i = 0; i < entries.getLength(); i++) {
            if (!(entries.item(i) instanceof Element entry)) continue;
            if (!entry.getTagName().equals("classpathentry") || !entry.hasAttribute("kind")
                    || !entry.hasAttribute("path")) throw new IOException("Malformed Eclipse classpath entry");
            if (!List.of("src", "con", "lib", "var", "output").contains(entry.getAttribute("kind"))) {
                throw new IOException("Unsupported Eclipse classpath entry kind");
            }
            if (entry.getAttribute("kind").equals("output")) {
                requireRelative(entry.getAttribute("path"));
                outputs.add(project.resolve(entry.getAttribute("path")).normalize());
                explicitOutput = true;
                continue;
            }
            if (!entry.getAttribute("kind").equals("src")) continue;
            String source = entry.getAttribute("path");
            requireRelative(source);
            Path root = project.resolve(source).normalize();
            if (Files.exists(root) && (!Files.isDirectory(root) || !root.toRealPath().equals(root))) {
                throw new IOException("Source roots must be local directories without symbolic links: " + source);
            }
            if (entry.hasAttribute("output")) {
                requireRelative(entry.getAttribute("output"));
                outputs.add(project.resolve(entry.getAttribute("output")).normalize());
            }
            // JDT excludes nested outputs for project == source, while a
            // separate source entry still applies its own source model.
            roots.add(new SourceRoot(root, patterns(entry.getAttribute("including")),
                    patterns(entry.getAttribute("excluding")), root.equals(project) ? outputs : List.of()));
        }
        if (!explicitOutput) outputs.add(project.resolve("bin"));
        String input = Files.readString(Path.of(args[2]), StandardCharsets.UTF_8);
        if (!input.isEmpty() && !input.endsWith("\0")) throw new IOException("Input manifest is not NUL terminated");
        StringBuilder selected = new StringBuilder();
        StringBuilder excluded = new StringBuilder();
        List<String> paths = input.isEmpty() ? List.of()
                : Arrays.asList(input.substring(0, input.length() - 1).split("\0", -1));
        for (String relative : paths) {
            requireRelative(relative);
            Path file = repository.resolve(relative).normalize();
            if (relative.isEmpty() || !relative.endsWith(".java") || !file.startsWith(project)
                    || !Files.isRegularFile(file) || !file.toRealPath().equals(file)) {
                throw new IOException("Input is not a local Java file in the selected project: " + relative);
            }
            if (roots.stream().anyMatch(root -> root.accepts(file))) {
                selected.append(relative).append('\0');
            } else {
                String reason = roots.stream().anyMatch(root -> file.startsWith(root.path()))
                        ? "excluded by source-entry including/excluding or output location" : "outside local source roots";
                excluded.append('"').append(relative.replace("\\", "\\\\").replace("\"", "\\\"")
                        .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t"))
                        .append("\"\t").append(reason).append('\n');
            }
        }
        Files.writeString(Path.of(args[3]), selected, StandardCharsets.UTF_8);
        Files.writeString(Path.of(args[4]), excluded, StandardCharsets.UTF_8);
    }

    private static Document xml(Path file, String root) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        Document document = factory.newDocumentBuilder().parse(file.toFile());
        if (!document.getDocumentElement().getTagName().equals(root)) throw new IOException("Invalid " + file);
        return document;
    }

    private static void requireRelative(String path) throws IOException {
        if (path.startsWith("/") || path.contains("\\") || path.contains(":")
                || Arrays.stream(path.split("/", -1)).anyMatch(p -> p.equals(".") || p.equals(".."))) {
            throw new IOException("Only local portable Eclipse paths are supported: " + path);
        }
    }

    /** Eclipse source-entry patterns: | separates alternatives, / separates segments. */
    private static List<Pattern> patterns(String value) throws IOException {
        if (value.isEmpty()) return List.of();
        List<Pattern> result = new ArrayList<>();
        for (String pattern : value.split("\\|", -1)) {
            if (pattern.isEmpty()) continue; // JDT decodePatterns ignores empty alternatives (bug 105581).
            requireRelative(pattern);
            if (pattern.endsWith("/")) pattern += "**";
            String[] segments = pattern.split("/", -1);
            StringBuilder regex = new StringBuilder();
            for (int i = 0; i < segments.length; i++) {
                String segment = segments[i];
                if (segment.isEmpty()) throw new IOException("Empty Eclipse pattern segment");
                if (segment.equals("**")) {
                    regex.append(i == segments.length - 1 ? ".*" : "(?:[^/]+/)*");
                } else {
                    for (int j = 0; j < segment.length(); j++) {
                        char c = segment.charAt(j);
                        regex.append(c == '*' ? "[^/]*" : c == '?' ? "[^/]" : Pattern.quote(String.valueOf(c)));
                    }
                    if (i < segments.length - 1) regex.append('/');
                }
            }
            result.add(Pattern.compile(regex.toString(), Pattern.DOTALL));
        }
        return result;
    }
}
