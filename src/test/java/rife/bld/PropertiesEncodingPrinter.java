/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld;

import rife.bld.wrapper.Wrapper;

import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * Prints a property that bld read from a properties file on disk, as UTF-8
 * bytes, so that a test can run it in a JVM whose default charset is a
 * different one.
 */
public class PropertiesEncodingPrinter {
    public static void main(String[] arguments)
    throws Exception {
        var directory = new File(arguments[1]);
        var value = switch (arguments[0]) {
            case "local" -> BuildExecutor.setupProperties(directory).getValueString(arguments[2]);
            case "wrapper" -> {
                var wrapper = new Wrapper();
                wrapper.currentDir(directory);
                wrapper.initWrapperProperties(BldVersion.getVersion());
                yield wrapper.wrapperProperties().getProperty(arguments[2]);
            }
            default -> throw new IllegalArgumentException(arguments[0]);
        };
        System.out.write(value.getBytes(StandardCharsets.UTF_8));
        System.out.flush();
    }
}
