/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.triggerpattern.test.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;

/** Uses the existing exact test identity, multiplicity and result-state contract. */
public final class NativeTestInventory {
    private NativeTestInventory() { }

    public static void compare(Path baseline, Path actual, Path receipt) throws IOException {
        var comparison = JUnitXmlInventoryComparator.compare(baseline, actual,
                JUnitXmlInventoryComparator.Mapping.empty());
        if (comparison.baseline().passed() == 0 || comparison.migrated().passed() == 0) {
            var problems = new ArrayList<>(comparison.problems());
            problems.add("Each selected native task must execute passing tests");
            comparison = new JUnitXmlInventoryComparator.Comparison(comparison.baseline(), comparison.migrated(),
                    comparison.unexpectedMissing(), comparison.unexpectedAdded(), problems, "FAIL");
        }
        comparison.write(receipt);
        assertEquals("PASS", comparison.result(), comparison.toString());
    }
}
