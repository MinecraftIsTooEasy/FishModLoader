package org.moddedmite.fishloader.checker;

import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.Plugin;
import com.sun.source.util.TaskEvent;
import com.sun.source.util.TaskListener;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;

import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Check attributed symbols before javac folds constants or lowers method references. */
public final class BuiltinAccess implements Plugin {
    @Override
    public String getName() {
        return "FishAccess";
    }

    @Override
    public void init(JavacTask task, String... args) {
        String module = args[0];
        var grants = new HashMap<String, Set<String>>();
        for (int i = 1; i < args.length; i++) {
            String[] parts = args[i].split("#", 2);
            grants.computeIfAbsent(parts[0], key -> new HashSet<>()).add(parts[1]);
        }
        var trees = Trees.instance(task);
        task.addTaskListener(new TaskListener() {
            @Override
            public void finished(TaskEvent event) {
                if (event.getKind() != TaskEvent.Kind.ANALYZE) return;
                var path = trees.getPath(event.getTypeElement());
                if (path != null) new Check(module, grants, trees, task.getTypes()).scan(path, null);
            }
        });
    }

    private static final class Check extends TreePathScanner<Void, Void> {
        private final String module;
        private final Map<String, Set<String>> grants;
        private final Trees trees;
        private final Types types;

        Check(String module, Map<String, Set<String>> grants, Trees trees, Types types) {
            this.module = module;
            this.grants = grants;
            this.trees = trees;
            this.types = types;
        }

        private void check(Tree tree) {
            Element symbol = trees.getElement(getCurrentPath());
            if (symbol == null) return; // javac reports unresolved symbols itself
            boolean type = symbol instanceof TypeElement;
            Element owner = type ? symbol : symbol.getEnclosingElement();
            if (!(owner instanceof TypeElement declaring)) return;
            String name = declaring.getQualifiedName().toString();
            var allowed = grants.get(name);
            if (allowed == null) return;

            // A '-' entry is needed to resolve a superclass or signature only.
            if (type && !allowed.contains("-")) return;
            String member = symbol.getSimpleName().toString();
            if (symbol instanceof ExecutableElement method) {
                member += method.getParameters().stream()
                        .map(p -> types.erasure(p.asType()).toString()).collect(Collectors.joining(",", "(", ")"));
            }
            if (!type && allowed.contains(member)) return;
            String target = type ? name : name + "#" + member;
            trees.printMessage(Diagnostic.Kind.ERROR, module + " cannot access " + target
                    + " (gradle/builtin-access.gradle)", tree, getCurrentPath().getCompilationUnit());
        }

        @Override public Void visitIdentifier(IdentifierTree tree, Void unused) {
            check(tree);
            return super.visitIdentifier(tree, unused);
        }

        @Override public Void visitMemberSelect(MemberSelectTree tree, Void unused) {
            check(tree);
            return super.visitMemberSelect(tree, unused);
        }

        @Override public Void visitMemberReference(MemberReferenceTree tree, Void unused) {
            check(tree);
            return super.visitMemberReference(tree, unused);
        }

        @Override public Void visitNewClass(NewClassTree tree, Void unused) {
            check(tree);
            return super.visitNewClass(tree, unused);
        }
    }
}
