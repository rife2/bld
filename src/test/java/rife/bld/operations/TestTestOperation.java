/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class TestTestOperation {
    @Test
    void testProcessCommandListCollectsThePathsOfTheJavaOptions() {
        TestOperation<?, ?> operation = new TestOperation<>();
        operation.javaOptions(List.of("-Xmx1g", "--class-path", "extra.jar", "-p", "extra-modules"));
        operation.classpath(List.of("classes", "lib.jar"));
        operation.modulePath(List.of("modules"));
        operation.mainClass("com.example.Main");
        operation.testToolOptions(List.of("--details=none"));

        assertEquals(List.of("java", "-Xmx1g",
                "-cp", "classes" + File.pathSeparator + "lib.jar" + File.pathSeparator + "extra.jar",
                "-p", "modules" + File.pathSeparator + "extra-modules",
                "com.example.Main", "--details=none"),
            operation.executeConstructProcessCommandList());
    }
}
