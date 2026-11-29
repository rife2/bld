/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.instrument;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import rife.asm.ClassReader;
import rife.asm.ClassVisitor;
import rife.asm.ModuleVisitor;
import rife.asm.Opcodes;
import rife.tools.FileUtils;

import javax.tools.ToolProvider;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The module main class is added to a {@code module-info.class} of any class
 * file version, also one that is newer than the versions that can be read,
 * since a module info is compiled by the same JDK that builds the project.
 */
public class TestModuleMainClassAdapter {
    /**
     * A class file version that no JDK produces yet, which keeps the
     * unsupported version covered as the supported versions move up.
     */
    private static final int FUTURE_MAJOR_VERSION = 100;

    private static File tmp_;
    private static byte[] moduleInfo_;

    @BeforeAll
    static void compileModuleInfo()
    throws Exception {
        tmp_ = Files.createTempDirectory("modulemainclass").toFile();
        var source = new File(tmp_, "module-info.java");
        Files.writeString(source.toPath(), "module test.module { }");
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
            "-d", tmp_.getAbsolutePath(), source.getAbsolutePath()));
        moduleInfo_ = Files.readAllBytes(new File(tmp_, "module-info.class").toPath());
    }

    @AfterAll
    static void removeModuleInfo()
    throws Exception {
        FileUtils.deleteDirectory(tmp_);
    }

    @Test
    void testAddsTheMainClass() {
        var result = ModuleMainClassAdapter.addModuleMainClassToBytes(moduleInfo_, "com.example.Main");

        assertEquals("com/example/Main", mainClass(result));
        assertArrayEquals(versionBytes(moduleInfo_), versionBytes(result));
    }

    @Test
    void testAddsTheMainClassToAnUnsupportedClassFileVersion() {
        var future = atMajorVersion(moduleInfo_, FUTURE_MAJOR_VERSION);

        // the reason the adapter reads the bytes at a supported version, if
        // this ever stops throwing then the version above isn't a future one
        // anymore and the test below passes for the wrong reason
        var exception = assertThrows(IllegalArgumentException.class, () -> new ClassReader(future));
        assertEquals("Unsupported class file major version " + FUTURE_MAJOR_VERSION, exception.getMessage());

        var result = ModuleMainClassAdapter.addModuleMainClassToBytes(future, "com.example.Main");

        assertEquals("com/example/Main", mainClass(result));
        assertEquals(FUTURE_MAJOR_VERSION, majorVersion(result));
        assertArrayEquals(versionBytes(future), versionBytes(result));
    }

    @Test
    void testAddsTheMainClassToAPreviewClassFile() {
        // javac writes a minor version of 65535 when it compiles with
        // --enable-preview, which is what marks the class file as one
        var preview = atMinorVersion(moduleInfo_, 0xFFFF);

        var result = ModuleMainClassAdapter.addModuleMainClassToBytes(preview, "com.example.Main");

        assertEquals("com/example/Main", mainClass(result));
        assertArrayEquals(versionBytes(preview), versionBytes(result));
    }

    private static byte[] versionBytes(byte[] bytes) {
        return Arrays.copyOfRange(bytes, 4, 8);
    }

    private static byte[] atMinorVersion(byte[] bytes, int minor) {
        var result = bytes.clone();
        result[4] = (byte) (minor >> 8);
        result[5] = (byte) minor;
        return result;
    }

    private static int majorVersion(byte[] bytes) {
        return (bytes[6] & 0xFF) << 8 | bytes[7] & 0xFF;
    }

    private static byte[] atMajorVersion(byte[] bytes, int major) {
        var result = bytes.clone();
        result[6] = (byte) (major >> 8);
        result[7] = (byte) major;
        return result;
    }

    private static String mainClass(byte[] bytes) {
        var result = new String[1];
        new ClassReader(atMajorVersion(bytes, Opcodes.V17 & 0xFFFF)).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public ModuleVisitor visitModule(String name, int access, String version) {
                return new ModuleVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitMainClass(String mainClass) {
                        result[0] = mainClass;
                    }
                };
            }
        }, 0);
        return result[0];
    }
}
