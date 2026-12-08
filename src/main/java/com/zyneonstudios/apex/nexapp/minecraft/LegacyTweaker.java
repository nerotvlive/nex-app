package com.zyneonstudios.apex.nexapp.minecraft;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipFile;

import static java.lang.constant.ConstantDescs.*;
import java.util.zip.ZipEntry;
import java.io.InputStream;

/**
 * Generates a tiny Java 8 compatible VanillaTweaker subclass for early game directory initialization.
 * The original LaunchWrapper and game jars remain unchanged.
 */
final class LegacyTweaker {

    /** Name of the generated subclass, loaded by LaunchWrapper before the game starts. */
    static final String NAME = "com.zyneonstudios.apex.nexapp.legacy.EarlyDirectoryTweaker";

    /** Vanilla LaunchWrapper tweaker that assigns its directory too late. */
    private static final ClassDesc VANILLA_TWEAKER = ClassDesc.of("net.minecraft.launchwrapper.VanillaTweaker");

    /** LaunchWrapper class loader type. */
    private static final ClassDesc LOADER = ClassDesc.of("net.minecraft.launchwrapper.LaunchClassLoader");

    /** Minecraft's legacy client entry point. */
    private static final String CLIENT = "net.minecraft.client.Minecraft";

    /** Java reflection field type. */
    private static final ClassDesc FIELD = ClassDesc.of("java.lang.reflect.Field");

    /** Java file type used by the vanilla game directory field. */
    private static final ClassDesc FILE = ClassDesc.of("java.io.File");

    /** Utility class. */
    private LegacyTweaker() {}

    /**
     * Checks whether this version uses the vanilla pre-1.6 LaunchWrapper path.
     * Special alpha, indev and modded tweakers keep their original behavior.
     *
     * @param version the resolved version
     * @param options user launch options
     * @return whether the early vanilla tweaker should be used
     */
    static boolean applies(ResolvedVersion version, LaunchOptions options) {
        String arguments = version.minecraftArguments();
        return "net.minecraft.launchwrapper.Launch".equals(version.mainClass())
                && "pre-1.6".equals(version.assetsId())
                && (arguments == null || !arguments.contains("--tweakClass"))
                && !options.gameArguments().contains("--tweakClass");
    }

    /**
     * Reads the unique static File field from the original game class and writes a Java 8 classpath helper.
     *
     * @param paths shared Minecraft paths
     * @param version the resolved game version
     * @return classpath directory containing the generated subclass
     * @throws IOException if the helper cannot be prepared
     */
    static Path prepare(MinecraftPaths paths, ResolvedVersion version) throws IOException {
        String field;
        try (ZipFile zip = new ZipFile(paths.versionJar(version.jarId()).toFile())) {
            ZipEntry entry = zip.getEntry(CLIENT.replace('.', '/') + ".class");
            if (entry == null) throw new GameInstallException("Legacy Minecraft client class is missing");
            try (InputStream input = zip.getInputStream(entry)) {
                List<String> candidates = ClassFile.of().parse(input.readAllBytes()).fields().stream()
                        .filter(model -> model.flags().has(AccessFlag.STATIC) && model.fieldTypeSymbol().equals(FILE))
                        .map(model -> model.fieldName().stringValue()).toList();
                if (candidates.size() != 1) throw new GameInstallException("Cannot identify the legacy game directory field");
                field = candidates.getFirst();
            }
        }
        Path directory = paths.versionDirectory(version.id()).resolve("nex-legacy-tweaker");
        Path target = directory.resolve(NAME.replace('.', '/') + ".class");
        byte[] bytes = generate(field);
        if (!Files.isRegularFile(target) || !Arrays.equals(Files.readAllBytes(target), bytes)) {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
        }
        return directory;
    }

    /**
     * Builds a subclass that calls the original transformer registration and sets the static directory
     * on the initialized client class before LaunchWrapper calls the game's main method.
     *
     * @param field the obfuscated static File field
     * @return Java 8 class bytes
     */
    private static byte[] generate(String field) {
        MethodTypeDesc inject = MethodTypeDesc.of(CD_void, LOADER);
        return ClassFile.of().build(ClassDesc.of(NAME), builder -> builder
                .withVersion(52, 0)
                .withFlags(AccessFlag.PUBLIC, AccessFlag.SUPER)
                .withSuperclass(VANILLA_TWEAKER)
                .withMethodBody("<init>", MTD_void, ClassFile.ACC_PUBLIC, code -> code
                        .aload(0)
                        .invokespecial(VANILLA_TWEAKER, "<init>", MTD_void)
                        .return_())
                .withMethodBody("injectIntoClassLoader", inject, ClassFile.ACC_PUBLIC, code -> code
                        .aload(0).aload(1)
                        .invokespecial(VANILLA_TWEAKER, "injectIntoClassLoader", inject)
                        .ldc(CLIENT).iconst_1().aload(1)
                        .invokestatic(CD_Class, "forName", MethodTypeDesc.of(CD_Class, CD_String, CD_boolean, ClassDesc.of("java.lang.ClassLoader")))
                        .ldc(field)
                        .invokevirtual(CD_Class, "getDeclaredField", MethodTypeDesc.of(FIELD, CD_String))
                        .astore(2)
                        .aload(2).iconst_1()
                        .invokevirtual(FIELD, "setAccessible", MethodTypeDesc.of(CD_void, CD_boolean))
                        .aload(2).aconst_null()
                        .getstatic(VANILLA_TWEAKER, "gameDir", FILE)
                        .invokevirtual(FIELD, "set", MethodTypeDesc.of(CD_void, CD_Object, CD_Object))
                        .return_()));
    }
}
