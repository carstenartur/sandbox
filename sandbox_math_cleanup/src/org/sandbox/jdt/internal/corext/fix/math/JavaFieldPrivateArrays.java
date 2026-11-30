/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaFieldObserverEffects.check;
import static org.sandbox.jdt.internal.corext.fix.math.JavaGuardedFieldSource.key;
import java.util.HashSet;
import java.util.Set;
import org.eclipse.jdt.core.dom.*;

/** Closed Java source uses of a privately allocated primitive array, including transitively forwarded parameters.
 * This model covers ordinary language access. Invasive reflective, JNI or VM access to private storage
 * requires a different execution contract. */
final class JavaFieldPrivateArrays {
    private final JavaFieldObserverEffects audit;
    private final JavaGuardedFieldEffects effects;
    private final Set<String> done = new HashSet<>();
    private final Set<String> active = new HashSet<>();

    JavaFieldPrivateArrays(JavaFieldObserverEffects audit, JavaGuardedFieldEffects effects) {
        this.audit = audit;
        this.effects = effects;
    }

    void prove(IVariableBinding field) {
        check(Modifier.isPrivate(field.getModifiers()) && Modifier.isStatic(field.getModifiers()) && Modifier.isFinal(field.getModifiers())
            && JavaGuardedFieldEffects.primitiveArray(field.getType()), "public array storage");
        if (done.contains(key(field))) return;
        var declared = audit.definition(field.getVariableDeclaration(), VariableDeclarationFragment.class);
        check(declared.resolveBinding() != null && key(declared.resolveBinding()).equals(key(field))
            && declared.resolveBinding().getModifiers() == field.getModifiers(), "changed array declaration");
        // All nestmates that can name the private field are in the same compilation unit.
        progress(field);
        effects.requirePrivateAllocation(declared);
        checkUses(declared.getRoot(), field, declared.getName());
        finish(field);
    }

    private void parameter(MethodInvocation call, int index) {
        var method = call.resolveMethodBinding();
        check(method != null && !method.isRecovered() && !method.isVarargs() && Modifier.isStatic(method.getModifiers()), "array escapes to virtual call");
        if (!method.getDeclaringClass().isFromSource()) {
            check(index == 0 && method.getDeclaringClass().getQualifiedName().equals("java.lang.System")
                && method.getName().equals("arraycopy") && method.getParameterTypes().length == 5, "array escapes to external call");
            return;
        }
        audit.target(method);
        var decl = audit.definition(method.getMethodDeclaration(), MethodDeclaration.class);
        check(decl.getBody() != null && index >= 0 && index < decl.parameters().size(), "unresolved array parameter");
        var arg = (SingleVariableDeclaration)decl.parameters().get(index);
        var binding = arg.resolveBinding();
        check(binding != null && !binding.isRecovered() && JavaGuardedFieldEffects.primitiveArray(binding.getType()), "untyped array parameter");
        if (done.contains(key(binding))) return;
        progress(binding);
        checkUses(decl.getBody(), binding, arg.getName());
        finish(binding);
    }

    private void progress(IVariableBinding binding) {
        check(active.size() < 32 && done.size() < 256 && active.add(key(binding)), "recursive array alias");
    }
    private void finish(IVariableBinding binding) {
        active.remove(key(binding));
        done.add(key(binding));
    }

    private void checkUses(ASTNode root, IVariableBinding ref, SimpleName declaration) {
        root.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { audit.site.work.charge(1); }
            @Override public boolean visit(MethodDeclaration method) {
                check(!Modifier.isNative(method.getModifiers()), "native code in array owner");
                return true;
            }
            @Override public boolean visit(SimpleName name) {
                if (name == declaration || !name.getIdentifier().equals(ref.getName())) return true;
                IBinding found = name.resolveBinding();
                check(found != null && !found.isRecovered(), "unresolved possible array alias");
                if (!(found instanceof IVariableBinding v) || !key(ref).equals(key(v.getVariableDeclaration()))) return true;
                Expression use = name;
                if (use.getParent() instanceof QualifiedName q && q.getName() == use) use = q;
                if (use.getParent() instanceof FieldAccess f && f.getName() == use) use = f;
                while (use.getParent() instanceof ParenthesizedExpression p) use = p;
                ASTNode parent = use.getParent();
                if (parent instanceof ArrayAccess a && a.getArray() == use) {
                    check(!JavaFieldObserverEffects.writes(a), "write through constant array");
                } else if (parent instanceof QualifiedName q && q.getQualifier() == use && q.getName().getIdentifier().equals("length")) {
                    // Reading the immutable array length cannot expose its identity.
                } else if (parent instanceof MethodInvocation call && call.arguments().contains(use)) {
                    parameter(call, call.arguments().indexOf(use));
                } else {
                    check(false, "constant array alias escapes");
                }
                return true;
            }
        });
    }
}
