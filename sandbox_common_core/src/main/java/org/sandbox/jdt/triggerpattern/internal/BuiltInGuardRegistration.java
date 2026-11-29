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
package org.sandbox.jdt.triggerpattern.internal;

import static org.sandbox.jdt.triggerpattern.internal.BuiltInGuards.argument;
import static org.sandbox.jdt.triggerpattern.internal.BuiltInGuards.nonNegativeIntegerArgument;
import static org.sandbox.jdt.triggerpattern.internal.BuiltInGuards.typeOperands;
import static org.sandbox.jdt.triggerpattern.internal.BuiltInGuards.validateArguments;
import static org.sandbox.jdt.triggerpattern.internal.BuiltInGuards.validatePlaceholderName;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.IVariableBinding;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
import org.eclipse.jdt.core.dom.Type;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.sandbox.jdt.triggerpattern.api.GuardContext;
import org.sandbox.jdt.triggerpattern.api.GuardFunction;
import org.sandbox.jdt.triggerpattern.api.SemanticPlanValue;
import org.sandbox.jdt.triggerpattern.api.SemanticPlanValue.ListValue;
import org.sandbox.jdt.triggerpattern.api.SemanticRewritePlan.NodeKey;

/** Canonical registration entry point for built-in guard functions. */
public final class BuiltInGuardRegistration {

	enum HierarchyMatch {
		MATCH,
		NO_MATCH,
		UNKNOWN
	}

	private BuiltInGuardRegistration() {
	}

	/** Registers built-in guards with strict plan-aware migration guards. */
	public static void registerAll(Map<String, GuardFunction> guards) {
		BuiltInGuards.registerAll(guards);
		guards.put("stringSubstringSafe", StringCleanupGuards::substringSafe); //$NON-NLS-1$
		guards.put("stringIsBlankSafe", StringCleanupGuards::isBlankSafe); //$NON-NLS-1$
		guards.put("stringIndexOfContainsSafe", StringCleanupGuards::indexOfContainsSafe); //$NON-NLS-1$
		guards.put("mapViewOperationSafe", MapViewCleanupGuards::operationSafe); //$NON-NLS-1$
		guards.put("miscNoCommentsOrSwitch", MiscCleanupGuards::noCommentsOrSwitch); //$NON-NLS-1$
		guards.put("miscPrimitiveBooleanConditionalSafe", MiscCleanupGuards::primitiveBooleanConditional); //$NON-NLS-1$
		guards.put("instanceof", BuiltInGuardRegistration::evaluateInstanceOf); //$NON-NLS-1$
		guards.put("subtypeOf", BuiltInGuardRegistration::evaluateSubtypeOf); //$NON-NLS-1$
		guards.put("genericTypeIs", BuiltInGuardRegistration::evaluateGenericTypeIs); //$NON-NLS-1$
		guards.put("plannedRole", BuiltInGuardRegistration::evaluatePlannedRole); //$NON-NLS-1$
		guards.put("enclosingPlannedRole", BuiltInGuardRegistration::evaluateEnclosingPlannedRole); //$NON-NLS-1$
		guards.put("plannedValue", BuiltInGuardRegistration::evaluatePlannedValue); //$NON-NLS-1$
		guards.put("enclosingPlannedValue", BuiltInGuardRegistration::evaluateEnclosingPlannedValue); //$NON-NLS-1$
		guards.put("plannedNodeValue", BuiltInGuardRegistration::evaluatePlannedNodeValue); //$NON-NLS-1$
		guards.put("plannedListContains", BuiltInGuardRegistration::evaluatePlannedListContains); //$NON-NLS-1$
		guards.put("plannedRelation", BuiltInGuardRegistration::evaluatePlannedRelation); //$NON-NLS-1$
		guards.put("plannedRelationValue", BuiltInGuardRegistration::evaluatePlannedRelationValue); //$NON-NLS-1$
		guards.put("plannedOutgoingRelation", BuiltInGuardRegistration::evaluatePlannedOutgoingRelation); //$NON-NLS-1$
		guards.put("plannedIncomingRelation", BuiltInGuardRegistration::evaluatePlannedIncomingRelation); //$NON-NLS-1$
		guards.put("plannedRelationCount", BuiltInGuardRegistration::evaluatePlannedRelationCount); //$NON-NLS-1$
	}

	private static boolean evaluatePlannedRole(GuardContext context, Object... args) {
		PlanNodeArguments parsed= planNodeArguments(context, "plannedRole", args, 1); //$NON-NLS-1$
		return parsed != null && parsed.node() != null && context.getSemanticPlan().hasRole(parsed.node(), parsed.name());
	}

