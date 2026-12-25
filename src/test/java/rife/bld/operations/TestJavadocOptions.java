/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class TestJavadocOptions {
    @Test
    void testContainsRelease() {
        assertFalse(new JavadocOptions().containsRelease());
        assertTrue(new JavadocOptions().release(17).containsRelease());
    }

    @Test
    void testPackageLists() {
        assertEquals(List.of("-exclude", "one:two"), new JavadocOptions().excludePackages("one", "two"));
        assertEquals(List.of("-exclude", "one:two"), new JavadocOptions().excludePackages(List.of("one", "two")));
        assertEquals(List.of("-subpackages", "one:two"), new JavadocOptions().subPackages("one", "two"));
        assertEquals(List.of("-subpackages", "one:two"), new JavadocOptions().subPackages(List.of("one", "two")));
        assertEquals(List.of("-group", "Heading", "one*:two"), new JavadocOptions().group("Heading", "one*", "two"));
        assertEquals(List.of("-group", "Heading", "one*:two"), new JavadocOptions().group("Heading", List.of("one*", "two")));
    }

    @Test
    void testSourcePath() {
        var file1 = new File("one").getAbsoluteFile();
        var file2 = new File("two").getAbsoluteFile();
        var expected = List.of("-sourcepath", file1.getPath() + File.pathSeparator + file2.getPath());

        assertEquals(expected, new JavadocOptions().sourcePath(file1, file2));
        assertEquals(expected, new JavadocOptions().sourcePath(List.of(file1, file2)));
        assertEquals(expected, new JavadocOptions().sourcePath(file1.toPath(), file2.toPath()));
        assertEquals(expected, new JavadocOptions().sourcePathPaths(List.of(file1.toPath(), file2.toPath())));
        assertEquals(expected, new JavadocOptions().sourcePath(file1.getPath(), file2.getPath()));
        assertEquals(expected, new JavadocOptions().sourcePathStrings(List.of(file1.getPath(), file2.getPath())));
        assertEquals(expected, new JavadocOptions().sourcePath(new File("one"), new File("two")));
        assertEquals(expected, new JavadocOptions().sourcePath(Path.of("one"), Path.of("two")));
    }

    @Test
    void testEncodings() {
        // javadoc uses either one as the default for the other, generated
        // pages don't show that one of them is missing
        assertEquals(List.of("-charset", "UTF-8"), new JavadocOptions().charset("UTF-8"));
        assertEquals(List.of("-docencoding", "UTF-8"), new JavadocOptions().docEncoding("UTF-8"));
    }

    @Test
    void testExtDirs() {
        var file1 = new File("one").getAbsoluteFile();
        var file2 = new File("two").getAbsoluteFile();
        var expected = List.of("-extdirs", file1.getPath() + File.pathSeparator + file2.getPath());

        assertEquals(expected, new JavadocOptions().extDirs(file1, file2));
        assertEquals(expected, new JavadocOptions().extDirs(List.of(file1, file2)));
        assertEquals(expected, new JavadocOptions().extDirs(file1.toPath(), file2.toPath()));
        assertEquals(expected, new JavadocOptions().extDirsPaths(List.of(file1.toPath(), file2.toPath())));
        assertEquals(expected, new JavadocOptions().extDirs(file1.getPath(), file2.getPath()));
        assertEquals(expected, new JavadocOptions().extDirsStrings(List.of(file1.getPath(), file2.getPath())));
    }

    @Test
    void testLimits() {
        assertEquals(List.of("-Xmaxerrs", "5"), new JavadocOptions().maxErrors(5));
        assertEquals(List.of("-Xmaxwarns", "6"), new JavadocOptions().maxWarnings(6));
    }
}
