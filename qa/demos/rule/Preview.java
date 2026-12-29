/* SPDX-License-Identifier: EPL-2.0 */
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.sandbox.jdt.triggerpattern.api.BatchTransformationProcessor;
import org.sandbox.jdt.triggerpattern.internal.ChangeVariableGeneralizer;
import org.sandbox.jdt.triggerpattern.internal.GuardRegistry;
import org.sandbox.jdt.triggerpattern.internal.HintFileParser;
import org.sandbox.jdt.triggerpattern.internal.RuleAuthoringDocument;
import org.sandbox.jdt.triggerpattern.internal.RuleAuthoringDocument.ChangeExample;

public class Preview {
    public static void main(String[] args) throws Exception {
        var edit = new ChangeExample("text.getBytes(\"UTF-8\")",
                "text.getBytes(java.nio.charset.StandardCharsets.UTF_8)");
        var example = ChangeVariableGeneralizer.generalize(edit, Set.of("text"));
        var rule = RuleAuthoringDocument.fromChange(example.before(), example.after(),
                "$text instanceof java.lang.String && sourceVersionGE(7)");
        if (!rule.content().equals(Files.readString(Path.of("utf8.sandbox-hint")).replace("\r\n", "\n")))
            throw new AssertionError("Unexpected rule");
        GuardRegistry.getInstance();
        var processor = new BatchTransformationProcessor(new HintFileParser().parse(rule.content()));
        var options = JavaCore.getOptions();
        JavaCore.setComplianceOptions(JavaCore.VERSION_25, options);
        for (String file : List.of("Export.java", "Label.java", "Other.java")) {
            var parser = ASTParser.newParser(AST.getJLSLatest());
            parser.setEnvironment(null, null, null, true);
            parser.setUnitName(file);
            parser.setCompilerOptions(options);
            parser.setResolveBindings(true);
            parser.setSource(Files.readString(Path.of("src", file)).toCharArray());
            var tree = (CompilationUnit) parser.createAST(null);
            for (var problem : tree.getProblems())
                if (problem.isError()) throw new AssertionError(problem);
            var changes = processor.process(tree, options).stream()
                    .filter(result -> result.hasReplacement()).map(result -> result.replacement()).toList();
            System.out.println(file + " " + changes);
            if (changes.size() != (file.equals("Other.java") ? 0 : 1)) throw new AssertionError(file);
        }
    }
}
