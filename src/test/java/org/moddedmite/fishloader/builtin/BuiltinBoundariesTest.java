package org.moddedmite.fishloader.builtin;

import net.fabricmc.loader.api.metadata.ModEnvironment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Type;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** Supply class files that javac would prevent the projects from compiling together. */
class BuiltinBoundariesTest {
    private static final String ROOT = "org/moddedmite/fishloader/builtin/";
    private static final String EXPORT = ROOT + "provider/api/View";
    private static final String HIDDEN = ROOT + "provider/game/Hidden";
    private static final String ACCESSOR = ROOT + "provider/game/Accessor";
    private static final String LEGACY = "net/xiaoyu233/fml/Legacy";
    private static final String CALLER = ROOT + "consumer/game/Caller";
    private static final String INTERNAL = "net/xiaoyu233/fml/Internal";

    @TempDir Path root;
    private final MixinOwnership mixins = new MixinOwnership();

    private BuiltinBoundaries boundaries() {
        return new BuiltinBoundaries(root.resolve("shared"), root.resolve("mixin"), mixins);
    }

    private static BuiltinModule module(String name, Map<String, String> dependencies) {
        Map<String, BuiltinModule.ClassOwner> legacy = name.equals("provider")
                ? Map.of("net.xiaoyu233.fml.Legacy", BuiltinModule.ClassOwner.PARENT) : Map.of();
        return new BuiltinModule("fish-" + name, false, ModEnvironment.UNIVERSAL, Set.of(),
                BuiltinModule.Condition.ALWAYS, legacy, List.of(), dependencies, List.of(), Map.of());
    }

    private void write(String output, String name, Consumer<ClassWriter> body) throws IOException {
        var writer = new ClassWriter(0);
        writer.visit(V25, ACC_PUBLIC, name, null, "java/lang/Object", null);
        body.accept(writer);
        writer.visitEnd();
        Path file = root.resolve(output).resolve(name + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, writer.toByteArray());
    }

    private void provider(BuiltinBoundaries check) throws IOException {
        write("api", EXPORT, w -> {});
        write("main", HIDDEN, w -> {});
        write("main", LEGACY, w -> {});
        write("main", LEGACY + "$Nested", w -> {});
        write("main", ACCESSOR, w -> w.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false).visitEnd());
        Files.writeString(root.resolve("mixins.json"), """
                {"package":"org.moddedmite.fishloader.builtin.provider.game","mixins":["Accessor"]}
                """);
        mixins.verify("fish-provider", root.resolve("main"), root, List.of("mixins.json"));
        check.module(module("provider", Map.of()), root.resolve("main"), root.resolve("api"), Set.of());
    }

    private void consumer(BuiltinBoundaries check, boolean direct, Set<String> grants) throws IOException {
        check.module(module("consumer", direct ? Map.of("fish-provider", "*") : Map.of()),
                root.resolve("consumer"), root.resolve("consumer-api"), grants);
    }

    @Test
    void onlyDirectExportsCountAndStringsAreInert() throws IOException {
        write("consumer", CALLER, w -> {
            w.visitField(0, "view", "[L" + EXPORT + ";", null, null).visitEnd();
            w.visitField(ACC_STATIC | ACC_FINAL, "text", "Ljava/lang/String;", null, HIDDEN).visitEnd();
        });
        var check = boundaries();
        consumer(check, true, Set.of());
        provider(check);
        check.verify();

        var missing = boundaries();
        consumer(missing, false, Set.of());
        missing.module(module("provider", Map.of()), root.resolve("main"), root.resolve("api"), Set.of());
        assertTrue(assertThrows(IOException.class, missing::verify).getMessage().contains("missing direct dependency on fish-provider"));
    }

    @Test
    void catchesMixinAnnotationGenericAndBootstrapHandleReferences() throws IOException {
        var check = boundaries();
        provider(check);
        write("consumer", CALLER, w -> {
            var annotation = w.visitAnnotation("Lexample/Annotation;", false);
            annotation.visit("value", Type.getObjectType(ACCESSOR));
            annotation.visitEnd();
            w.visitField(0, "list", "Ljava/util/List;", "Ljava/util/List<L" + HIDDEN + ";>;", null).visitEnd();
            var method = w.visitMethod(ACC_STATIC, "callback", "()V", null, null);
            method.visitCode();
            method.visitInvokeDynamicInsn("run", "()Ljava/lang/Runnable;",
                    new Handle(H_INVOKESTATIC, "example/Factory", "bootstrap", "()Ljava/lang/invoke/CallSite;", false),
                    new Handle(H_INVOKESTATIC, LEGACY + "$Nested", "run", "()V", false));
            method.visitInsn(POP);
            method.visitInsn(RETURN);
            method.visitMaxs(1, 0);
            method.visitEnd();
        });
        consumer(check, true, Set.of());
        var error = assertThrows(IOException.class, check::verify).getMessage();
        assertTrue(error.contains("Accessor: cross-module Mixin"), error);
        assertTrue(error.contains("Hidden: private implementation"), error);
        assertTrue(error.contains("Legacy$Nested: private implementation"), error);
    }

    @Test
    void apiCannotLeakOtherExportsOrGameTypesViaSignatures() throws IOException {
        var check = boundaries();
        provider(check);
        write("consumer-api", ROOT + "consumer/api/Leak", w -> {
            w.visitField(0, "list", "Ljava/util/List;", "Ljava/util/List<L" + EXPORT + ";>;", null).visitEnd();
            w.visitMethod(ACC_ABSTRACT, "blocks", "()[Lnet/minecraft/Block;", null, null).visitEnd();
        });
        consumer(check, true, Set.of());
        var error = assertThrows(IOException.class, check::verify).getMessage();
        assertTrue(error.contains("View: API may reference only"), error);
        assertTrue(error.contains("net.minecraft.Block: API may reference only"), error);
    }

    @Test
    void rejectsMisplacedSpoofedAndDuplicateClasses() throws IOException {
        var check = boundaries();
        write("consumer", ROOT + "consumer/api/Fake", w -> {});
        write("consumer-api", CALLER, w -> {});
        write("consumer", CALLER, w -> {});
        Files.copy(root.resolve("consumer/" + CALLER + ".class"), root.resolve("consumer/Other.class"));
        consumer(check, false, Set.of());
        var error = assertThrows(IOException.class, check::verify).getMessage();
        assertTrue(error.contains("Fake in wrong package"), error);
        assertTrue(error.contains("Caller in wrong package"), error);
        assertTrue(error.contains("Other.class"), error);
        assertTrue(error.contains("duplicate class"), error);
    }

    @Test
    void verifiesLoaderMembersAndStaleGrants() throws IOException {
        var check = boundaries();
        write("parent", INTERNAL, w -> w.visitField(ACC_STATIC, "secret", "I", null, null).visitEnd());
        check.parent(root.resolve("parent"));
        write("consumer", CALLER, w -> {
            var method = w.visitMethod(ACC_STATIC, "read", "()I", null, null);
            method.visitCode();
            method.visitFieldInsn(GETSTATIC, INTERNAL, "secret", "I");
            method.visitInsn(IRETURN);
            method.visitMaxs(1, 0);
            method.visitEnd();
        });
        consumer(check, false, Set.of("net.xiaoyu233.fml.Internal#removed"));
        var error = assertThrows(IOException.class, check::verify).getMessage();
        assertTrue(error.contains("Internal#secret: ungranted member"), error);
        assertTrue(error.contains("stale grant net.xiaoyu233.fml.Internal#removed"), error);
    }
}
