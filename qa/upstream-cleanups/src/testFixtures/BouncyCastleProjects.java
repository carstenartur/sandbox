/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jdt.core.IClasspathAttribute;
import org.eclipse.jdt.core.IClasspathEntry;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.IPackageFragment;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.JavaModelException;
import org.eclipse.jdt.core.search.IJavaSearchConstants;
import org.eclipse.jdt.core.search.IJavaSearchScope;
import org.eclipse.jdt.core.search.SearchEngine;
import org.eclipse.jdt.core.search.SearchPattern;
import org.eclipse.jdt.core.search.TypeNameMatch;
import org.eclipse.jdt.core.search.TypeNameMatchRequestor;
import org.eclipse.jdt.launching.JavaRuntime;
import org.sandbox.jdt.ui.tests.quickfix.rules.CompilerDiagnosticAssertions;

/** One separate compiler context per native source set, including multi-release overlays. */
final class BouncyCastleProjects {
    private static final String MLS_SECONDARY_TYPE = "FramedContentAuthData";
    private static final String MLS_CODEC_PACKAGE = "org.bouncycastle.mls.codec";

    private BouncyCastleProjects() { }

    static List<IJavaProject> importProjects(Path checkout, Path output) throws Exception {
        var model = BouncyCastleModel.read(checkout, output.getParent().resolve("bc-model.json"));
        var viewsByTask = new LinkedHashMap<String, BouncyCastleModel.View>();
        for (var view : model.views()) viewsByTask.put(view.task(), view);
        Path physicalCheckout = checkout.toRealPath();
        var projects = new ArrayList<IJavaProject>();
        var monitor = new NullProgressMonitor();
        var workspace = ResourcesPlugin.getWorkspace();
        for (var view : model.views()) {
            var resource = workspace.getRoot().getProject(view.name());
            var description = workspace.newProjectDescription(view.name());
            Path directory = Files.createDirectories(checkout.resolve(".sandbox-cleanup-projects").resolve(view.name()));
            description.setLocation(IPath.fromOSString(directory.toString()));
            description.setNatureIds(new String[] {JavaCore.NATURE_ID});
            resource.create(description, monitor);
            resource.open(monitor);
            resource.setDefaultCharset(view.encoding(), monitor);
            IJavaProject project = JavaCore.create(resource);
            var entries = new ArrayList<IClasspathEntry>();
            entries.add(JavaRuntime.getDefaultJREContainerEntry());
            Map<Path, Set<Path>> sources = sources(view);
            int index = 0;
            for (var source : sources.entrySet()) {
                var folder = resource.getFolder("source-" + index++);
                folder.createLink(IPath.fromOSString(source.getKey().toString()), IResource.NONE, monitor);
                IPath[] excluded;
                try (var files = Files.walk(source.getKey())) {
                    excluded = files.filter(path -> path.toString().endsWith(".java") && !source.getValue().contains(path))
                            .map(source.getKey()::relativize).map(path -> IPath.fromOSString(path.toString())).toArray(IPath[]::new);
                }
                // Existing unselected/overridden types stay excluded, while cleanup-created units remain visible to the guards.
                entries.add(JavaCore.newSourceEntry(folder.getFullPath(), new IPath[0], excluded, null));
            }

            var context = new ArrayList<>(List.of("workspace.path\tnative.output\tmodule.path"));
            String mainOutput = null;
            if (view.files().stream().map(Path::of).anyMatch(file -> file.getFileName().toString().equals("module-info.java"))) {
                String mainTask = view.task().substring(0, view.task().lastIndexOf(':')) + ":compileJava";
                var main = viewsByTask.get(mainTask);
                assertNotNull(main, "Missing base compiler output for " + view.task());
                mainOutput = main.destination();
                assertTrue(view.classpath().contains(mainOutput), "Named view has no native base classpath: " + view.task());
                assertTrue(Files.isRegularFile(Path.of(view.destination()).resolve("module-info.class")),
                        "Missing native module descriptor output: " + view.task());
                // DOM module lookup uses project-owned binary folders. The actual versioned
                // output also supplies the named types in provides directives, while the
                // preceding source entries keep explicit overlay CUs editable and preferred.
                entries.add(linkBinary(resource, physicalCheckout, "native-module", view.destination(), true, context));
            }
            var modulepath = new LinkedHashSet<String>();
            for (int i = 0; i < view.compilerArgs().size(); i++)
                if (view.compilerArgs().get(i).equals("--module-path"))
                    modulepath.addAll(List.of(view.compilerArgs().get(++i).split(Pattern.quote(File.pathSeparator))));
            var binaries = new LinkedHashSet<>(view.classpath());
            binaries.addAll(modulepath);
            for (String binary : binaries) {
                if (binary.equals(mainOutput)) {
                    entries.add(linkBinary(resource, physicalCheckout, "native-base", binary, false, context));
                } else if (Files.exists(Path.of(binary))) {
                    // Gradle also lists legally absent output folders. They contribute no types.
                    entries.add(binaryEntry(IPath.fromOSString(binary), modulepath.contains(binary)));
                }
            }
            project.setRawClasspath(entries.toArray(IClasspathEntry[]::new), resource.getFolder("bin").getFullPath(), monitor);
            var options = project.getOptions(true);
            String source = view.release() == null ? view.source() : Integer.toString(view.release());
            if (source.equals("8")) source = "1.8";
            JavaCore.setComplianceOptions(source, options);
            options.put(JavaCore.COMPILER_CODEGEN_TARGET_PLATFORM, view.release() == null ? view.target() : source);
            options.put(JavaCore.COMPILER_RELEASE, view.release() == null ? JavaCore.DISABLED : JavaCore.ENABLED);
            project.setOptions(CompilerDiagnosticAssertions.withOptionalWarnings(options));
            projects.add(project);
            Path evidence = Files.createDirectories(output.resolve(view.name()));
            Files.write(evidence.resolve("native-files.txt"), view.files());
            Files.write(evidence.resolve("native-sourcepath.txt"), view.sourcepath());
            Files.write(evidence.resolve("native-binary-context.tsv"), context);
            verifyApplyTargets(project, view, evidence);
        }
        Files.write(output.resolve("native-empty-contexts.txt"), model.empty().stream().map(Object::toString).toList());
        return projects;
    }

