/*
 * Copyright 2001-2024 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.instrument;

import rife.asm.*;

/**
 * This utility class will modify a Java module {@code module-info.class} to add
 * a module main class to its attributes.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 2.1
 */
public class ModuleMainClassAdapter extends ClassVisitor implements Opcodes {
    private final String mainClass_;
    private final int version_;

    /**
     * Performs the actual modification of the module info class's bytecode.
     * <p>
     * The class file version of the module info is preserved, also when it's
     * newer than the class file versions that are supported for reading.
     *
     * @param origBytes the bytes of the module class that should be modified
     * @param mainClass the main class of the module
     * @return the modified bytes
     * @since 2.1
     */
    public static byte[] addModuleMainClassToBytes(byte[] origBytes, String mainClass) {
        var cw = new ClassWriter(0);
        // reading refuses a class file that is newer than the supported
        // versions, and the version is only read to perform that check, so
        // the bytes are read at a supported version and the module info is
        // written out again at the version it already had
        new ClassReader(atSupportedVersion(origBytes)).accept(new ModuleMainClassAdapter(mainClass, version(origBytes), cw), 0);
        return cw.toByteArray();
    }

    private ModuleMainClassAdapter(String mainClass, int version, ClassVisitor writer) {
        super(ASM9, writer);
        mainClass_ = mainClass.replace('.', '/');
        version_ = version;
    }

    /**
     * Returns the minor and major class file version of a class, in the
     * single value that the visitors use.
     */
    private static int version(byte[] bytes) {
        return (bytes[4] & 0xFF) << 24 | (bytes[5] & 0xFF) << 16 | (bytes[6] & 0xFF) << 8 | bytes[7] & 0xFF;
    }

    private static byte[] atSupportedVersion(byte[] bytes) {
        var result = bytes.clone();
        result[4] = 0;
        result[5] = 0;
        result[6] = (byte) ((V17 & 0xFFFF) >> 8);
        result[7] = (byte) (V17 & 0xFFFF);
        return result;
    }

    @Override
    public void visit(int loweredVersion, int access, String name, String signature, String superName, String[] interfaces) {
        super.visit(version_, access, name, signature, superName, interfaces);
    }

    @Override
    public ModuleVisitor visitModule(String name, int access, String version) {
        var module_visitor = super.visitModule(name, access, version);
        module_visitor.visitMainClass(mainClass_);
        return module_visitor;
    }
}
