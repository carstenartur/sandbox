// SPDX-License-Identifier: EPL-2.0
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.util.List;
import java.util.TreeSet;

import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.runner.RunWith;
import org.junit.runners.BlockJUnit4ClassRunner;
import org.junit.runners.model.FrameworkMethod;
import org.junit.runners.model.InitializationError;
import org.sandbox.junit.jupiter.IgnoreInheritedTests;

public class DiscoveryDemo {
    // A small local runner models one policy. No upstream JDT binaries are needed.
    public static class DeclaredOnly extends BlockJUnit4ClassRunner {
        public DeclaredOnly(Class<?> type) throws InitializationError {
            super(type);
        }

        @Override
        protected List<FrameworkMethod> computeTestMethods() {
            return super.computeTestMethods().stream()
                    .filter(method -> method.getDeclaringClass() == getTestClass().getJavaClass()).toList();
        }
    }

    public static class Legacy {
        public abstract static class Base {
            @org.junit.Test public void inheritedCase() {}
        }
        @RunWith(DeclaredOnly.class)
        public static class Leaf extends Base {
            @org.junit.Test public void own() {}
        }
        public static class Sibling extends Base {
            @org.junit.Test public void sibling() {}
        }
    }

    public static class Converted {
        public abstract static class Base {
            @org.junit.jupiter.api.Test public void inheritedCase() {}
        }
        public static class NaiveLeaf extends Base {
            @org.junit.jupiter.api.Test public void own() {}
        }
        @IgnoreInheritedTests
        public static class Leaf extends Base {
            @org.junit.jupiter.api.Test public void own() {}
        }
        public static class Sibling extends Base {
            @org.junit.jupiter.api.Test public void sibling() {}
        }
    }

    public static void main(String[] args) {
        var baseline = run("JUnit 4", Legacy.Leaf.class, Legacy.Sibling.class);
        var naive = run("Jupiter alone", Converted.NaiveLeaf.class, Converted.Sibling.class);
        var preserved = run("Jupiter with policy", Converted.Leaf.class, Converted.Sibling.class);
        var expected = new TreeSet<>(List.of("Leaf#own", "Sibling#inheritedCase", "Sibling#sibling"));
        if (!baseline.equals(expected) || !preserved.equals(expected)
                || !naive.remove("Leaf#inheritedCase") || !naive.equals(expected)) {
            throw new AssertionError("Unexpected discovery. Check the Platform filter and engine versions.");
        }
    }

    private static TreeSet<String> run(String title, Class<?> leaf, Class<?> sibling) {
        var tests = new TreeSet<String>();
        var summary = new org.junit.platform.launcher.listeners.SummaryGeneratingListener();
        var request = LauncherDiscoveryRequestBuilder.request().selectors(selectClass(leaf), selectClass(sibling)).build();
        LauncherFactory.create().execute(request, summary, new TestExecutionListener() {
            @Override
            public synchronized void executionFinished(TestIdentifier id, TestExecutionResult result) {
                if (id.isTest() && id.getSource().orElse(null) instanceof MethodSource method) {
                    String owner = method.getClassName().equals(leaf.getName()) ? "Leaf" : "Sibling";
                    tests.add(owner + "#" + method.getMethodName());
                }
            }
        });
        var totals = summary.getSummary();
        if (totals.getTotalFailureCount() != 0 || totals.getTestsFoundCount() != tests.size()
                || totals.getTestsSucceededCount() != tests.size()) {
            throw new AssertionError(title + " " + totals.getFailures());
        }
        System.out.println(title + " (" + tests.size() + " passed) " + tests);
        return tests;
    }
}
