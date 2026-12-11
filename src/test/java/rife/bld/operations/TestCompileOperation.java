/*
 * Copyright 2001-2023 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import rife.bld.operations.exceptions.ExitStatusException;
import rife.tools.FileUtils;

import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class TestCompileOperation {
    @Test
    void testCompileOptionsLambda() {
        var op = new CompileOperation().compileOptions(o -> o.encoding("UTF-8"));

        assertEquals(2, op.compileOptions().size());
        assertTrue(op.compileOptions().contains("-encoding"));
        assertTrue(op.compileOptions().contains("UTF-8"));
    }

    @Test
    void testInstantiation() {
        var operation = new CompileOperation();
        assertNull(operation.buildMainDirectory());
        assertNull(operation.buildTestDirectory());
        assertTrue(operation.compileMainClasspath().isEmpty());
        assertTrue(operation.compileTestClasspath().isEmpty());
        assertTrue(operation.mainSourceFiles().isEmpty());
        assertTrue(operation.testSourceFiles().isEmpty());
        assertTrue(operation.testSourceDirectories().isEmpty());
        assertTrue(operation.testSourceDirectories().isEmpty());
        assertTrue(operation.compileOptions().isEmpty());
        assertTrue(operation.diagnostics().isEmpty());
    }

    @Test
    void testPopulation() {
        var build_main_directory = new File("buildMainDirectory");
        var build_test_directory = new File("buildTestDirectory");
        var compile_main_classpath1 = "compileMainClasspath1";
        var compile_main_classpath2 = "compileMainClasspath2";
        var compile_test_classpath1 = "compileTestClasspath1";
        var compile_test_classpath2 = "compileTestClasspath2";
        var main_source_file1 = new File("mainSourceFile1");
        var main_source_file2 = new File("mainSourceFile2");
        var test_source_file1 = new File("testSourceFile1");
        var test_source_file2 = new File("testSourceFile2");
        var main_source_directory1 = new File("mainSourceDirectory1");
        var main_source_directory2 = new File("mainSourceDirectory2");
        var test_source_directory1 = new File("testSourceDirectory1");
        var test_source_directory2 = new File("testSourceDirectory2");
        var compile_option1 = "compileOption1";
        var compile_option2 = "compileOption2";

        var operation1 = new CompileOperation()
            .buildMainDirectory(build_main_directory)
            .buildTestDirectory(build_test_directory)
            .compileMainClasspath(List.of(compile_main_classpath1, compile_main_classpath2))
            .compileTestClasspath(List.of(compile_test_classpath1, compile_test_classpath2))
            .mainSourceFiles(List.of(main_source_file1, main_source_file2))
            .testSourceFiles(List.of(test_source_file1, test_source_file2))
            .mainSourceDirectories(List.of(main_source_directory1, main_source_directory2))
            .testSourceDirectories(List.of(test_source_directory1, test_source_directory2))
            .compileOptions(List.of(compile_option1, compile_option2));

        assertEquals(build_main_directory, operation1.buildMainDirectory());
        assertEquals(build_test_directory, operation1.buildTestDirectory());
        assertTrue(operation1.compileMainClasspath().contains(compile_main_classpath1));
        assertTrue(operation1.compileMainClasspath().contains(compile_main_classpath2));
        assertTrue(operation1.compileTestClasspath().contains(compile_test_classpath1));
        assertTrue(operation1.compileTestClasspath().contains(compile_test_classpath2));
        assertTrue(operation1.mainSourceFiles().contains(main_source_file1));
        assertTrue(operation1.mainSourceFiles().contains(main_source_file2));
        assertTrue(operation1.testSourceFiles().contains(test_source_file1));
        assertTrue(operation1.testSourceFiles().contains(test_source_file2));
        assertTrue(operation1.mainSourceDirectories().contains(main_source_directory1));
        assertTrue(operation1.mainSourceDirectories().contains(main_source_directory2));
        assertTrue(operation1.testSourceDirectories().contains(test_source_directory1));
        assertTrue(operation1.testSourceDirectories().contains(test_source_directory2));
        assertTrue(operation1.compileOptions().contains(compile_option1));
        assertTrue(operation1.compileOptions().contains(compile_option2));

        var operation2 = new CompileOperation()
            .buildMainDirectory(build_main_directory)
            .buildTestDirectory(build_test_directory);
        operation2.compileMainClasspath().add(compile_main_classpath1);
        operation2.compileMainClasspath().add(compile_main_classpath2);
        operation2.compileTestClasspath().add(compile_test_classpath1);
        operation2.compileTestClasspath().add(compile_test_classpath2);
        operation2.mainSourceFiles().add(main_source_file1);
        operation2.mainSourceFiles().add(main_source_file2);
        operation2.testSourceFiles().add(test_source_file1);
        operation2.testSourceFiles().add(test_source_file2);
        operation2.mainSourceDirectories().add(main_source_directory1);
        operation2.mainSourceDirectories().add(main_source_directory2);
        operation2.testSourceDirectories().add(test_source_directory1);
        operation2.testSourceDirectories().add(test_source_directory2);
        operation2.compileOptions().add(compile_option1);
        operation2.compileOptions().add(compile_option2);

        assertEquals(build_main_directory, operation2.buildMainDirectory());
        assertEquals(build_test_directory, operation2.buildTestDirectory());
        assertTrue(operation2.compileMainClasspath().contains(compile_main_classpath1));
        assertTrue(operation2.compileMainClasspath().contains(compile_main_classpath2));
        assertTrue(operation2.compileTestClasspath().contains(compile_test_classpath1));
        assertTrue(operation2.compileTestClasspath().contains(compile_test_classpath2));
        assertTrue(operation2.mainSourceFiles().contains(main_source_file1));
        assertTrue(operation2.mainSourceFiles().contains(main_source_file2));
        assertTrue(operation2.testSourceFiles().contains(test_source_file1));
        assertTrue(operation2.testSourceFiles().contains(test_source_file2));
        assertTrue(operation2.mainSourceDirectories().contains(main_source_directory1));
        assertTrue(operation2.mainSourceDirectories().contains(main_source_directory2));
        assertTrue(operation2.testSourceDirectories().contains(test_source_directory1));
        assertTrue(operation2.testSourceDirectories().contains(test_source_directory2));
        assertTrue(operation2.compileOptions().contains(compile_option1));
        assertTrue(operation2.compileOptions().contains(compile_option2));

        var operation3 = new CompileOperation()
            .buildMainDirectory(build_main_directory)
            .buildTestDirectory(build_test_directory)
            .compileMainClasspath(compile_main_classpath1, compile_main_classpath2)
            .compileTestClasspath(compile_test_classpath1, compile_test_classpath2)
            .mainSourceFiles(main_source_file1, main_source_file2)
            .testSourceFiles(test_source_file1, test_source_file2)
            .mainSourceDirectories(main_source_directory1, main_source_directory2)
            .testSourceDirectories(test_source_directory1, test_source_directory2)
            .compileOptions(List.of(compile_option1, compile_option2));

        assertEquals(build_main_directory, operation3.buildMainDirectory());
        assertEquals(build_test_directory, operation3.buildTestDirectory());
        assertTrue(operation3.compileMainClasspath().contains(compile_main_classpath1));
        assertTrue(operation3.compileMainClasspath().contains(compile_main_classpath2));
        assertTrue(operation3.compileTestClasspath().contains(compile_test_classpath1));
        assertTrue(operation3.compileTestClasspath().contains(compile_test_classpath2));
        assertTrue(operation3.mainSourceFiles().contains(main_source_file1));
        assertTrue(operation3.mainSourceFiles().contains(main_source_file2));
        assertTrue(operation3.testSourceFiles().contains(test_source_file1));
        assertTrue(operation3.testSourceFiles().contains(test_source_file2));
        assertTrue(operation3.mainSourceDirectories().contains(main_source_directory1));
        assertTrue(operation3.mainSourceDirectories().contains(main_source_directory2));
        assertTrue(operation3.testSourceDirectories().contains(test_source_directory1));
        assertTrue(operation3.testSourceDirectories().contains(test_source_directory2));
        assertTrue(operation3.compileOptions().contains(compile_option1));
        assertTrue(operation3.compileOptions().contains(compile_option2));
    }

    @Test
    void testExecute()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var source_file1 = new File(tmp, "Source1.java");
            var source_file2 = new File(tmp, "Source2.java");
            var source_file3 = new File(tmp, "Source3.java");

            FileUtils.writeString("""
                public class Source1 {
                    public final String name_;
                    public Source1() {
                        name_ = "source1";
                    }
                }
                """, source_file1);

            FileUtils.writeString("""
                public class Source2 {
                    public final String name_;
                    public Source2(Source1 source1) {
                        name_ = source1.name_;
                    }
                }
                """, source_file2);

            FileUtils.writeString("""
                public class Source3 {
                    public final String name1_;
                    public final String name2_;
                    public Source3(Source1 source1, Source2 source2) {
                        name1_ = source1.name_;
                        name2_ = source2.name_;
                    }
                }
                """, source_file3);
            var build_main = new File(tmp, "buildMain");
            var build_test = new File(tmp, "buildTest");
            var build_main_class1 = new File(build_main, "Source1.class");
            var build_main_class2 = new File(build_main, "Source2.class");
            var build_test_class3 = new File(build_test, "Source3.class");

            assertFalse(build_main_class1.exists());
            assertFalse(build_main_class2.exists());
            assertFalse(build_test_class3.exists());

            var operation = new CompileOperation()
                .buildMainDirectory(build_main)
                .buildTestDirectory(build_test)
                .compileMainClasspath(List.of(build_main.getAbsolutePath()))
                .compileTestClasspath(List.of(build_main.getAbsolutePath(), build_test.getAbsolutePath()))
                .mainSourceFiles(List.of(source_file1, source_file2))
                .testSourceFiles(List.of(source_file3));
            operation.execute();
            assertTrue(operation.diagnostics().isEmpty());

            assertTrue(build_main_class1.exists());
            assertTrue(build_main_class2.exists());
            assertTrue(build_test_class3.exists());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testVerbose()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var main_dir = new File(tmp, "main");
            var package_dir = new File(main_dir, "tst");
            package_dir.mkdirs();
            var source_file = new File(package_dir, "Source.java");
            FileUtils.writeString("""
                package tst;
                public class Source {
                }
                """, source_file);

            var build_main = new File(tmp, "buildMain");

            var orig_out = System.out;
            var captured = new ByteArrayOutputStream();
            try {
                System.setOut(new PrintStream(captured, true));

                new CompileOperation()
                    .verbose(true)
                    .buildMainDirectory(build_main)
                    .mainSourceDirectories(List.of(main_dir))
                    .execute();
            } finally {
                System.setOut(orig_out);
            }

            var output = captured.toString();
            assertTrue(output.contains("Found main source file '" + new File("tst", "Source.java") + "' in '" + main_dir.getAbsoluteFile() + "'"), output);
            assertTrue(output.contains("Compiling source '" + source_file.getAbsolutePath() + "' into '" + build_main.getAbsolutePath() + "'"), output);
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testNotVerbose()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var main_dir = new File(tmp, "main");
            var package_dir = new File(main_dir, "tst");
            package_dir.mkdirs();
            var source_file = new File(package_dir, "Source.java");
            FileUtils.writeString("""
                package tst;
                public class Source {
                }
                """, source_file);

            var build_main = new File(tmp, "buildMain");

            var orig_out = System.out;
            var captured = new ByteArrayOutputStream();
            try {
                System.setOut(new PrintStream(captured, true));

                new CompileOperation()
                    .buildMainDirectory(build_main)
                    .mainSourceDirectories(List.of(main_dir))
                    .execute();
            } finally {
                System.setOut(orig_out);
            }

            var output = captured.toString();
            assertFalse(output.contains("Found main source file"), output);
            assertFalse(output.contains("Compiling source"), output);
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
                .packageName("tst")
                .projectName("app")
                .downloadDependencies(true);
            create_operation.execute();

            var compile_operation = new CompileOperation()
                .fromProject(create_operation.project());

            var main_app_class = new File(new File(compile_operation.buildMainDirectory(), "tst"), "App.class");
            var test_app_class = new File(new File(compile_operation.buildTestDirectory(), "tst"), "AppTest.class");
            assertFalse(main_app_class.exists());
            assertFalse(test_app_class.exists());

            compile_operation.execute();
            assertTrue(compile_operation.diagnostics().isEmpty());

            assertTrue(main_app_class.exists());
            assertTrue(test_app_class.exists());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExecuteCompilationWarnings()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var reported = compileWithADeprecationWarning(tmp, false);

            assertTrue(reported.stream().anyMatch(r -> r.contains("WARNING")), reported.toString());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExecuteSilentCompilationWarnings()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            assertTrue(compileWithADeprecationWarning(tmp, true).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    private List<String> compileWithADeprecationWarning(File tmp, boolean silent)
    throws Exception {
        var source_file1 = new File(tmp, "Source1.java");
        var source_file2 = new File(tmp, "Source2.java");

        FileUtils.writeString("""
            public class Source1 {
                @Deprecated
                public static String name() {
                    return "source1";
                }
            }
            """, source_file1);

        FileUtils.writeString("""
            public class Source2 {
                public final String name_;
                public Source2() {
                    name_ = Source1.name();
                }
            }
            """, source_file2);

        var build_main = new File(tmp, "buildMain");
        var reported = new ArrayList<String>();
        var operation = new CompileOperation() {
            public void executeProcessDiagnostics(DiagnosticCollector<JavaFileObject> diagnostics) {
                // the message itself is localized, the kind isn't
                diagnostics.getDiagnostics().forEach(d -> reported.add(d.getKind() + ": " + d.getMessage(null)));
            }
        };
        operation.buildMainDirectory(build_main)
            .buildTestDirectory(new File(tmp, "buildTest"))
            .mainSourceFiles(List.of(source_file1, source_file2))
            .compileOptions(List.of("-Xlint:deprecation"))
            .silent(silent);
        // a collected warning fails the build, execute() throws as soon as
        // the diagnostics aren't empty
        operation.execute();
        assertTrue(new File(build_main, "Source2.class").exists());

        return reported;
    }

    @Test
    void testExecuteSilentCompilationErrors()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var source_file = new File(tmp, "Source1.java");

            FileUtils.writeString("""
                public class Source1 {
                    public final String;
                }
                """, source_file);

            var reported = new ArrayList<String>();
            var operation = new CompileOperation() {
                public void executeProcessDiagnostics(DiagnosticCollector<JavaFileObject> diagnostics) {
                    // the message itself is localized, the kind isn't
                    diagnostics.getDiagnostics().forEach(d -> reported.add(d.getKind() + ": " + d.getMessage(null)));
                }
            };
            operation.buildMainDirectory(new File(tmp, "buildMain"))
                .buildTestDirectory(new File(tmp, "buildTest"))
                .mainSourceFiles(List.of(source_file))
                .silent(true);

            assertThrows(ExitStatusException.class, operation::execute);
            // silent only keeps a successful compilation quiet, the
            // diagnostics that fail the build still say why
            assertTrue(reported.stream().anyMatch(r -> r.contains("ERROR")), reported.toString());
            assertFalse(operation.diagnostics().isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExecuteCompilationErrors()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var source_file1 = new File(tmp, "Source1.java");
            var source_file2 = new File(tmp, "Source2.java");
            var source_file3 = new File(tmp, "Source3.java");

            FileUtils.writeString("""
                public class Source1 {
                    public final String;
                    public Source1() {
                        name_ = "source1";
                    }
                }
                """, source_file1);

            FileUtils.writeString("""
                public class Source2 {
                    public final String name_;
                    public Source2(Source1B source1) {
                        noName_ = source1.name_;
                    }
                }
                """, source_file2);

            FileUtils.writeString("""
                public class Source3 {
                    public final String name1_;
                    public final String name2_;
                    public Source3(Source1 source1, Source2 source2) {
                        name_ = source1.name_;
                        name_ = source2.name_;
                    }
                }
                """, source_file3);
            var build_main = new File(tmp, "buildMain");
            var build_test = new File(tmp, "buildTest");
            var build_main_class1 = new File(build_main, "Source1.class");
            var build_main_class2 = new File(build_main, "Source2.class");
            var build_test_class3 = new File(build_test, "Source3.class");

            assertFalse(build_main_class1.exists());
            assertFalse(build_main_class2.exists());
            assertFalse(build_test_class3.exists());

            var operation = new CompileOperation() {
                public void executeProcessDiagnostics(DiagnosticCollector<JavaFileObject> diagnostics) {
                    // don't output diagnostics
                }
            };
            operation.buildMainDirectory(build_main)
                .buildTestDirectory(build_test)
                .compileMainClasspath(List.of(build_main.getAbsolutePath()))
                .compileTestClasspath(List.of(build_main.getAbsolutePath(), build_test.getAbsolutePath()))
                .mainSourceFiles(List.of(source_file1, source_file2))
                .testSourceFiles(List.of(source_file3));
            assertThrows(ExitStatusException.class, operation::execute);
            assertEquals(5, operation.diagnostics().size());

            var diagnostic1 = operation.diagnostics().get(0);
            var diagnostic2 = operation.diagnostics().get(1);
            var diagnostic3 = operation.diagnostics().get(2);
            var diagnostic4 = operation.diagnostics().get(3);
            var diagnostic5 = operation.diagnostics().get(4);

            assertEquals("Source1.java", diagnostic1.getSource().toUri().getPath().substring(tmp.toURI().getPath().length()));
            assertEquals("Source3.java", diagnostic2.getSource().toUri().getPath().substring(tmp.toURI().getPath().length()));
            assertEquals("Source3.java", diagnostic3.getSource().toUri().getPath().substring(tmp.toURI().getPath().length()));
            assertEquals("Source3.java", diagnostic4.getSource().toUri().getPath().substring(tmp.toURI().getPath().length()));
            assertEquals("Source3.java", diagnostic5.getSource().toUri().getPath().substring(tmp.toURI().getPath().length()));

            assertFalse(build_main_class1.exists());
            assertFalse(build_main_class2.exists());
            assertFalse(build_test_class3.exists());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testFromOperationCopiesEveryField()
    throws Exception {
        var operation = new CompileOperation();
        var fields = copiedFields();
        assertFalse(fields.isEmpty());
        for (var field : fields) {
            configure(operation, field, field.getName() + "-value");
        }

        var copy = new CompileOperation().fromOperation(operation);
        for (var field : fields) {
            assertEquals(field.get(operation), field.get(copy),
                "fromOperation doesn't copy the " + field.getName() + " field");
        }
    }

    // one compiled class that the sources of these tests need, so that it's
    // the classpath of a compilation that decides whether they compile
    static File dependencies_;

    @BeforeAll
    static void compileTheDependency()
    throws Exception {
        dependencies_ = Files.createTempDirectory("test").toFile();
        var source = new File(dependencies_, "Dep.java");
        FileUtils.writeString("public class Dep { public static int v() { return 1; } }", source);
        var classes = new File(dependencies_, "classes");
        var operation = new CompileOperation()
            .buildMainDirectory(classes)
            .mainSourceFiles(source);
        operation.execute();
        assertTrue(new File(classes, "Dep.class").isFile());

        // the same class as a module, for the tests that need one on a module path
        var module_root = new File(dependencies_, "dep");
        var package_directory = new File(module_root, "depp");
        package_directory.mkdirs();
        var module_info = new File(module_root, "module-info.java");
        FileUtils.writeString("module dep { exports depp; }", module_info);
        var module_source = new File(package_directory, "Dep.java");
        FileUtils.writeString("package depp;\npublic class Dep { public static int v() { return 1; } }", module_source);
        var module_operation = new CompileOperation()
            .buildMainDirectory(dependencyModule())
            .mainSourceFiles(module_info, module_source);
        module_operation.execute();
        assertTrue(new File(dependencyModule(), "module-info.class").isFile());
    }

    @AfterAll
    static void removeTheDependency()
    throws Exception {
        FileUtils.deleteDirectory(dependencies_);
    }

    static File dependencyClasses() {
        return new File(dependencies_, "classes");
    }

    static File dependencyModule() {
        return new File(dependencies_, "module");
    }

    static CompileOperation usingTheDependency(File tmp, List<String> classpath, List<String> options)
    throws Exception {
        var source = new File(tmp, "Use.java");
        FileUtils.writeString("public class Use { int x = Dep.v(); }", source);
        return new CompileOperation()
            .buildMainDirectory(new File(tmp, "main"))
            .compileMainClasspath(classpath)
            .compileOptions(options)
            .mainSourceFiles(source)
            .silent(true);
    }

    @Test
    void testCompileOptionsPathAtTheEndIsAppendedToTheClasspath()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            // the classpath that bld computed is the one that holds the class,
            // and the path of the compile options comes last
            var operation = usingTheDependency(tmp, List.of(dependencyClasses().getAbsolutePath()),
                List.of("-cp", new File(tmp, "elsewhere").getAbsolutePath()));
            operation.execute();

            assertTrue(operation.diagnostics().isEmpty(), operation.diagnostics().toString());
            assertTrue(new File(operation.buildMainDirectory(), "Use.class").isFile());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testCompileOptionsPathIsAppendedEveryTimeItOccurs()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var operation = usingTheDependency(tmp, List.of(dependencyClasses().getAbsolutePath()),
                List.of("-cp", new File(tmp, "one").getAbsolutePath(),
                    "-cp", new File(tmp, "two").getAbsolutePath()));
            operation.execute();

            assertTrue(operation.diagnostics().isEmpty(), operation.diagnostics().toString());
            assertTrue(new File(operation.buildMainDirectory(), "Use.class").isFile());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testCompileOptionsPathInTheInlinedShapeIsAppended()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var operation = usingTheDependency(tmp, List.of(dependencyClasses().getAbsolutePath()),
                List.of("--class-path=" + new File(tmp, "elsewhere").getAbsolutePath()));
            operation.execute();

            assertTrue(operation.diagnostics().isEmpty(), operation.diagnostics().toString());
            assertTrue(new File(operation.buildMainDirectory(), "Use.class").isFile());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testCompileOptionsPathReachesTheTestCompilationToo()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            // this time the compile options hold the path of the class, so
            // both compilations need it, and the main one goes first
            var main_source = new File(tmp, "Use.java");
            FileUtils.writeString("public class Use { int x = Dep.v(); }", main_source);
            var test_source = new File(tmp, "UseTest.java");
            FileUtils.writeString("public class UseTest { int x = Dep.v(); }", test_source);
            var options = List.of("-cp", dependencyClasses().getAbsolutePath(), "-nowarn");
            var operation = new CompileOperation()
                .buildMainDirectory(new File(tmp, "main"))
                .buildTestDirectory(new File(tmp, "test"))
                .compileMainClasspath(new File(tmp, "mainpath").getAbsolutePath())
                .compileTestClasspath(new File(tmp, "testpath").getAbsolutePath())
                .compileOptions(options)
                .mainSourceFiles(main_source)
                .testSourceFiles(test_source)
                .silent(true);
            operation.execute();

            assertTrue(operation.diagnostics().isEmpty(), operation.diagnostics().toString());
            assertTrue(new File(operation.buildMainDirectory(), "Use.class").isFile());
            assertTrue(new File(operation.buildTestDirectory(), "UseTest.class").isFile());
            assertEquals(options, operation.compileOptions(), "a compilation leaves the compile options alone");
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testCompileOptionsClasspathSpellingIsCollectedToo()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            // javac takes this spelling of the class path too, so it has to be
            // collected like the others instead of replacing what bld computed
            var operation = usingTheDependency(tmp, List.of(dependencyClasses().getAbsolutePath()),
                List.of("-classpath", new File(tmp, "elsewhere").getAbsolutePath()));
            operation.execute();

            assertTrue(operation.diagnostics().isEmpty(), operation.diagnostics().toString());
            assertTrue(new File(operation.buildMainDirectory(), "Use.class").isFile());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testCompileOptionsPathsAreCollectedWithoutAComputedClasspath()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            // nothing is computed here, so the paths of the compile options are
            // all there is, and javac would only take the last of them
            var operation = usingTheDependency(tmp, List.of(),
                List.of("-cp", dependencyClasses().getAbsolutePath(),
                    "--class-path=" + new File(tmp, "elsewhere").getAbsolutePath()));
            operation.execute();

            assertTrue(operation.diagnostics().isEmpty(), operation.diagnostics().toString());
            assertTrue(new File(operation.buildMainDirectory(), "Use.class").isFile());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testCompileOptionsInlinedShapeThatJavacRejectsIsLeftAlone()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            // javac only takes a path behind an equals sign for its long
            // options, so this one is reported instead of being accepted
            var operation = usingTheDependency(tmp, List.of(),
                List.of("-cp=" + dependencyClasses().getAbsolutePath()));

            var exception = assertThrows(IllegalArgumentException.class, operation::execute);
            assertTrue(exception.getMessage().contains("-cp="), exception.getMessage());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testCompileOptionsModulePathIsCollectedIntoTheComputedOne()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var module_root = new File(tmp, "use");
            var package_directory = new File(module_root, "usep");
            assertTrue(package_directory.mkdirs());
            var module_info = new File(module_root, "module-info.java");
            FileUtils.writeString("module use { requires dep; }", module_info);
            var source = new File(package_directory, "Use.java");
            FileUtils.writeString("package usep;\nimport depp.Dep;\npublic class Use { int x = Dep.v(); }", source);
            var operation = new CompileOperation()
                .buildMainDirectory(new File(tmp, "main"))
                .compileMainModulePath(dependencyModule().getAbsolutePath())
                .compileOptions(List.of("--module-path=" + new File(tmp, "elsewhere").getAbsolutePath()))
                .mainSourceFiles(module_info, source)
                .silent(true);
            operation.execute();

            assertTrue(operation.diagnostics().isEmpty(), operation.diagnostics().toString());
            assertTrue(new File(operation.buildMainDirectory(), "usep/Use.class").isFile());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testFromOperationKeepsWhatTheOtherOperationDoesntProvide() {
        var operation = new CompileOperation()
            .buildMainDirectory(new File("main"))
            .buildTestDirectory(new File("test"))
            .moduleMainClass("com.example.Main")
            .fromOperation(new CompileOperation());

        assertEquals(new File("main"), operation.buildMainDirectory());
        assertEquals(new File("test"), operation.buildTestDirectory());
        assertEquals("com.example.Main", operation.moduleMainClass());
    }

    @Test
    void testFromOperationLeavesTheDiagnosticsBehind()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var source = new File(tmp, "Source1.java");
            FileUtils.writeString("public class Source1 { void unused() { int i; i = i; } }", source);
            var operation = new CompileOperation() {
                // the compilation error is the point of the test, not output
                protected void executeProcessDiagnostics(DiagnosticCollector<JavaFileObject> diagnostics) {
                }
            }
                .buildMainDirectory(new File(tmp, "main"))
                .buildTestDirectory(new File(tmp, "test"))
                .mainSourceFiles(source);
            operation.executeCreateBuildDirectories();
            operation.executeBuildMainSources();
            assertFalse(operation.diagnostics().isEmpty());

            assertTrue(new CompileOperation().fromOperation(operation).diagnostics().isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    // the configuration of a compile operation is copied in full, so a field
    // that is added to it has to be copied as well, and this test needs to
    // know how to make a value for its type
    static List<Field> copiedFields() {
        var result = new ArrayList<Field>();
        for (var field : CompileOperation.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.getName().equals("diagnostics_")) {
                continue;
            }
            field.setAccessible(true);
            result.add(field);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    static void configure(CompileOperation operation, Field field, String value)
    throws Exception {
        var type = field.getType();
        if (type == File.class) {
            field.set(operation, new File(value));
        } else if (type == String.class) {
            field.set(operation, value);
        } else if (type == JavacOptions.class) {
            ((JavacOptions) field.get(operation)).add(value);
        } else if (List.class.isAssignableFrom(type)) {
            var element = ((ParameterizedType) field.getGenericType()).getActualTypeArguments()[0];
            if (element == String.class) {
                ((List<String>) field.get(operation)).add(value);
            } else if (element == File.class) {
                ((List<File>) field.get(operation)).add(new File(value));
            } else {
                fail("the test can't make a " + element.getTypeName() + " for the " + field.getName() + " field");
            }
        } else {
            fail("the test can't make a " + type.getName() + " value for the " + field.getName() + " field");
        }
    }
}
