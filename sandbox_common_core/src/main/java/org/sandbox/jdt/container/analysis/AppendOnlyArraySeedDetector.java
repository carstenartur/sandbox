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

import static org.sandbox.jdt.container.analysis.ContainerAstFacts.expressionStatement;
import static org.sandbox.jdt.container.analysis.ContainerAstFacts.isArrayLength;
import static org.sandbox.jdt.container.analysis.ContainerAstFacts.isOne;
import static org.sandbox.jdt.container.analysis.ContainerAstFacts.nextStatement;
import static org.sandbox.jdt.container.analysis.ContainerAstFacts.sameVariable;
import static org.sandbox.jdt.container.analysis.ContainerAstFacts.unwrap;
import static org.sandbox.jdt.container.analysis.ContainerAstFacts.variableBinding;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ArrayAccess;
import org.eclipse.jdt.core.dom.Assignment;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ExpressionStatement;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.IVariableBinding;
import org.eclipse.jdt.core.dom.InfixExpression;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.sandbox.jdt.container.api.ContainerShape;
import org.sandbox.jdt.container.api.ContainerUsageProfile;
import org.sandbox.jdt.container.api.ContainerUsageProfile.AliasingContract;
import org.sandbox.jdt.container.api.ContainerUsageProfile.AnalysisCompleteness;
import org.sandbox.jdt.container.api.ContainerUsageProfile.ConcurrencyProfile;
import org.sandbox.jdt.container.api.ContainerUsageProfile.ContainerIdentity;
import org.sandbox.jdt.container.api.ContainerUsageProfile.ElementDomain;
import org.sandbox.jdt.container.api.ContainerUsageProfile.EscapeLevel;
import org.sandbox.jdt.container.api.ContainerUsageProfile.MutationLifecycle;
import org.sandbox.jdt.container.api.ContainerUsageProfile.NullContract;
import org.sandbox.jdt.container.api.ContainerUsageProfile.OrderRequirement;
import org.sandbox.jdt.container.api.ContainerUsageProfile.UniquenessRequirement;
import org.sandbox.jdt.container.api.UsageEvidence;
import org.sandbox.jdt.container.api.UsageEvidence.Kind;
import org.sandbox.jdt.internal.common.AstProcessing;
import org.sandbox.jdt.internal.common.ReferenceHolder;

/**
 * Finds local seeds where a reference array is grown by one element and the new tail
 * slot is assigned immediately afterwards.
 *
 * <p>The implementation uses an explicit scoped AST pipeline: after a semantically
 * matching {@code java.util.Arrays.copyOf(...)} invocation, the next stage searches
 * only the immediately following statement for the corresponding tail write.</p>
 *
 * <p>This detector deliberately stops at {@link AnalysisCompleteness#LOCAL_SEED}.
 * It does not claim that all array uses are append-only, that aliases do not escape or
 * that method signatures may already be migrated. Those proofs belong to the later
 * usage and multi-file planning stages.</p>
 */
public final class AppendOnlyArraySeedDetector {

	private static final int CURRENT_GROWTH= 0;

	/** Finds deterministic, source-ordered append-only array seeds. */
	public List<ContainerUsageProfile> findSeeds(CompilationUnit compilationUnit) {
		return collectSeeds(compilationUnit, false);
	}

	/** Includes rejected primitive append patterns for read-only reports. */
	public List<ContainerUsageProfile> findReportSeeds(CompilationUnit compilationUnit) {
		return collectSeeds(compilationUnit, true);
	}

	private static List<ContainerUsageProfile> collectSeeds(CompilationUnit compilationUnit, boolean includePrimitive) {
		Objects.requireNonNull(compilationUnit, "compilationUnit"); //$NON-NLS-1$

		List<ContainerUsageProfile> profiles= new ArrayList<>();
		ReferenceHolder<Integer, GrowthSeed> state= ReferenceHolder.createIndexed();

		AstProcessing.scoped(state)
				.find(MethodInvocation.class,
						(copyOf, holder) -> growthSeed(copyOf, includePrimitive).isPresent(),
						(copyOf, holder) -> holder.put(
								CURRENT_GROWTH, growthSeed(copyOf, includePrimitive).orElseThrow()),
						AppendOnlyArraySeedDetector::followingStatementScope)
				.then(ArrayAccess.class,
						AppendOnlyArraySeedDetector::isTailWrite,
						(arrayAccess, holder) -> collectTailWrite(arrayAccess, holder, profiles))
				.build(compilationUnit);

		return List.copyOf(profiles);
	}