    private static Map<Path, Set<Path>> sources(BouncyCastleModel.View view) {
        var result = new LinkedHashMap<Path, Set<Path>>();
        Set<Path> selected = new LinkedHashSet<>();
        Set<Path> names = new LinkedHashSet<>();
        for (String rootText : view.roots()) {
            Path root = Path.of(rootText);
            for (String fileText : view.files()) {
                Path file = Path.of(fileText);
                if (file.startsWith(root) && selected.add(file)) {
                    assertTrue(names.add(root.relativize(file)), "Ambiguous native Java input: " + file);
                    result.computeIfAbsent(root, ignored -> new LinkedHashSet<>()).add(file);
                }
            }
        }
        assertEquals(view.files().size(), selected.size(), "Incomplete source inventory for " + view.task());
        return result;
    }

    private static IClasspathEntry linkBinary(IProject project, Path checkout, String name, String output,
            boolean modular, List<String> evidence) throws Exception {
        Path nativeOutput = Path.of(output).toRealPath();
        assertTrue(nativeOutput.startsWith(checkout) && Files.isDirectory(nativeOutput),
                "Invalid native binary output for " + project.getName() + ": " + output);
        var linked = project.getFolder(name);
        linked.createLink(IPath.fromOSString(nativeOutput.toString()), IResource.NONE, new NullProgressMonitor());
        evidence.add(linked.getFullPath().toPortableString() + "\t" + nativeOutput + "\t" + modular);
        return binaryEntry(linked.getFullPath(), modular);
    }

    private static IClasspathEntry binaryEntry(IPath path, boolean modular) {
        IClasspathAttribute[] attributes = modular
                ? new IClasspathAttribute[] {JavaCore.newClasspathAttribute(IClasspathAttribute.MODULE, "true")}
                : new IClasspathAttribute[0];
        return JavaCore.newLibraryEntry(path, null, null, null, attributes, false);
    }

    private static void verifyApplyTargets(IJavaProject project, BouncyCastleModel.View view, Path evidence) throws Exception {
        var expected = new TreeSet<Path>();
        for (String file : view.files()) expected.add(Path.of(file).toRealPath());
        var actual = new TreeSet<Path>();
        for (IPackageFragmentRoot root : project.getPackageFragmentRoots()) {
            if (root.getKind() != IPackageFragmentRoot.K_SOURCE) continue;
            for (IJavaElement child : root.getChildren()) {
                if (child instanceof IPackageFragment fragment) {
                    for (var unit : fragment.getCompilationUnits()) {
                        Path file = unit.getResource().getLocation().toFile().toPath().toRealPath();
                        assertTrue(actual.add(file), "Duplicate physical cleanup target: " + file);
                    }
                }
            }
        }
        assertEquals(expected, actual, "Apply targets differ from explicit JavaCompile inputs: " + view.task());
        Files.write(evidence.resolve("jdt-apply-targets.txt"), actual.stream().map(Path::toString).toList());
    }

    static void awaitIndexes(List<IJavaProject> projects) throws JavaModelException {
        var scope = SearchEngine.createJavaSearchScope(projects.toArray(IJavaElement[]::new), IJavaSearchScope.SOURCES);
        // ASTParser looks up secondary types without waiting for JDT's indexes.
        new SearchEngine().searchAllTypeNames(MLS_CODEC_PACKAGE.toCharArray(), SearchPattern.R_EXACT_MATCH,
                MLS_SECONDARY_TYPE.toCharArray(), SearchPattern.R_EXACT_MATCH, IJavaSearchConstants.CLASS, scope,
                new TypeNameMatchRequestor() {
                    @Override public void acceptTypeNameMatch(TypeNameMatch match) { }
                }, IJavaSearchConstants.WAIT_UNTIL_READY_TO_SEARCH, new NullProgressMonitor());
    }

    static void verifySecondaryType(List<IJavaProject> projects) throws JavaModelException {
        for (IJavaProject project : projects) {
            if (!project.getElementName().equals("bc-mls-main")) continue;
            var type = project.findType(MLS_CODEC_PACKAGE + "." + MLS_SECONDARY_TYPE, new NullProgressMonitor());
            assertNotNull(type, "MLS secondary source type is missing from the JDT index");
            var unit = type.getCompilationUnit();
            assertNotNull(unit, "MLS secondary type must resolve to source");
            assertTrue(unit.getResource().getLocation().toPortableString()
                    .endsWith("/mls/src/main/java/org/bouncycastle/mls/codec/MLSMessage.java"),
                    "Unexpected secondary type source: " + unit.getPath());
        }
    }
}
