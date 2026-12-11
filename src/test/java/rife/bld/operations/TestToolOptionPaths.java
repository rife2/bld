/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class TestToolOptionPaths {
    static final String SEP = File.pathSeparator;

    @Test
    void testCollectsTheProvidedPathWhenTheOptionsSetNone() {
        var options = new ArrayList<>(List.of("-nowarn", "-g"));

        assertEquals("one" + SEP + "two", ToolOptionPaths.collectClassPath(options, List.of("one", "two")));
        assertEquals(List.of("-nowarn", "-g"), options);
    }

    @Test
    void testCollectsNothingWithoutAPathAnywhere() {
        var options = new ArrayList<>(List.of("-nowarn"));

        assertEquals("", ToolOptionPaths.collectClassPath(options, List.of()));
        assertEquals("", ToolOptionPaths.collectModulePath(options, List.of()));
        assertEquals(List.of("-nowarn"), options);
    }

    @Test
    void testCollectsEveryClassPathSpelling() {
        var options = new ArrayList<>(List.of(
            "-cp", "one",
            "-classpath", "two",
            "--class-path", "three",
            "--class-path=four"));

        assertEquals("base" + SEP + "one" + SEP + "two" + SEP + "three" + SEP + "four",
            ToolOptionPaths.collectClassPath(options, List.of("base")));
        assertTrue(options.isEmpty(), options.toString());
    }

    @Test
    void testCollectsEveryModulePathSpelling() {
        var options = new ArrayList<>(List.of(
            "-p", "one",
            "--module-path", "two",
            "--module-path=three"));

        assertEquals("base" + SEP + "one" + SEP + "two" + SEP + "three",
            ToolOptionPaths.collectModulePath(options, List.of("base")));
        assertTrue(options.isEmpty(), options.toString());
    }

    @Test
    void testCollectsThePathsInTheOrderTheyOccur() {
        // a tool reads its options from the first to the last, and the first
        // entry of a class path that holds a class is the one it takes
        var options = new ArrayList<>(List.of("--class-path=one", "-cp", "two", "-classpath", "three"));

        assertEquals("base" + SEP + "one" + SEP + "two" + SEP + "three",
            ToolOptionPaths.collectClassPath(options, List.of("base")));
        assertTrue(options.isEmpty(), options.toString());

        var modules = new ArrayList<>(List.of("--module-path=one", "-p", "two"));

        assertEquals("one" + SEP + "two", ToolOptionPaths.collectModulePath(modules, List.of()));
        assertTrue(modules.isEmpty(), modules.toString());
    }

    @Test
    void testCollectsEveryOccurrenceOfAnOption() {
        var options = new ArrayList<>(List.of("-cp", "one", "-cp", "two", "-cp", "three"));

        assertEquals("one" + SEP + "two" + SEP + "three", ToolOptionPaths.collectClassPath(options, List.of()));
        assertTrue(options.isEmpty(), options.toString());
    }

    @Test
    void testLeavesTheShapesThatAToolDoesntTake() {
        // a tool only takes a path behind an equals sign for its long options,
        // and --classpath isn't an option of any of them
        var shapes = List.of("-cp=one", "-classpath=two", "-p=three", "--classpath", "four", "--classpath=five");
        var options = new ArrayList<>(shapes);

        assertEquals("base", ToolOptionPaths.collectClassPath(options, List.of("base")));
        assertEquals("base", ToolOptionPaths.collectModulePath(options, List.of("base")));
        assertEquals(shapes, options);
    }

    @Test
    void testLeavesAnOptionWithoutAPathBehindIt() {
        var options = new ArrayList<>(List.of("-nowarn", "-cp"));

        assertEquals("", ToolOptionPaths.collectClassPath(options, List.of()));
        assertEquals(List.of("-nowarn", "-cp"), options);
    }

    @Test
    void testLeavesTheOptionsThatOnlyStartTheSame() {
        var others = List.of("--processor-module-path", "one", "--upgrade-module-path=two");
        var options = new ArrayList<>(others);

        assertEquals("", ToolOptionPaths.collectModulePath(options, List.of()));
        assertEquals(others, options);
    }

    @Test
    void testKeepsTheOtherOptionsInTheirOrder() {
        var options = new ArrayList<>(List.of(
            "-nowarn", "-cp", "one", "-g", "--class-path=two", "-Xlint:all", "-p", "three"));

        assertEquals("one" + SEP + "two", ToolOptionPaths.collectClassPath(options, List.of()));
        assertEquals("three", ToolOptionPaths.collectModulePath(options, List.of()));
        assertEquals(List.of("-nowarn", "-g", "-Xlint:all"), options);
    }

    @Test
    void testLeavesOutThePathsThatAreEmpty() {
        var options = new ArrayList<>(List.of("--class-path=", "-cp", ""));

        assertEquals("one", ToolOptionPaths.collectClassPath(options, Arrays.asList("", "one", null)));
        assertTrue(options.isEmpty(), options.toString());
    }

    @Test
    void testToleratesAnOptionThatIsntThere() {
        var options = new ArrayList<>(Arrays.asList(null, "-cp", "one", null));

        assertEquals("one", ToolOptionPaths.collectClassPath(options, List.of()));
        assertEquals(Arrays.asList(null, null), options);
    }

    @Test
    void testToleratesAPathThatIsntThere() {
        // a path option without a path behind it sets none, and the options
        // behind it are still collected
        var options = new ArrayList<>(Arrays.asList("-cp", null, "-cp", "one"));

        assertEquals("one", ToolOptionPaths.collectClassPath(options, List.of()));
        assertTrue(options.isEmpty(), options.toString());
    }
}
