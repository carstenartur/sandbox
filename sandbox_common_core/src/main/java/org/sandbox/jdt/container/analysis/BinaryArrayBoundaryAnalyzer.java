/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.container.analysis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.MethodInvocation;

import org.sandbox.jdt.container.api.UsageEvidence;

/** Identifies direct byte-array boundaries of resolved JDK binary I/O contracts. */
public final class BinaryArrayBoundaryAnalyzer {
	private static final Map<String, Set<String>> CONTRACTS= Map.of(
			"write", Set.of("java.io.DataOutput", "java.io.OutputStream"), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			"read", Set.of("java.io.InputStream"), //$NON-NLS-1$ //$NON-NLS-2$
			"readFully", Set.of("java.io.DataInput")); //$NON-NLS-1$ //$NON-NLS-2$
	private static final List<String> BUFFER= List.of("byte[]"); //$NON-NLS-1$
	private static final List<String> SLICE= List.of("byte[]", "int", "int"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

	private BinaryArrayBoundaryAnalyzer() {
	}

	public record Boundary(String candidate, UsageEvidence evidence) {}

	public static List<Boundary> analyze(CompilationUnit root, Runnable checkCanceled) {
		List<Boundary> result= new ArrayList<>();
		root.accept(new ASTVisitor() {
			@Override
			public boolean visit(MethodInvocation call) {
				checkCanceled.run();
				if (call.arguments().isEmpty()) {
					return true;
				}
				var argument= (Expression) call.arguments().getFirst();
				var variable= ContainerAstFacts.variableBinding(argument);
				if (variable.isEmpty() || !variable.get().getType().isArray()
						|| !"byte".equals(variable.get().getType().getComponentType().getName())) { //$NON-NLS-1$
					return true;
				}
				var method= call.resolveMethodBinding();
				if (method == null || method.isRecovered() || !isBinaryApi(call, method.getMethodDeclaration())) {
					return true;
				}
				result.add(new Boundary(variable.get().getName(), new UsageEvidence(UsageEvidence.Kind.REJECTION_BOUNDARY,
						"Retain the byte array at this binary I/O boundary. The API reads or writes its bytes and may observe the specified offsets and lengths.", //$NON-NLS-1$
						argument.getStartPosition(), argument.getLength())));
				return true;
			}
		});
		return List.copyOf(result);
	}

	private static boolean isBinaryApi(MethodInvocation call, IMethodBinding method) {
		Set<String> contracts= CONTRACTS.get(method.getName());
		if (contracts == null) {
			return false;
		}
		List<String> parameters= Arrays.stream(method.getParameterTypes()).map(ITypeBinding::getQualifiedName).toList();
		if (!BUFFER.equals(parameters) && !SLICE.equals(parameters)) {
			return false;
		}
		ITypeBinding declaringType= method.getDeclaringClass();
		Set<String> visited= new HashSet<>();
		if (hasContract(declaringType, contracts, visited)) {
			return true;
		}
		// A class can implement a DataInput/DataOutput method inherited from an unrelated base.
		return hasContract(receiverType(call, declaringType), contracts, visited);
	}

	private static ITypeBinding receiverType(MethodInvocation call, ITypeBinding declaringType) {
		if (call.getExpression() != null) {
			return call.getExpression().resolveTypeBinding();
		}
		// An unqualified call uses the nearest enclosing instance that provides the resolved method.
		ITypeBinding receiver= ContainerAstFacts.enclosingType(call);
		while (receiver != null && !receiver.isRecovered()
				&& !receiver.getErasure().isSubTypeCompatible(declaringType.getErasure())) {
			receiver= receiver.getDeclaringClass();
		}
		return receiver;
	}

	private static boolean hasContract(ITypeBinding type, Set<String> contracts, Set<String> visited) {
		if (type == null || type.isRecovered() || !visited.add(type.getKey())) {
			return false;
		}
		if (!type.isFromSource() && contracts.contains(type.getQualifiedName())) {
			return true;
		}
		for (ITypeBinding iface : type.getInterfaces()) {
			if (hasContract(iface, contracts, visited)) {
				return true;
			}
		}
		return hasContract(type.getSuperclass(), contracts, visited);
	}
}
