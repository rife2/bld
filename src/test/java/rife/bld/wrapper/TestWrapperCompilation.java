/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.wrapper;

import org.junit.jupiter.api.Test;
import rife.tools.FileUtils;

import javax.tools.*;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

public class TestWrapperCompilation {
    @Test
    void testReportsTheWarningsOfASuccessfulCompilation()
    throws Exception {
        var reported = new ArrayList<String>();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();

        assertTrue(compile("""
            import java.util.ArrayList;
            import java.util.List;

            public class Build {
                public static void main(String[] arguments) {
                    List raw = new ArrayList();
                    raw.add("bld");
                }
            }""", List.of("-Xlint:unchecked"), diagnostics, reported::add));

        // a compilation that succeeds reports warnings and notes, never errors,
        // and which of the warning kinds javac picks differs between releases
        assertFalse(diagnostics.getDiagnostics().isEmpty());
        assertTrue(diagnostics.getDiagnostics().stream().noneMatch(d -> d.getKind() == Diagnostic.Kind.ERROR),
            diagnostics.getDiagnostics().toString());
        assertEquals(diagnostics.getDiagnostics().size(), reported.size());
        assertTrue(reported.stream().allMatch(r -> r.contains("Build.java")), reported.toString());
    }

    @Test
    void testReportsTheErrorsOfAFailedCompilation()
    throws Exception {
        var reported = new ArrayList<String>();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();

        assertFalse(compile("public class Build { this is not java }", List.of(), diagnostics, reported::add));

        assertTrue(diagnostics.getDiagnostics().stream().anyMatch(d -> d.getKind() == Diagnostic.Kind.ERROR),
            diagnostics.getDiagnostics().toString());
        assertFalse(reported.isEmpty());
    }

    @Test
    void testAFailedCompilationWithoutDiagnosticsStillFails() {
        var reported = new ArrayList<String>();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();

        assertFalse(Wrapper.runCompilation(() -> false, diagnostics, reported::add));

        assertTrue(reported.isEmpty());
    }

    @Test
    void testTheCompileOptionsCollectTheClasspathOfTheBuild() {
        // javac takes the last of the options that set the class path, so the
        // build file would compile without the class path of the wrapper
        assertEquals(List.of("-d", "build", "-cp", "bld.jar" + File.pathSeparator + "extra.jar", "-nowarn"),
            Wrapper.bldCompileOptions("build", "bld.jar", List.of("-cp", "extra.jar", "-nowarn")));

        assertEquals(List.of("-d", "build", "-cp", "bld.jar"),
            Wrapper.bldCompileOptions("build", "bld.jar", List.of()));
    }

    @Test
    void testTheLaunchOptionsCollectTheClasspathOfTheBuild() {
        assertEquals(List.of("-cp", "bld.jar" + File.pathSeparator + "extra.jar", "-Xmx1g"),
            Wrapper.bldLaunchOptions("bld.jar", List.of("--class-path=extra.jar", "-Xmx1g")));

        assertEquals(List.of("-cp", "bld.jar"),
            Wrapper.bldLaunchOptions("bld.jar", List.of()));
    }

    @Test
    void testTheCliOptionsComeBeforeTheJar() {
        // the java launcher gives everything behind -jar to bld instead of to
        // the JVM, so a java option behind it has no effect at all
        assertEquals(List.of("-Xmx1g", "-jar", "bld.jar"),
            Wrapper.bldCliOptions("bld.jar", List.of("-Xmx1g")));

        assertEquals(List.of("-jar", "bld.jar"),
            Wrapper.bldCliOptions("bld.jar", List.of()));
    }

    private static boolean compile(String source, List<String> options, DiagnosticCollector<JavaFileObject> diagnostics, Consumer<String> output)
    throws Exception {
        var tmp = Files.createTempDirectory("bld-wrapper-compilation").toFile();
        try {
            var build = new File(tmp, "Build.java");
            FileUtils.writeString(source, build);
            var compiler = ToolProvider.getSystemJavaCompiler();
            try (var file_manager = compiler.getStandardFileManager(null, null, null)) {
                var compilation_units = file_manager.getJavaFileObjectsFromFiles(List.of(build));
                var all_options = new ArrayList<>(List.of("-d", tmp.getAbsolutePath()));
                all_options.addAll(options);
                return Wrapper.runCompilation(compiler.getTask(null, file_manager, diagnostics, all_options, null, compilation_units)::call, diagnostics, output);
            }
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }
}
