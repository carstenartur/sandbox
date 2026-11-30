/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;

import org.eclipse.jdt.core.IClasspathAttribute;
import org.eclipse.jdt.core.IClasspathEntry;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.IPackageFragment;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.eclipse.jdt.internal.core.JavaProject;

/** Binary lookup names and conservative source packages supplied by one resolved classpath entry. */
record ClasspathTypes(Set<String> binaryNames, Set<String> sourcePackages) {
    static ClasspathTypes inspect(IJavaProject owner, IClasspathEntry entry) throws Exception {
        assertNull(owner.getModuleDescription(), "Preserve lookup order in modular projects");
        assertTrue(entry.getEntryKind() == IClasspathEntry.CPE_LIBRARY || entry.getEntryKind() == IClasspathEntry.CPE_PROJECT,
                "Cannot reorder this classpath entry: " + entry.getPath());
        assertOrdinaryClasspath(entry);
        Map<IPackageFragmentRoot, IClasspathEntry> effectiveEntries = new LinkedHashMap<>();
        // Follow the same source and transitive exported roots as JDT's name lookup. Include test code.
        var roots = ((JavaProject) owner).computePackageFragmentRoots(new IClasspathEntry[] {entry}, true, true, effectiveEntries);
        assertTrue(roots.length > 0, "Missing roots for " + entry.getPath());
        var names = new LinkedHashSet<String>();
        var packages = new LinkedHashSet<String>();
        for (var root : roots) {
            assertOrdinaryClasspath(effectiveEntries.get(root));
            assertNull(root.getJavaProject().getModuleDescription(), "Modular source or dependency: " + root.getPath());
            boolean source = root.getKind() == IPackageFragmentRoot.K_SOURCE;
            if (source) assertEquals(IClasspathEntry.CPE_PROJECT, entry.getEntryKind(), "Unexpected source root: " + root);
            var children = root.getChildren();
            assertTrue(source || children.length > 0, "Cannot inventory binary root " + root.getPath());
            for (var child : children) {
                var fragment = (IPackageFragment) child;
                String pkg = fragment.getElementName();
                if (source) {
                    // A package may contain secondary, nested, local or generated types.
                    if (fragment.getCompilationUnits().length > 0) packages.add(pkg);
                } else {
                    for (var file : fragment.getOrdinaryClassFiles()) {
                        String simple = file.getElementName();
                        names.add((pkg.isEmpty() ? "" : pkg + ".") + simple.substring(0, simple.length() - ".class".length()));
                    }
                }
            }
            if (root.isArchive()) addVersionedNames(root, names);
        }
        return new ClasspathTypes(Set.copyOf(names), Set.copyOf(packages));
    }

    private static void assertOrdinaryClasspath(IClasspathEntry entry) {
        assertNotNull(entry, "Missing resolved classpath entry for a package root");
        for (var attribute : entry.getExtraAttributes())
            assertFalse((IClasspathAttribute.MODULE.equals(attribute.getName()) && Boolean.parseBoolean(attribute.getValue()))
                    || IClasspathAttribute.PATCH_MODULE.equals(attribute.getName()), "Cannot reorder a module path: " + entry);
    }

    private static void addVersionedNames(IPackageFragmentRoot root, Set<String> names) throws Exception {
        var resource = root.getResource();
        Path file = (resource == null ? root.getPath() : resource.getLocation()).toFile().toPath();
        // Per-source release settings can select different views of a multi-release archive.
        try (var jar = new JarFile(file.toFile())) {
            if (!jar.isMultiRelease()) return;
            String prefix = "META-INF/versions/";
            jar.stream().map(java.util.jar.JarEntry::getName).filter(n -> n.startsWith(prefix) && n.endsWith(".class"))
                    .map(n -> n.substring(n.indexOf('/', prefix.length()) + 1, n.length() - ".class".length()))
                    .filter(n -> !n.equals("module-info")).map(n -> n.replace('/', '.')).forEach(names::add);
        }
    }
}
