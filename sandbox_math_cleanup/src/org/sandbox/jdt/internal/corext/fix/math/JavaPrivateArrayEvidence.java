/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.util.List;
import java.util.Objects;

/** Local-source obligations and the separately replayable mathematical storage plan. */
public record JavaPrivateArrayEvidence(Kind kind, String sourceSha256, String arrayBinding,
        String elementType, int cells, List<Integer> resetCells, List<String> storageNames) {
    public enum Kind { SCRATCH_REUSE, SCALAR_LOCALS }
    public JavaPrivateArrayEvidence {
        Objects.requireNonNull(kind); Objects.requireNonNull(sourceSha256);
        Objects.requireNonNull(arrayBinding); Objects.requireNonNull(elementType);
        resetCells = List.copyOf(resetCells); storageNames = List.copyOf(storageNames);
        if (cells < 1 || cells > 64 || storageNames.isEmpty())
            throw new IllegalArgumentException("PRIVATE_ARRAY_EVIDENCE_RANGE"); //$NON-NLS-1$
    }
    public String allocationContract() { return MathCleanUpOptions.PRIVATE_ARRAY_CONTRACT; }
}