	private static boolean evaluateEnclosingPlannedRole(GuardContext context, Object... args) {
		PlanNodeArguments parsed= planNodeArguments(context, "enclosingPlannedRole", args, 1); //$NON-NLS-1$
		return parsed != null && parsed.node() != null
				&& context.getSemanticPlan().hasEnclosingRole(parsed.node(), parsed.name());
	}

	private static boolean evaluatePlannedValue(GuardContext context, Object... args) {
		PlanNodeArguments parsed= planNodeArguments(context, "plannedValue", args, 2); //$NON-NLS-1$
		return parsed != null && parsed.node() != null && context.getSemanticPlan().hasValue(parsed.node(),
				parsed.name(), literal(args, parsed.offset() + 1));
	}

	private static boolean evaluateEnclosingPlannedValue(GuardContext context, Object... args) {
		PlanNodeArguments parsed= planNodeArguments(context, "enclosingPlannedValue", args, 2); //$NON-NLS-1$
		return parsed != null && parsed.node() != null && context.getSemanticPlan().hasEnclosingValue(parsed.node(),
				parsed.name(), literal(args, parsed.offset() + 1));
	}

	private static boolean evaluatePlannedNodeValue(GuardContext context, Object... args) {
		PlanNodeArguments parsed= planNodeArguments(context, "plannedNodeValue", args, 2); //$NON-NLS-1$
		if (parsed == null) {
			return false;
		}
		NodeKey expectedKey= NodeKey.from(planTarget(context, "plannedNodeValue", args, parsed.offset() + 1)); //$NON-NLS-1$
		return parsed.node() != null && expectedKey != null
				&& context.getSemanticPlan().hasValue(parsed.node(), parsed.name(), SemanticPlanValue.node(expectedKey));
	}

	private static boolean evaluatePlannedListContains(GuardContext context, Object... args) {
		PlanNodeArguments parsed= planNodeArguments(context, "plannedListContains", args, 2); //$NON-NLS-1$
		if (parsed == null || parsed.node() == null) {
			return false;
		}
		SemanticPlanValue expected= literal(args, parsed.offset() + 1);
		return context.getSemanticPlan().value(parsed.node(), parsed.name())
				.filter(ListValue.class::isInstance)
				.map(ListValue.class::cast)
				.filter(value -> value.values().contains(expected))
				.isPresent();
	}

	private static boolean evaluatePlannedRelation(GuardContext context, Object... args) {
		PlanNodeArguments parsed= planNodeArguments(context, "plannedRelation", args, 2); //$NON-NLS-1$
		if (parsed == null) {
			return false;
		}
		ASTNode target= planTarget(context, "plannedRelation", args, parsed.offset() + 1); //$NON-NLS-1$
		return parsed.node() != null && target != null
				&& context.getSemanticPlan().hasRelation(parsed.node(), parsed.name(), target);
	}

	private static boolean evaluatePlannedRelationValue(GuardContext context, Object... args) {
		PlanNodeArguments parsed= planNodeArguments(context, "plannedRelationValue", args, 4); //$NON-NLS-1$
		if (parsed == null) {
			return false;
		}
		String attribute= planName(context, "plannedRelationValue", args, parsed.offset() + 2); //$NON-NLS-1$
		if (attribute == null) {
			return false;
		}
		ASTNode target= planTarget(context, "plannedRelationValue", args, parsed.offset() + 1); //$NON-NLS-1$
		return parsed.node() != null && target != null && context.getSemanticPlan().hasRelationValue(parsed.node(),
				parsed.name(), target, attribute, literal(args, parsed.offset() + 3));
	}

	private static boolean evaluatePlannedOutgoingRelation(GuardContext context, Object... args) {
		PlanNodeArguments parsed= planNodeArguments(context, "plannedOutgoingRelation", args, 1); //$NON-NLS-1$
		return parsed != null && parsed.node() != null && !context.getSemanticPlan()
				.outgoing(parsed.node(), parsed.name()).isEmpty();
	}

	private static boolean evaluatePlannedIncomingRelation(GuardContext context, Object... args) {
		PlanNodeArguments parsed= planNodeArguments(context, "plannedIncomingRelation", args, 1); //$NON-NLS-1$
		return parsed != null && parsed.node() != null && !context.getSemanticPlan()
				.incoming(parsed.node(), parsed.name()).isEmpty();
	}