	private static Optional<GrowthSeed> growthSeed(MethodInvocation copyOf, boolean includePrimitive) {
		if (!isArraysCopyOf(copyOf) || copyOf.arguments().size() != 2) {
			return Optional.empty();
		}

		Assignment growthAssignment= enclosingAssignment(copyOf);
		if (growthAssignment == null
				|| growthAssignment.getOperator() != Assignment.Operator.ASSIGN
				|| unwrap(growthAssignment.getRightHandSide()) != copyOf) {
			return Optional.empty();
		}

		Expression array= unwrap(growthAssignment.getLeftHandSide());
		Expression sourceArray= (Expression) copyOf.arguments().get(0);
		Expression requestedLength= (Expression) copyOf.arguments().get(1);
		if (!sameVariable(array, sourceArray) || !isLengthPlusOne(requestedLength, array)) {
			return Optional.empty();
		}

		Optional<IVariableBinding> binding= variableBinding(array);
		ITypeBinding arrayType= binding.map(IVariableBinding::getType)
				.orElseGet(array::resolveTypeBinding);
		ElementDomain elementDomain= elementDomain(arrayType);
		if (!includePrimitive && elementDomain == ElementDomain.PRIMITIVE) {
			return Optional.empty();
		}

		return Optional.of(new GrowthSeed(array, growthAssignment, binding, elementDomain));
	}

	private static boolean isArraysCopyOf(MethodInvocation invocation) {
		if (!"copyOf".equals(invocation.getName().getIdentifier())) { //$NON-NLS-1$
			return false;
		}
		IMethodBinding binding= invocation.resolveMethodBinding();
		if (binding != null && binding.getDeclaringClass() != null) {
			return "java.util.Arrays".equals( //$NON-NLS-1$
					binding.getDeclaringClass().getErasure().getQualifiedName());
		}
		Expression owner= invocation.getExpression();
		return owner != null && ("Arrays".equals(owner.toString()) //$NON-NLS-1$
				|| "java.util.Arrays".equals(owner.toString())); //$NON-NLS-1$
	}

	private static ASTNode followingStatementScope(MethodInvocation copyOf) {
		Assignment assignment= enclosingAssignment(copyOf);
		ExpressionStatement statement= assignment == null ? null : expressionStatement(assignment);
		return statement == null ? null : nextStatement(statement);
	}

	private static boolean isTailWrite(
			ArrayAccess arrayAccess,
			ReferenceHolder<Integer, GrowthSeed> state) {
		GrowthSeed seed= state.get(CURRENT_GROWTH);
		if (seed == null) {
			return false;
		}
		Assignment appendAssignment= enclosingAssignment(arrayAccess);
		return appendAssignment != null
				&& unwrap(appendAssignment.getLeftHandSide()) == arrayAccess
				&& sameVariable(seed.array(), arrayAccess.getArray())
				&& isLengthMinusOne(arrayAccess.getIndex(), seed.array());
	}

	private static void collectTailWrite(
			ArrayAccess arrayAccess,
			ReferenceHolder<Integer, GrowthSeed> state,
			List<ContainerUsageProfile> profiles) {
		GrowthSeed seed= state.remove(CURRENT_GROWTH);
		Assignment appendAssignment= enclosingAssignment(arrayAccess);
		if (seed != null && appendAssignment != null) {
			profiles.add(createProfile(seed, appendAssignment));
		}
	}

