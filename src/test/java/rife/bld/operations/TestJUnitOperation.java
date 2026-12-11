/*
 * Copyright 2001-2023 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import org.junit.jupiter.api.Test;
import rife.bld.Project;
import rife.bld.dependencies.Scope;
import rife.tools.FileUtils;
import rife.tools.StringUtils;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

public class TestJUnitOperation {
    @Test
    void testInstantiation() {
        var operation = new JUnitOperation();
        assertNotNull(operation.workDirectory());
        assertTrue(operation.workDirectory().exists());
        assertTrue(operation.workDirectory().isDirectory());
        assertTrue(operation.workDirectory().canWrite());
        assertTrue(operation.environment().isEmpty());
        assertEquals("java", operation.javaTool());
        assertTrue(operation.javaOptions().isEmpty());
        assertTrue(operation.classpath().isEmpty());
        assertNull(operation.mainClass());
        assertNull(operation.outputProcessor());
        assertNull(operation.errorProcessor());
        assertNull(operation.process());
    }

    @Test
    void testJavaOptionsLambda() {
        var op = new JUnitOperation().javaOptions(o -> o.initialHeapSize(1));

        assertEquals(1, op.javaOptions().size());
        assertTrue(op.javaOptions().contains("-Xms1m"));
    }

    @Test
    void testTestToolOptionsLambda() {
        var op = new JUnitOperation().testToolOptions(o -> o.scanClassPath());

        assertEquals(1, op.testToolOptions().size());
        assertTrue(op.testToolOptions().contains("--scan-classpath"));
    }

    @Test
    void testPopulation()
    throws Exception {
        var environment = Map.of("env1", "val1", "env2", "val2", "env3", "val3");
        var environment_full = Map.of("env1", "val1", "env2", "val2", "env3", "val3", "env4", "val4");
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var java_tool = "javatool";
            var test_java_option1 = "testJavaOption1";
            var test_java_option2 = "testJavaOption2";
            var test_classpath1 = "testClasspath1";
            var test_classpath2 = "testClasspath2";
            var test_tool_main_class = "testToolMainClass";
            var test_tool_option1 = "testToolOption1";
            var test_tool_option2 = "testToolOption2";
            Function<String, Boolean> test_output_consumer = (String) -> true;
            Function<String, Boolean> test_error_consumer = (String) -> true;

            var operation1 = new JUnitOperation();
            operation1
                .workDirectory(work_directory)
                .environment(environment)
                .environment("env4", "val4")
                .javaTool(java_tool)
                .javaOptions(List.of(test_java_option1, test_java_option2))
                .testToolOptions(List.of(test_tool_option1, test_tool_option2))
                .classpath(List.of(test_classpath1, test_classpath2))
                .mainClass(test_tool_main_class)
                .outputProcessor(test_output_consumer)
                .errorProcessor(test_error_consumer);

            assertEquals(work_directory, operation1.workDirectory());
            assertEquals(environment_full, operation1.environment());
            assertEquals(java_tool, operation1.javaTool());
            assertTrue(operation1.javaOptions().contains(test_java_option1));
            assertTrue(operation1.javaOptions().contains(test_java_option2));
            assertTrue(operation1.testToolOptions().contains(test_tool_option1));
            assertTrue(operation1.testToolOptions().contains(test_tool_option2));
            assertTrue(operation1.classpath().contains(test_classpath1));
            assertTrue(operation1.classpath().contains(test_classpath2));
            assertEquals(test_tool_main_class, operation1.mainClass());
            assertSame(test_output_consumer, operation1.outputProcessor());
            assertSame(test_error_consumer, operation1.errorProcessor());

            var operation2 = new JUnitOperation();
            operation2.workDirectory(work_directory);
            operation2.environment(environment);
            operation2.environment("env4", "val4");
            operation2.javaTool(java_tool);
            operation2.javaOptions().add(test_java_option1);
            operation2.javaOptions().add(test_java_option2);
            operation2.testToolOptions().add(test_tool_option1);
            operation2.testToolOptions().add(test_tool_option2);
            operation2.classpath().add(test_classpath1);
            operation2.classpath().add(test_classpath2);
            operation2.mainClass(test_tool_main_class);
            operation2.outputProcessor(test_output_consumer);
            operation2.errorProcessor(test_error_consumer);

            assertEquals(work_directory, operation2.workDirectory());
            assertEquals(environment_full, operation2.environment());
            assertEquals(java_tool, operation2.javaTool());
            assertTrue(operation2.javaOptions().contains(test_java_option1));
            assertTrue(operation2.javaOptions().contains(test_java_option2));
            assertTrue(operation2.testToolOptions().contains(test_tool_option1));
            assertTrue(operation2.testToolOptions().contains(test_tool_option2));
            assertTrue(operation2.classpath().contains(test_classpath1));
            assertTrue(operation2.classpath().contains(test_classpath2));
            assertEquals(test_tool_main_class, operation2.mainClass());
            assertSame(test_output_consumer, operation2.outputProcessor());
            assertSame(test_error_consumer, operation2.errorProcessor());

            var operation3 = new JUnitOperation();
            operation3
                .classpath(test_classpath1, test_classpath2)
                .testToolOptions(test_tool_option1, test_tool_option2);

            assertTrue(operation3.classpath().contains(test_classpath1));
            assertTrue(operation3.classpath().contains(test_classpath2));
            assertTrue(operation3.testToolOptions().contains(test_tool_option1));
            assertTrue(operation3.testToolOptions().contains(test_tool_option2));
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testProcessCommandListCollectsTheClasspathOfTheJavaOptions() {
        var operation = new JUnitOperation()
            .javaOptions(List.of("-Xmx1g", "-classpath", "extra.jar", "--module-path=modules"))
            .classpath(List.of("classes", "lib.jar"))
            .mainClass("com.example.Main")
            .testToolOptions("--details=none");

        // this operation passes no module path of its own, so an option that
        // sets one is left where it is
        assertEquals(List.of("java", "-Xmx1g", "--module-path=modules",
                "-cp", "classes" + File.pathSeparator + "lib.jar" + File.pathSeparator + "extra.jar",
                "com.example.Main", "execute", "--details=none"),
            operation.executeConstructProcessCommandList());
    }

    @Test
    void testProcessCommandListPassesNoModulePath() {
        // the console launcher runs the tests from the class path, so the test
        // module path that fromProject configures isn't passed on
        var operation = new JUnitOperation()
            .classpath(List.of("classes"))
            .modulePath(List.of("modules"))
            .mainClass("com.example.Main");

        assertEquals(List.of("java", "-cp", "classes", "com.example.Main", "execute"),
            operation.executeConstructProcessCommandList());
    }

    @Test
    void testProcessCommandListSniffsTheJUnitVersionOfTheJavaOptions() {
        // the console launcher of 1.9 and earlier takes no execute command, and
        // the jar that says which syntax it is can come in through the java
        // options just as well as through the classpath of the operation
        var operation = new JUnitOperation()
            .javaOptions(List.of("-cp", "lib/junit-platform-console-standalone-1.9.3.jar"))
            .classpath(List.of("classes"))
            .mainClass("com.example.Main");

        assertEquals(List.of("java",
                "-cp", "classes" + File.pathSeparator + "lib/junit-platform-console-standalone-1.9.3.jar",
                "com.example.Main"),
            operation.executeConstructProcessCommandList());
    }

    @Test
    void testExecute()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var source_file1 = new File(tmp, "Source1.java");
            var source_file2 = new File(tmp, "Source2.java");

            FileUtils.writeString("""
                public class Source1 {
                    public final String name_;
                    public Source1() {
                        name_ = System.getenv("execute_name") + System.getenv("execute_number");
                    }
                    
                    public static void main(String[] arguments)
                    throws Exception {
                        System.out.print(new Source1().name_);
                    }
                }
                """, source_file1);
            FileUtils.writeString("""
                public class Source2 {
                    public static void main(String[] arguments)
                    throws Exception {
                        System.out.print(new Source1().name_.equals("source1"));
                    }
                }
                """, source_file2);
            var build_main = new File(tmp, "buildMain");
            var build_test = new File(tmp, "buildTest");

            var compile_operation = new CompileOperation()
                .buildMainDirectory(build_main)
                .buildTestDirectory(build_test)
                .compileMainClasspath(List.of(build_main.getAbsolutePath()))
                .compileTestClasspath(List.of(build_main.getAbsolutePath(), build_test.getAbsolutePath()))
                .mainSourceFiles(List.of(source_file1))
                .testSourceFiles(List.of(source_file2));
            compile_operation.execute();
            assertTrue(compile_operation.diagnostics().isEmpty());

            var output = new StringBuilder();
            var test_operation = new JUnitOperation()
                .environment(Map.of("execute_name", "source"))
                .environment("execute_number", "1")
                .mainClass("Source2")
                .classpath(List.of(build_main.getAbsolutePath(), build_test.getAbsolutePath()))
                .outputProcessor(s -> {
                    output.append(s);
                    return true;
                });
            test_operation.execute();

            assertEquals("true", output.toString());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testFromProject()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var create_operation = new CreateAppOperation()
                .workDirectory(tmp)
                .packageName("com.example")
                .projectName("myapp")
                .downloadDependencies(true);
            create_operation.execute();

            new CompileOperation()
                .fromProject(create_operation.project()).execute();

            var check_result = new StringBuilder();
            new JUnitOperation()
                .fromProject(create_operation.project())
                .outputProcessor(s -> {
                    check_result.append(s).append(System.lineSeparator());
                    return true;
                })
                .execute();
            assertTrue(check_result.toString().contains(StringUtils.convertLineSeparator("""
                [         2 containers found      ]
                [         0 containers skipped    ]
                [         2 containers started    ]
                [         0 containers aborted    ]
                [         2 containers successful ]
                [         0 containers failed     ]
                [         1 tests found           ]
                [         0 tests skipped         ]
                [         1 tests started         ]
                [         0 tests aborted         ]
                [         1 tests successful      ]
                [         0 tests failed          ]
                """)));

        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testFromOldProject()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var create_operation = new CreateAppOperation() {
                @Override
                protected Project createProjectBlueprint() {
                    var project = super.createProjectBlueprint();
                    project.scope(Scope.test).clear();
                    project.scope(Scope.test)
                        .include(project.dependency("org.junit.jupiter", "junit-jupiter", project.version(5,9,3)))
                        .include(project.dependency("org.junit.platform", "junit-platform-console-standalone", project.version(1,9,3)));
                    return project;
                }
            }
                .workDirectory(tmp)
                .packageName("com.example")
                .projectName("myapp")
                .downloadDependencies(true);

            create_operation.execute();

            new CompileOperation()
                .fromProject(create_operation.project()).execute();

            var check_result = new StringBuilder();
            new JUnitOperation()
                .fromProject(create_operation.project())
                .outputProcessor(s -> {
                    check_result.append(s).append(System.lineSeparator());
                    return true;
                })
                .execute();
            assertTrue(check_result.toString().contains(StringUtils.convertLineSeparator("""
                [         2 containers found      ]
                [         0 containers skipped    ]
                [         2 containers started    ]
                [         0 containers aborted    ]
                [         2 containers successful ]
                [         0 containers failed     ]
                [         1 tests found           ]
                [         0 tests skipped         ]
                [         1 tests started         ]
                [         0 tests aborted         ]
                [         1 tests successful      ]
                [         0 tests failed          ]
                """)));

        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }
}