	private static boolean evaluatePlannedRelationCount(GuardContext context, Object... args) {
		PlanNodeArguments parsed= planNodeArguments(context, "plannedRelationCount", args, 2); //$NON-NLS-1$
		if (parsed == null) {
			return false;
		}
		int count= nonNegativeIntegerArgument(context, "plannedRelationCount", //$NON-NLS-1$
				argument(args, parsed.offset() + 1));
		return count >= 0 && parsed.node() != null && context.getSemanticPlan()
				.outgoing(parsed.node(), parsed.name()).size() == count;
	}

	/**
	 * Resolves the optional leading bound-node argument shared by all plan guards.
	 * Extra or missing arguments are rejected rather than ignored.
	 */
	private static PlanNodeArguments planNodeArguments(GuardContext context, String guardName, Object[] args,
			int implicitArity) {
		if (!validateArguments(context, guardName, args, implicitArity, implicitArity + 1)) {
			return null;
		}
		int offset= args.length - implicitArity;
		String name= planName(context, guardName, args, offset);
		if (name == null) {
			return null;
		}
		if (offset == 0) {
			return new PlanNodeArguments(context.getMatchedNode(), name, offset);
		}
		String placeholder= argument(args, 0);
		return validatePlaceholderName(context, guardName, placeholder)
				? new PlanNodeArguments(context.getBinding(placeholder), name, offset) : null;
	}

	private static String planName(GuardContext context, String guardName, Object[] args, int index) {
		String name= stripQuotes(argument(args, index));
		if (name.isBlank()) {
			context.markUnknown(guardName, "Expected a semantic plan name"); //$NON-NLS-1$
			return null;
		}
		return name;
	}

	private static ASTNode planTarget(GuardContext context, String guardName, Object[] args, int index) {
		String placeholder= argument(args, index);
		return validatePlaceholderName(context, guardName, placeholder) ? context.getBinding(placeholder) : null;
	}

