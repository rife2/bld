/*
 * Copyright 2001-2023 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import org.junit.jupiter.api.Test;
import rife.bld.Project;
import rife.bld.operations.exceptions.ExitStatusException;
import rife.tools.FileUtils;

import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

public class TestJavadocOperation {
    @Test
    void testJavadocOptionsLambda() {
        var op = new JavadocOperation().javadocOptions(o -> o.docTitle("foo"));

        assertEquals(2, op.javadocOptions().size());
        assertTrue(op.javadocOptions().contains("-doctitle"));
        assertTrue(op.javadocOptions().contains("foo"));
    }

    @Test
    void testInstantiation() {
        var operation = new JavadocOperation();
        assertNull(operation.buildDirectory());
        assertTrue(operation.classpath().isEmpty());
        assertTrue(operation.sourceFiles().isEmpty());
        assertTrue(operation.javadocOptions().isEmpty());
        assertTrue(operation.diagnostics().isEmpty());
        assertTrue(operation.included().isEmpty());
        assertTrue(operation.excluded().isEmpty());
    }

    @Test
    void testPopulation() {
        var build_directory = new File("buildDirectory");
        var classpath1 = "classpath1";
        var classpath2 = "classpath2";
        var source_file1 = new File("sourceFile1");
        var source_file2 = new File("sourceFile2");
        var source_dir1 = new File("sourceDir1");
        var source_dir2 = new File("sourceDir2");
        var javadoc_option1 = "javadocOption1";
        var javadoc_option2 = "javadocOption2";
        var included1 = Pattern.compile("included1");
        var included2 = Pattern.compile("included2");
        var excluded1 = Pattern.compile("excluded1");
        var excluded2 = Pattern.compile("excluded2");

        var operation1 = new JavadocOperation()
            .buildDirectory(build_directory)
            .classpath(List.of(classpath1, classpath2))
            .sourceFiles(List.of(source_file1, source_file2))
            .sourceDirectories(List.of(source_dir1, source_dir2))
            .javadocOptions(List.of(javadoc_option1, javadoc_option2))
            .included(List.of(included1, included2))
            .excluded(List.of(excluded1, excluded2));

        assertEquals(build_directory, operation1.buildDirectory());
        assertTrue(operation1.classpath().contains(classpath1));
        assertTrue(operation1.classpath().contains(classpath2));
        assertTrue(operation1.sourceFiles().contains(source_file1));
        assertTrue(operation1.sourceFiles().contains(source_file2));
        assertTrue(operation1.sourceDirectories().contains(source_dir1));
        assertTrue(operation1.sourceDirectories().contains(source_dir2));
        assertTrue(operation1.javadocOptions().contains(javadoc_option1));
        assertTrue(operation1.javadocOptions().contains(javadoc_option2));
        assertTrue(operation1.included().contains(included1));
        assertTrue(operation1.included().contains(included2));
        assertTrue(operation1.excluded().contains(excluded1));
        assertTrue(operation1.excluded().contains(excluded2));

        var operation2 = new JavadocOperation()
            .buildDirectory(build_directory);
        operation2.classpath().add(classpath1);
        operation2.classpath().add(classpath2);
        operation2.sourceFiles().add(source_file1);
        operation2.sourceFiles().add(source_file2);
        operation2.sourceDirectories().add(source_dir1);
        operation2.sourceDirectories().add(source_dir2);
        operation2.javadocOptions().add(javadoc_option1);
        operation2.javadocOptions().add(javadoc_option2);
        operation2.included().add(included1);
        operation2.included().add(included2);
        operation2.excluded().add(excluded1);
        operation2.excluded().add(excluded2);

        assertEquals(build_directory, operation2.buildDirectory());
        assertTrue(operation2.classpath().contains(classpath1));
        assertTrue(operation2.classpath().contains(classpath2));
        assertTrue(operation2.sourceFiles().contains(source_file1));
        assertTrue(operation2.sourceFiles().contains(source_file2));
        assertTrue(operation2.sourceDirectories().contains(source_dir1));
        assertTrue(operation2.sourceDirectories().contains(source_dir2));
        assertTrue(operation2.javadocOptions().contains(javadoc_option1));
        assertTrue(operation2.javadocOptions().contains(javadoc_option2));
        assertTrue(operation2.included().contains(included1));
        assertTrue(operation2.included().contains(included2));
        assertTrue(operation2.excluded().contains(excluded1));
        assertTrue(operation2.excluded().contains(excluded2));

        var operation3 = new JavadocOperation()
            .buildDirectory(build_directory)
            .classpath(classpath1, classpath2)
            .sourceFiles(source_file1, source_file2)
            .sourceDirectories(source_dir1, source_dir2)
            .javadocOptions(List.of(javadoc_option1, javadoc_option2))
            .included(included1, included2)
            .excluded(excluded1, excluded2);

        assertEquals(build_directory, operation3.buildDirectory());
        assertTrue(operation3.classpath().contains(classpath1));
        assertTrue(operation3.classpath().contains(classpath2));
        assertTrue(operation3.sourceFiles().contains(source_file1));
        assertTrue(operation3.sourceFiles().contains(source_file2));
        assertTrue(operation3.sourceDirectories().contains(source_dir1));
        assertTrue(operation3.sourceDirectories().contains(source_dir2));
        assertTrue(operation3.javadocOptions().contains(javadoc_option1));
        assertTrue(operation3.javadocOptions().contains(javadoc_option2));
        assertTrue(operation3.included().contains(included1));
        assertTrue(operation3.included().contains(included2));
        assertTrue(operation3.excluded().contains(excluded1));
        assertTrue(operation3.excluded().contains(excluded2));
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
            var build = new File(tmp, "build");
            var build_html1 = new File(build, "Source1.html");
            var build_html2 = new File(build, "Source2.html");
            var build_html3 = new File(build, "Source3.html");
            var build_index_html = new File(build, "index.html");
            var build_index_all_html = new File(build, "index-all.html");

            assertFalse(build_html1.exists());
            assertFalse(build_html2.exists());
            assertFalse(build_html3.exists());
            assertFalse(build_index_html.exists());
            assertFalse(build_index_all_html.exists());

            var operation = new JavadocOperation()
                .buildDirectory(build)
                .classpath(List.of(build.getAbsolutePath()))
                .sourceFiles(List.of(source_file1, source_file2, source_file3));
            operation.execute();
            assertTrue(operation.diagnostics().isEmpty());

            assertTrue(build_html1.exists());
            assertTrue(build_html2.exists());
            assertTrue(build_html3.exists());
            assertTrue(build_index_html.exists());
            assertTrue(build_index_all_html.exists());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testIncludeExclude()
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
                    public Source2(String name) {
                        name_ = name;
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
            var build = new File(tmp, "build");
            var build_html1 = new File(build, "Source1.html");
            var build_html2 = new File(build, "Source2.html");
            var build_html3 = new File(build, "Source3.html");
            var build_index_html = new File(build, "index.html");
            var build_index_all_html = new File(build, "index-all.html");

            assertFalse(build_html1.exists());
            assertFalse(build_html2.exists());
            assertFalse(build_html3.exists());
            assertFalse(build_index_html.exists());
            assertFalse(build_index_all_html.exists());

            var operation = new JavadocOperation()
                .buildDirectory(build)
                .classpath(List.of(build.getAbsolutePath()))
                .sourceFiles(List.of(source_file1, source_file2, source_file3))
                .included("Source([12])")
                .excluded("Source1");
            operation.execute();
            assertTrue(operation.diagnostics().isEmpty());

            assertFalse(build_html1.exists());
            assertTrue(build_html2.exists());
            assertFalse(build_html3.exists());
            assertTrue(build_index_html.exists());
            assertTrue(build_index_all_html.exists());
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

            var javadoc_operation = new JavadocOperation()
                .fromProject(create_operation.project());

            var main_app_html = new File(new File(javadoc_operation.buildDirectory(), "tst"), "App.html");
            var index_html = new File(javadoc_operation.buildDirectory(), "index.html");
            var index_all_html = new File(javadoc_operation.buildDirectory(), "index-all.html");
            assertFalse(main_app_html.exists());
            assertFalse(index_html.exists());
            assertFalse(index_all_html.exists());

            javadoc_operation.execute();
            assertTrue(javadoc_operation.diagnostics().isEmpty());

            assertTrue(main_app_html.exists());
            assertTrue(index_html.exists());
            assertTrue(index_all_html.exists());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testUndocumentedMembersAreNotReported()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            assertTrue(generateUndocumented(tmp, null).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testADocLintOptionOfItsOwnReportsThemAgain()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var reported = generateUndocumented(tmp, JavadocOptions.DocLinkOption.ALL);

            assertTrue(reported.stream().anyMatch(r -> r.contains("WARNING")), reported.toString());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExecuteCollectsTheClasspathOfTheJavadocOptions()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var dependency = new File(tmp, "dependency");
            var dependency_source = new File(tmp, "Dep.java");
            FileUtils.writeString("public class Dep { }", dependency_source);
            new CompileOperation()
                .buildMainDirectory(dependency)
                .mainSourceFiles(dependency_source)
                .execute();

            // the javadoc tool takes the last of the options that set the
            // class path, and it can't document a supertype it can't find
            var source = new File(tmp, "Use.java");
            FileUtils.writeString("public class Use extends Dep { }", source);
            var build = new File(tmp, "build");
            var operation = new JavadocOperation()
                .buildDirectory(build)
                .classpath(List.of(dependency.getAbsolutePath()))
                .sourceFiles(List.of(source))
                .javadocOptions(List.of("-cp", new File(tmp, "elsewhere").getAbsolutePath()))
                .silent(true);
            operation.execute();

            assertTrue(operation.diagnostics().isEmpty(), operation.diagnostics().toString());
            assertTrue(new File(build, "Use.html").exists());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExecuteCollectsTheModulePathOfTheJavadocOptions()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var dependency_root = new File(tmp, "dep");
            var dependency_package = new File(dependency_root, "depp");
            assertTrue(dependency_package.mkdirs());
            var dependency_info = new File(dependency_root, "module-info.java");
            FileUtils.writeString("module dep { exports depp; }", dependency_info);
            var dependency_source = new File(dependency_package, "Dep.java");
            FileUtils.writeString("package depp;\npublic class Dep { }", dependency_source);
            var dependency = new File(tmp, "dependency");
            new CompileOperation()
                .buildMainDirectory(dependency)
                .mainSourceFiles(dependency_info, dependency_source)
                .execute();

            // the javadoc tool takes the last of the options that set the
            // module path, and it can't document a module it can't resolve
            var module_root = new File(tmp, "use");
            var module_package = new File(module_root, "usep");
            assertTrue(module_package.mkdirs());
            var module_info = new File(module_root, "module-info.java");
            FileUtils.writeString("module use { requires dep; }", module_info);
            var source = new File(module_package, "Use.java");
            FileUtils.writeString("package usep;\npublic class Use extends depp.Dep { }", source);

            var build = new File(tmp, "build");
            var operation = new JavadocOperation()
                .buildDirectory(build)
                .modulePath(List.of(dependency.getAbsolutePath()))
                .sourceFiles(List.of(module_info, source))
                .javadocOptions(List.of("--module-path=" + new File(tmp, "elsewhere").getAbsolutePath()))
                .silent(true);
            operation.execute();

            assertTrue(operation.diagnostics().isEmpty(), operation.diagnostics().toString());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testFromProjectKeepsTheReleaseOfTheOptions()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var project = new Project() {{
                workDirectory = tmp;
                pkg = "tst";
                name = "app";
                version = version(1, 0);
                javaRelease = 21;
            }};

            var with_release = new JavadocOperation()
                .javadocOptions(o -> o.release(17))
                .fromProject(project);
            assertEquals(List.of("--release", "17"), with_release.javadocOptions());

            var without_release = new JavadocOperation()
                .fromProject(project);
            assertEquals(List.of("--release", "21"), without_release.javadocOptions());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testSubPackagesWithSeveralExcludedPackages()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var sources1 = new File(tmp, "sources1");
            var sources2 = new File(tmp, "sources2");
            var listed = writeDocumentedClass(sources1, "one");
            writeDocumentedClass(sources1, "one.kept");
            writeDocumentedClass(sources1, "one.left");
            writeDocumentedClass(sources2, "two");
            writeDocumentedClass(sources2, "two.left");

            var build = new File(tmp, "build");
            new JavadocOperation()
                .buildDirectory(build)
                .sourceFiles(listed)
                .javadocOptions(o -> o
                    .sourcePath(sources1, sources2)
                    .subPackages("one", "two")
                    .excludePackages("one.left", "two.left"))
                .silent(true)
                .execute();

            assertTrue(new File(build, "one/Documented.html").exists());
            assertTrue(new File(build, "one/kept/Documented.html").exists());
            assertTrue(new File(build, "two/Documented.html").exists());
            assertFalse(new File(build, "one/left/Documented.html").exists());
            assertFalse(new File(build, "two/left/Documented.html").exists());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testGroupsAndEncodings()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var build = new File(tmp, "build");
            new JavadocOperation()
                .buildDirectory(build)
                .sourceFiles(
                    writeDocumentedClass(tmp, "one"),
                    writeDocumentedClass(tmp, "one.sub"),
                    writeDocumentedClass(tmp, "two"),
                    writeDocumentedClass(tmp, "three"))
                .javadocOptions(o -> o
                    .group("First group", "one*", "two")
                    .group("Second group", List.of("three"))
                    .docTitle("caf\u00e9")
                    .docEncoding("ISO-8859-1")
                    .charset("ISO-8859-1"))
                .silent(true)
                .execute();

            var index = Files.readString(build.toPath().resolve("index.html"), StandardCharsets.ISO_8859_1);
            assertTrue(index.contains("First group"), index);
            assertTrue(index.contains("Second group"), index);
            // packages outside of every group are listed under this heading
            assertFalse(index.contains("Other Packages"), index);
            assertTrue(index.contains("charset=ISO-8859-1"), index);
            assertTrue(index.contains("caf\u00e9"), index);
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testWarningErrorFailsTheGeneration()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var source_file = new File(tmp, "Source1.java");
            FileUtils.writeString("public class Source1 { public int one; public int two; }", source_file);

            var operation = new JavadocOperation() {
                public void executeProcessDiagnostics(DiagnosticCollector<JavaFileObject> diagnostics) {
                    // don't output diagnostics
                }
            };
            operation.buildDirectory(new File(tmp, "build"))
                .sourceFiles(source_file)
                .javadocOptions(o -> o.docLint(JavadocOptions.DocLinkOption.ALL).warningError());

            assertThrows(ExitStatusException.class, operation::execute);
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    private File writeDocumentedClass(File directory, String packageName)
    throws Exception {
        var package_directory = new File(directory, packageName.replace('.', '/'));
        assertTrue(package_directory.mkdirs() || package_directory.isDirectory());
        var source_file = new File(package_directory, "Documented.java");
        FileUtils.writeString("package " + packageName + ";\n/** A documented class. */\npublic class Documented { }", source_file);
        return source_file;
    }

    private List<String> generateUndocumented(File tmp, JavadocOptions.DocLinkOption docLint)
    throws Exception {
        var source_file = new File(tmp, "Source1.java");

        FileUtils.writeString("""
            public class Source1 {
                public String name(String prefix) {
                    return prefix + "source1";
                }
            }
            """, source_file);

        var build = new File(tmp, "build");
        var reported = new ArrayList<String>();
        var operation = new JavadocOperation() {
            public void executeProcessDiagnostics(DiagnosticCollector<JavaFileObject> diagnostics) {
                diagnostics.getDiagnostics().forEach(d -> reported.add(d.getKind() + ": " + d.getMessage(null)));
            }
        };
        operation.buildDirectory(build)
            .sourceFiles(List.of(source_file));
        if (docLint != null) {
            operation.javadocOptions().docLint(docLint);
        }
        operation.execute();
        assertTrue(new File(build, "Source1.html").exists());

        return reported;
    }

    @Test
    void testExecuteGenerationWarnings()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            var reported = generateWithAnEmptyParagraphTag(tmp, false);

            assertTrue(reported.stream().anyMatch(r -> r.contains("WARNING")), reported.toString());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExecuteSilentGenerationWarnings()
    throws Exception {
        var tmp = Files.createTempDirectory("test").toFile();
        try {
            assertTrue(generateWithAnEmptyParagraphTag(tmp, true).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    private List<String> generateWithAnEmptyParagraphTag(File tmp, boolean silent)
    throws Exception {
        var source_file = new File(tmp, "Source1.java");

        // the default doclint checks leave out the ones about members
        // without documentation, so this has to be a problem of another kind
        FileUtils.writeString("""
            /**
             * A documented class.
             * <p>
             */
            public class Source1 {
                /**
                 * Names the source.
                 *
                 * @param prefix the prefix to put in front
                 * @return the name of the source
                 */
                public String name(String prefix) {
                    return prefix + "source1";
                }
            }
            """, source_file);

        var build = new File(tmp, "build");
        var reported = new ArrayList<String>();
        var operation = new JavadocOperation() {
            public void executeProcessDiagnostics(DiagnosticCollector<JavaFileObject> diagnostics) {
                // the message itself is localized, the kind isn't
                diagnostics.getDiagnostics().forEach(d -> reported.add(d.getKind() + ": " + d.getMessage(null)));
            }
        };
        operation.buildDirectory(build)
            .sourceFiles(List.of(source_file))
            .silent(silent);
        // a collected warning fails the build, execute() throws as soon as
        // the diagnostics aren't empty
        operation.execute();
        assertTrue(new File(build, "Source1.html").exists());

        return reported;
    }

    @Test
    void testExecuteSilentGenerationErrors()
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
            var operation = new JavadocOperation() {
                public void executeProcessDiagnostics(DiagnosticCollector<JavaFileObject> diagnostics) {
                    // the message itself is localized, the kind isn't
                    diagnostics.getDiagnostics().forEach(d -> reported.add(d.getKind() + ": " + d.getMessage(null)));
                }
            };
            operation.buildDirectory(new File(tmp, "build"))
                .sourceFiles(List.of(source_file))
                .silent(true);

            assertThrows(ExitStatusException.class, operation::execute);
            // silent only keeps a successful generation quiet, the
            // diagnostics that fail the build still say why
            assertTrue(reported.stream().anyMatch(r -> r.contains("ERROR")), reported.toString());
            assertFalse(operation.diagnostics().isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExecuteGenerationErrors()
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
            var build = new File(tmp, "build");
            var build_html1 = new File(build, "Source1.html");
            var build_html2 = new File(build, "Source2.html");
            var build_html3 = new File(build, "Source3.html");
            var build_index_html = new File(build, "index.html");
            var build_index_all_html = new File(build, "index-all.html");

            assertFalse(build_html1.exists());
            assertFalse(build_html2.exists());
            assertFalse(build_html3.exists());
            assertFalse(build_index_html.exists());
            assertFalse(build_index_all_html.exists());

            var operation = new JavadocOperation() {
                public void executeProcessDiagnostics(DiagnosticCollector<JavaFileObject> diagnostics) {
                    // don't output diagnostics
                }
            };
            operation.buildDirectory(build)
                .classpath(List.of(build.getAbsolutePath()))
                .sourceFiles(List.of(source_file1, source_file2, source_file3));
            assertThrows(ExitStatusException.class, operation::execute);
            assertEquals(2, operation.diagnostics().size());

            var diagnostic1 = operation.diagnostics().get(0);

            assertEquals("Source1.java", diagnostic1.getSource().toUri().getPath().substring(tmp.toURI().getPath().length()));

            assertFalse(build_html1.exists());
            assertFalse(build_html2.exists());
            assertFalse(build_html3.exists());
            assertFalse(build_index_html.exists());
            assertFalse(build_index_all_html.exists());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }
}