	private static ContainerUsageProfile createProfile(
			GrowthSeed seed,
			Assignment appendAssignment) {
		List<UsageEvidence> evidence= new ArrayList<>();
		evidence.add(evidence(
				Kind.ARRAY_GROWTH,
				"Array capacity is increased by one element", //$NON-NLS-1$
				seed.growthAssignment()));
		evidence.add(evidence(
				Kind.APPEND_WRITE,
				"The immediately following write targets the new tail slot", //$NON-NLS-1$
				appendAssignment));
		if (seed.elementDomain() == ElementDomain.REFERENCE
				|| seed.elementDomain() == ElementDomain.ENUM) {
			evidence.add(evidence(
					Kind.REFERENCE_COMPONENT,
					"The resolved array component is a reference type", //$NON-NLS-1$
					seed.array()));
		} else if (seed.elementDomain() == ElementDomain.PRIMITIVE) {
			evidence.add(evidence(Kind.REJECTION_BOUNDARY,
					"Retain the primitive array. A boxed collection changes element storage and requires a separate performance and representation proof.", seed.array())); //$NON-NLS-1$
		} else {
			evidence.add(evidence(
					Kind.UNRESOLVED_BINDING,
					"The array component type still requires binding validation", //$NON-NLS-1$
					seed.array()));
		}

		ContainerIdentity identity= new ContainerIdentity(
				seed.binding().map(value -> value.getVariableDeclaration().getKey()).orElse(""), //$NON-NLS-1$
				seed.array().toString(),
				seed.array().getStartPosition(),
				seed.array().getLength());

		return new ContainerUsageProfile(
				identity,
				ContainerShape.ARRAY,
				seed.elementDomain(),
				ContainerUsageProfile.AccessProfile.appendOnlyArraySeed(),
				OrderRequirement.UNKNOWN,
				UniquenessRequirement.UNKNOWN,
				MutationLifecycle.UNKNOWN,
				NullContract.UNKNOWN,
				AliasingContract.UNKNOWN,
				EscapeLevel.UNKNOWN,
				ConcurrencyProfile.unknown(),
				seed.elementDomain() == ElementDomain.PRIMITIVE ? AnalysisCompleteness.REJECTED : AnalysisCompleteness.LOCAL_SEED,
				evidence);
	}

	private static Assignment enclosingAssignment(ASTNode node) {
		ASTNode current= node;
		while (current.getParent() instanceof ParenthesizedExpression) {
			current= current.getParent();
		}
		return current.getParent() instanceof Assignment assignment ? assignment : null;
	}

	private static UsageEvidence evidence(Kind kind, String summary, ASTNode node) {
		return new UsageEvidence(kind, summary, node.getStartPosition(), node.getLength());
	}

	private static ElementDomain elementDomain(ITypeBinding arrayType) {
		if (arrayType == null || !arrayType.isArray()) {
			return ElementDomain.UNKNOWN;
		}
		ITypeBinding componentType= arrayType.getComponentType();
		if (componentType == null) {
			return ElementDomain.UNKNOWN;
		}
		if (componentType.isPrimitive()) {
			return ElementDomain.PRIMITIVE;
		}
		return componentType.isEnum() ? ElementDomain.ENUM : ElementDomain.REFERENCE;
	}

	private static boolean isLengthPlusOne(Expression expression, Expression array) {
		Expression unwrapped= unwrap(expression);
		if (!(unwrapped instanceof InfixExpression infix)
				|| infix.getOperator() != InfixExpression.Operator.PLUS
				|| !infix.extendedOperands().isEmpty()) {
			return false;
		}
		return isArrayLength(infix.getLeftOperand(), array) && isOne(infix.getRightOperand())
				|| isOne(infix.getLeftOperand()) && isArrayLength(infix.getRightOperand(), array);
	}

	private static boolean isLengthMinusOne(Expression expression, Expression array) {
		Expression unwrapped= unwrap(expression);
		if (!(unwrapped instanceof InfixExpression infix)
				|| infix.getOperator() != InfixExpression.Operator.MINUS
				|| !infix.extendedOperands().isEmpty()) {
			return false;
		}
		return isArrayLength(infix.getLeftOperand(), array) && isOne(infix.getRightOperand());
	}

	private record GrowthSeed(
			Expression array,
			Assignment growthAssignment,
			Optional<IVariableBinding> binding,
			ElementDomain elementDomain) {

		private GrowthSeed {
			Objects.requireNonNull(array, "array"); //$NON-NLS-1$
			Objects.requireNonNull(growthAssignment, "growthAssignment"); //$NON-NLS-1$
			Objects.requireNonNull(binding, "binding"); //$NON-NLS-1$
			Objects.requireNonNull(elementDomain, "elementDomain"); //$NON-NLS-1$
		}
	}
}
