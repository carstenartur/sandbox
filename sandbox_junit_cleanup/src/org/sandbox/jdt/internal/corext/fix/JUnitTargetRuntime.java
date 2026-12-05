/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer and others.
 * This program and the accompanying materials are made available under the
 * Eclipse Public License 2.0: https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.internal.corext.fix;

import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.JavaModelException;
import org.sandbox.jdt.triggerpattern.api.GuardContext;
import org.sandbox.jdt.triggerpattern.api.GuardFunction;

/** Requires target types on the project's real, current classpath. */
public final class JUnitTargetRuntime implements GuardFunction {

	public static boolean hasJupiterApi(IJavaProject project) {
		return hasType(project, "org.junit.jupiter.api.Test"); //$NON-NLS-1$
	}

	public static boolean hasType(IJavaProject project, String qualifiedName) {
		if (project == null || !project.exists()) return false;
		try {
			var type= project.findType(qualifiedName);
			return type != null && type.exists();
		} catch (JavaModelException unavailableClasspath) {
			return false;
		}
	}

	@Override
	public boolean evaluate(GuardContext context, Object... arguments) {
		if (arguments.length != 1 || !(arguments[0] instanceof String type)) return false;
		var root= context.getCompilationUnit();
		return root != null && root.getJavaElement() != null
				&& hasType(root.getJavaElement().getJavaProject(), type);
	}
}
