/*******************************************************************************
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
package org.sandbox.jdt.internal.corext.util;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IMethod;
import org.eclipse.jdt.core.IType;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.JavaModelException;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.internal.compiler.util.CtSym;
import org.eclipse.jdt.internal.compiler.util.JRTUtil;
import org.eclipse.jdt.internal.core.JrtPackageFragmentRoot;

/** The platform types and receiver methods exposed by the project's compiler release. */
final class TypeWideningRelease {
	private static final int ACCESS_FLAGS = Modifier.PUBLIC | Modifier.PROTECTED | Modifier.PRIVATE | Modifier.STATIC;
	private final Map<IType, ReleaseType> types = new HashMap<>();
	private final String targetRelease;

	// CURRENT uses the original JDT binding, MISSING rejects the candidate.
	private record ReleaseType(boolean available, Map<String, Integer> methods) {
		static final ReleaseType CURRENT = new ReleaseType(true, Map.of());
		static final ReleaseType MISSING = new ReleaseType(false, Map.of());
	}

	TypeWideningRelease(IJavaElement element) {
		var project = element == null ? null : element.getJavaProject();
		targetRelease = project != null && JavaCore.ENABLED.equals(project.getOption(JavaCore.COMPILER_RELEASE, true))
				? project.getOption(JavaCore.COMPILER_COMPLIANCE, true) : null;
	}

	boolean includesType(ITypeBinding binding) {
		return targetRelease == null || TypeWideningAnalyzer.allReferencedTypesMatch(binding,
				type -> types.computeIfAbsent(type, this::readType).available());
	}

	boolean includesMethod(IMethodBinding binding) {
		if (targetRelease == null) {
			return true;
		}
		var declaration = binding.getMethodDeclaration();
		var owner = declaration.getDeclaringClass();
		if (owner == null || !(owner.getTypeDeclaration().getJavaElement() instanceof IType type)) {
			return false;
		}
		ReleaseType target = types.computeIfAbsent(type, this::readType);
		if (target == ReleaseType.CURRENT) {
			return true;
		}
		if (!target.available() || !(declaration.getJavaElement() instanceof IMethod method)) {
			return false;
		}
		try {
			// Binary IMethod supplies the JVM descriptor, including erased bounds and return type.
			Integer flags = target.methods().get(method.getElementName() + method.getSignature());
			return flags != null && (flags & ACCESS_FLAGS) == (declaration.getModifiers() & ACCESS_FLAGS);
		} catch (JavaModelException exception) {
			return false;
		}
	}

	private ReleaseType readType(IType type) {
		if (!(type.getAncestor(IJavaElement.PACKAGE_FRAGMENT_ROOT) instanceof JrtPackageFragmentRoot root)) {
			return ReleaseType.CURRENT;
		}
		String release = targetRelease.startsWith("1.") ? targetRelease.substring(2) : targetRelease; //$NON-NLS-1$
		try {
			var image = root.getPath().toFile();
			String version = JRTUtil.getJdkRelease(image);
			if (version == null) {
				return ReleaseType.MISSING;
			}
			int target = Integer.parseInt(release);
			int actual = Runtime.Version.parse(version).feature();
			if (target >= actual) {
				return target == actual ? ReleaseType.CURRENT : ReleaseType.MISSING;
			}
			var libraryDirectory = image.toPath().getParent();
			if (libraryDirectory == null || libraryDirectory.getParent() == null) {
				return ReleaseType.MISSING;
			}
			var symbols = JRTUtil.getCtSym(libraryDirectory.getParent());
			String binary = type.getFullyQualifiedName('$').replace('.', '/') + ".sig"; //$NON-NLS-1$
			Path signature = symbols.getFullPath(CtSym.getReleaseCode(release), binary, root.getElementName());
			if (signature == null) {
				return ReleaseType.MISSING;
			}
			Map<String, Integer> methods = new HashMap<>();
			for (var method : ClassFile.of().parse(signature).methods()) {
				methods.put(method.methodName().stringValue() + method.methodType().stringValue(), method.flags().flagsMask());
			}
			return new ReleaseType(true, methods);
		} catch (IOException | IllegalArgumentException exception) {
			return ReleaseType.MISSING;
		}
	}
}
