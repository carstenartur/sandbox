/* *****************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *     Carsten Hammer
 *******************************************************************************/
package org.sandbox.functional.core.terminal;

import java.util.ArrayList;
import java.util.List;
import org.sandbox.functional.core.model.FunctionalExpression;

/**
 * Represents a forEach or forEachOrdered terminal operation.
 * A supplied statement list is copied at construction. The accessor returns the
 * terminal's editable list, or {@code null} when no statement list was supplied.
 */
public record ForEachTerminal(
    List<String> bodyStatements,
    boolean ordered,
    FunctionalExpression function
) implements TerminalOperation {

    public ForEachTerminal {
        if (bodyStatements != null) {
            bodyStatements = new ArrayList<>(bodyStatements);
        }
    }

    public ForEachTerminal(List<String> bodyStatements, boolean ordered) {
        this(bodyStatements, ordered, null);
    }
    
    /**
     * Creates a ForEachTerminal with unordered forEach.
     * @param bodyStatements the statements to execute for each element
     */
    public ForEachTerminal(List<String> bodyStatements) {
        this(bodyStatements, false);
    }
    
    @Override
    public String operationType() { 
        return ordered ? "forEachOrdered" : "forEach"; 
    }
}
