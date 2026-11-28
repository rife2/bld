/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

public class TestPropertiesEncoding {
    @Test
    void testLocalPropertiesAreReadAsUtf8(@TempDir Path tempDir)
    throws Exception {
        Files.writeString(tempDir.resolve("local.properties"),
            "bld.test.greeting=café\n", StandardCharsets.UTF_8);

        assertEquals("café", readInChildJvm("local", tempDir, "bld.test.greeting"));
    }

    @Test
    void testWrapperPropertiesAreReadAsUtf8(@TempDir Path tempDir)
    throws Exception {
        var lib_bld = Files.createDirectories(tempDir.resolve("lib").resolve("bld"));
        Files.writeString(lib_bld.resolve("bld-wrapper.properties"),
            "bld.test.greeting=café\n", StandardCharsets.UTF_8);

        assertEquals("café", readInChildJvm("wrapper", tempDir, "bld.test.greeting"));
    }

    /**
     * Reads one property back out of a child JVM whose default charset is
     * not the one the file was written with, which is the only place the
     * charset of a reader shows up.
     */
    private static String readInChildJvm(String reader, Path directory, String name)
    throws Exception {
        var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var builder = new ProcessBuilder(java, "-Dfile.encoding=ISO-8859-1",
            "-cp", System.getProperty("java.class.path"),
            PropertiesEncodingPrinter.class.getName(), reader, directory.toString(), name);
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        var process = builder.start();
        var output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(30, TimeUnit.SECONDS));
        assertEquals(0, process.exitValue(), output);
        return output;
    }
}