	private static boolean evaluateInstanceOf(GuardContext context, Object... args) {
		var operands= typeOperands(context, "instanceof", args, 1); //$NON-NLS-1$
		if (operands == null) {
			return false;
		}
		ASTNode node= context.getBinding(operands.placeholder());
		if (node == null) {
			return false;
		}
		ITypeBinding binding= resolveTypeBinding(node);
		if (binding == null) {
			context.markUnknown("instanceof", //$NON-NLS-1$
					"Cannot resolve the type of " + operands.placeholder()); //$NON-NLS-1$
			return true;
		}
		if (binding.isRecovered()) {
			context.markUnknown("instanceof", //$NON-NLS-1$
					"The recovered type of " + operands.placeholder() + " is incomplete"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		String expectedType= stripQuotes(operands.type());
		return BuiltInGuards.matchesInstanceOfType(binding, expectedType, BuiltInGuardRegistration::matchesTypeName);
	}

	private static boolean evaluateSubtypeOf(GuardContext context, Object... args) {
		var operands= typeOperands(context, "subtypeOf", args, 1); //$NON-NLS-1$
		if (operands == null) {
			return false;
		}
		ASTNode node= context.getBinding(operands.placeholder());
		if (node == null) {
			return false;
		}
		ITypeBinding binding= resolveTypeBinding(node);
		if (binding == null) {
			context.markUnknown("subtypeOf", //$NON-NLS-1$
					"Cannot resolve the type hierarchy of " + operands.placeholder()); //$NON-NLS-1$
			return true;
		}
		HierarchyMatch match= subtypeMatch(binding, stripQuotes(operands.type()), new HashSet<>());
		if (match == HierarchyMatch.UNKNOWN) {
			context.markUnknown("subtypeOf", //$NON-NLS-1$
					"Cannot resolve the complete type hierarchy of " + operands.placeholder()); //$NON-NLS-1$
			return true;
		}
		return match == HierarchyMatch.MATCH;
	}

	static HierarchyMatch subtypeMatch(ITypeBinding binding, String expectedType, Set<String> visited) {
		if (binding == null) {
			return HierarchyMatch.NO_MATCH;
		}
		if (binding.isRecovered()) {
			return HierarchyMatch.UNKNOWN;
		}
		ITypeBinding declaration= binding.getTypeDeclaration();
		if (declaration == null || declaration.isRecovered()) {
			return HierarchyMatch.UNKNOWN;
		}
		String key= declaration.getKey();
		String identity= key == null || key.isBlank() ? declaration.getQualifiedName() : key;
		if (identity != null && !identity.isBlank() && !visited.add(identity)) {
			return HierarchyMatch.NO_MATCH;
		}
		if (matchesTypeName(declaration, expectedType)) {
			return HierarchyMatch.MATCH;
		}
		boolean unknown= false;
		HierarchyMatch superclassMatch= subtypeMatch(declaration.getSuperclass(), expectedType, visited);
		if (superclassMatch == HierarchyMatch.MATCH) {
			return HierarchyMatch.MATCH;
		}
		unknown= superclassMatch == HierarchyMatch.UNKNOWN;
		for (ITypeBinding iface : declaration.getInterfaces()) {
			HierarchyMatch interfaceMatch= subtypeMatch(iface, expectedType, visited);
			if (interfaceMatch == HierarchyMatch.MATCH) {
				return HierarchyMatch.MATCH;
			}
			unknown|= interfaceMatch == HierarchyMatch.UNKNOWN;
		}
		return unknown ? HierarchyMatch.UNKNOWN : HierarchyMatch.NO_MATCH;
	}

	private static boolean evaluateGenericTypeIs(GuardContext context, Object... args) {
		var operands= typeOperands(context, "genericTypeIs", args, 2); //$NON-NLS-1$
		if (operands == null) {
			return false;
		}
		int index= nonNegativeIntegerArgument(context, "genericTypeIs", argument(args, 1)); //$NON-NLS-1$
		if (index < 0) {
			return false;
		}
		ASTNode node= context.getBinding(operands.placeholder());
		if (node == null) {
			return false;
		}
		ITypeBinding binding= resolveTypeBinding(node);
		if (binding == null) {
			context.markUnknown("genericTypeIs", //$NON-NLS-1$
					"Cannot resolve generic type arguments for " + operands.placeholder()); //$NON-NLS-1$
			return true;
		}
		if (binding.isRecovered()) {
			context.markUnknown("genericTypeIs", //$NON-NLS-1$
					"The recovered generic type of " + operands.placeholder() + " is incomplete"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		if (binding.isRawType()) {
			context.markUnknown("genericTypeIs", //$NON-NLS-1$
					"Generic type arguments are erased for " + operands.placeholder()); //$NON-NLS-1$
			return false;
		}
		ITypeBinding[] arguments= binding.getTypeArguments();
		if (index >= arguments.length) {
			return false;
		}
		if (arguments[index] == null) {
			context.markUnknown("genericTypeIs", //$NON-NLS-1$
					"Cannot resolve generic type argument " + index + " for " + operands.placeholder()); //$NON-NLS-1$ //$NON-NLS-2$
			return false;
		}
		if (arguments[index].isRecovered()) {
			context.markUnknown("genericTypeIs", //$NON-NLS-1$
					"Generic type argument " + index + " for " + operands.placeholder() + " is recovered"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		}
		return matchesTypeName(arguments[index], stripQuotes(operands.type()));
	}

	private static SemanticPlanValue literal(Object[] args, int index) {
		return SemanticPlanValue.fromGuardLiteral(argument(args, index));
	}

	private static ITypeBinding resolveTypeBinding(ASTNode node) {
		if (node instanceof Expression expression) {
			return expression.resolveTypeBinding();
		}
		if (node instanceof Type type) {
			return type.resolveBinding();
		}
		if (node instanceof SingleVariableDeclaration declaration) {
			IVariableBinding binding= declaration.resolveBinding();
			return binding == null ? declaration.getType().resolveBinding() : binding.getType();
		}
		if (node instanceof VariableDeclarationFragment fragment) {
			IVariableBinding binding= fragment.resolveBinding();
			return binding == null ? null : binding.getType();
		}
		return null;
	}

	private static boolean matchesTypeName(ITypeBinding binding, String expectedType) {
		if (binding == null || expectedType == null || expectedType.isBlank()) {
			return false;
		}
		ITypeBinding declaration= binding.getTypeDeclaration();
		if (declaration == null) {
			return false;
		}
		String qualifiedName= declaration.getQualifiedName();
		return expectedType.equals(qualifiedName) || expectedType.equals(declaration.getName());
	}

	private static String stripQuotes(String value) {
		String stripped= value == null ? "" : value.trim(); //$NON-NLS-1$
		if (stripped.length() >= 2 && stripped.startsWith("\"") && stripped.endsWith("\"")) { //$NON-NLS-1$ //$NON-NLS-2$
			return stripped.substring(1, stripped.length() - 1);
		}
		return stripped;
	}

	private record PlanNodeArguments(ASTNode node, String name, int offset) {
	}
}
