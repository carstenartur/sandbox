/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import com.google.gson.Gson;

/** Actual JavaCompile inputs exported by the pinned upstream Gradle build. */
record BouncyCastleModel(List<View> views, List<Empty> empty) {
    record Empty(String name, String task) { }
    record View(String name, String task, String source, String target, Integer release,
            String encoding, String javaHome, List<String> roots, List<String> files,
            List<String> classpath, List<String> sourcepath, List<String> compilerArgs,
            String destination) { }

    static BouncyCastleModel read(Path checkout, Path json) throws IOException {
        var model = new Gson().fromJson(Files.readString(json), BouncyCastleModel.class);
        assertNotNull(model, "Missing native model");
        assertNotNull(model.views(), "Missing JavaCompile inventory");
        assertNotNull(model.empty(), "Missing empty-task inventory");
        assertFalse(model.views().isEmpty(), "No native compilation contexts");
        Path physicalCheckout = checkout.toRealPath();
        var names = new HashSet<String>();
        var tasks = new HashSet<String>();
        for (View view : model.views()) {
            assertTrue(view.name().matches("bc-[A-Za-z0-9-]+") && names.add(view.name()), "Invalid/duplicate view: " + view.name());
            assertTrue(tasks.add(view.task()), "Duplicate compilation task: " + view.task());
            assertNotNull(view.source());
            assertNotNull(view.target());
            assertTrue(java.nio.charset.Charset.isSupported(view.encoding()), "Unsupported source encoding");
            assertEquals(Path.of(System.getProperty("java.home")).toRealPath(), Path.of(view.javaHome()).toRealPath(),
                    "The JDT view must use the actual native compiler JDK");
            assertFalse(view.files().isEmpty(), "Empty task misreported as a populated view: " + view.task());
            var files = new HashSet<Path>();
            for (String file : view.files()) {
                Path path = Path.of(file);
                assertTrue(path.isAbsolute() && Files.isRegularFile(path), "Missing selected native source: " + file);
                assertTrue(path.toRealPath().startsWith(physicalCheckout), "Source outside the pinned checkout: " + file);
                assertTrue(files.add(path.toRealPath()), "Duplicate selected native source: " + file);
                assertTrue(view.roots().stream().map(Path::of).anyMatch(path::startsWith), "Source has no declared root: " + file);
            }
            for (String binary : view.classpath()) assertTrue(Path.of(binary).isAbsolute(), "Relative native classpath entry");
            assertNotNull(view.sourcepath());
            assertNotNull(view.compilerArgs());
        }
        for (Empty empty : model.empty()) {
            assertTrue(names.add(empty.name()), "Empty view duplicates a populated view");
            assertTrue(tasks.add(empty.task()), "Empty task duplicates a populated task");
        }
        return model;
    }
}
