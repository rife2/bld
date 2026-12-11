/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import rife.bld.WebProject;
import rife.tools.FileUtils;

import rife.bld.operations.exceptions.ExitStatusException;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

public class TestDevOperation {
    @Test
    void testInstantiation() {
        var operation = new DevOperation();
        assertNotNull(operation.workDirectory());
        assertTrue(operation.workDirectory().exists());
        assertTrue(operation.workDirectory().isDirectory());
        assertTrue(operation.workDirectory().canWrite());
        assertNotNull(operation.javaTool());
        assertTrue(operation.javaOptions().isEmpty());
        assertTrue(operation.classpath().isEmpty());
        assertNull(operation.mainClass());
        assertTrue(operation.runOptions().isEmpty());
        assertTrue(operation.sourceDirectories().isEmpty());
        assertNull(operation.compileOperation());
        assertNull(operation.debugPort());
        assertNull(operation.triggerFile());
    }

    @Test
    void testCommandListCollectsThePathsOfTheJavaOptions()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var trigger = new File(work_directory, DevOperation.TRIGGER_FILE_NAME);
            var operation = new DevOperation()
                .workDirectory(work_directory)
                .javaOptions(List.of("-Xmx1g", "-classpath", "extra.jar", "--module-path=extra-modules"))
                .classpath(List.of("classes"))
                .modulePath(List.of("modules"))
                .mainClass("com.example.AppSite")
                .triggerFile(trigger);
            operation.compileOperation(CompileOperation::new);

            assertEquals(List.of("java", "-Xmx1g",
                    "-cp", "classes" + File.pathSeparator + "extra.jar",
                    "-p", "modules" + File.pathSeparator + "extra-modules",
                    "-D" + DevOperation.RELOAD_TRIGGER_PROPERTY + "=" + trigger.getAbsolutePath(),
                    DevOperation.RELOADER_CLASS, "com.example.AppSite"),
                operation.executeConstructProcessCommandList());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testCommandList()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var operation = new DevOperation()
                .workDirectory(work_directory)
                .javaTool("javatool")
                .javaOptions(List.of("-Xmx1g"))
                .classpath(List.of("classes", "lib.jar"))
                .mainClass("com.example.AppSite")
                .runOptions("one", "two");
            assertEquals(List.of("javatool", "-Xmx1g", "-cp", FileUtils.joinPaths(List.of("classes", "lib.jar")),
                    DevOperation.RELOADER_CLASS, "com.example.AppSite", "one", "two"),
                operation.executeConstructProcessCommandList());

            operation.debugPort("");
            assertTrue(operation.executeConstructProcessCommandList().contains("-D" + DevOperation.RELOAD_DEBUG_PROPERTY));

            operation.debugPort("5006");
            assertTrue(operation.executeConstructProcessCommandList().contains("-D" + DevOperation.RELOAD_DEBUG_PROPERTY + "=5006"));
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testFromProjectParsesOptions()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var arguments = new ArrayList<>(List.of(DevOperation.DEBUG_OPTION + "=5007", DevOperation.ARGS_OPTION + "a b", "other"));
            var project = new WebProject() {
                {
                    workDirectory = work_directory;
                    pkg = "test.pkg";
                    name = "test";
                    mainClass = "test.pkg.AppSite";
                    version = version(0, 0, 1);
                    compileOperation().compileOptions().add("-parameters");
                }

                public List<String> arguments() {
                    return arguments;
                }
            };

            var operation = new DevOperation().runOptions("configured").fromProject(project);
            assertEquals("5007", operation.debugPort());
            assertEquals(List.of("a", "b", "configured"), operation.runOptions());
            assertEquals(List.of("other"), arguments);
            assertEquals("test.pkg.AppSite", operation.mainClass());
            assertEquals(List.of(project.srcMainJavaDirectory()), operation.sourceDirectories());
            assertNotNull(operation.compileOperation());
            assertTrue(operation.compileOperation().get().compileOptions().contains("-parameters"));
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testFromProjectDefaultDebugPort()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var arguments = new ArrayList<>(List.of(DevOperation.DEBUG_OPTION));
            var project = new WebProject() {
                {
                    workDirectory = work_directory;
                    pkg = "test.pkg";
                    name = "test";
                    mainClass = "test.pkg.AppSite";
                    version = version(0, 0, 1);
                }

                public List<String> arguments() {
                    return arguments;
                }
            };

            assertEquals("", new DevOperation().fromProject(project).debugPort());
            assertTrue(arguments.isEmpty());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testReloaderAvailability()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            assertFalse(DevOperation.reloaderAvailable(List.of(work_directory.getAbsolutePath())));

            var classes = new File(work_directory, "classes");
            var reloader = new File(classes, "rife/engine/Reloader.class");
            reloader.getParentFile().mkdirs();
            FileUtils.writeString("", reloader);
            assertTrue(DevOperation.reloaderAvailable(List.of(classes.getAbsolutePath())));

            var jar = new File(work_directory, "rife2.jar");
            try (var out = new JarOutputStream(new FileOutputStream(jar))) {
                out.putNextEntry(new JarEntry("rife/engine/Reloader.class"));
                out.closeEntry();
            }
            assertTrue(DevOperation.reloaderAvailable(List.of(jar.getAbsolutePath())));

            var other = new File(work_directory, "other.jar");
            try (var out = new JarOutputStream(new FileOutputStream(other))) {
                out.putNextEntry(new JarEntry("rife/engine/Other.class"));
                out.closeEntry();
            }
            assertFalse(DevOperation.reloaderAvailable(List.of(other.getAbsolutePath())));

            assertFalse(new DevOperation().classpath(List.of(other.getAbsolutePath())).reloaderAvailable());
            assertTrue(new DevOperation().classpath(List.of(jar.getAbsolutePath())).reloaderAvailable());
            // the reloader is launched as a classpath main class, so one that
            // is only on the module path can't be found at all
            assertFalse(new DevOperation().classpath(List.of(other.getAbsolutePath())).modulePath(List.of(jar.getAbsolutePath())).reloaderAvailable());
            // the application is launched with the class path of the java
            // options too, so the reloader counts wherever it is on it
            assertTrue(new DevOperation().javaOptions(List.of("-cp", jar.getAbsolutePath())).reloaderAvailable());
            assertFalse(new DevOperation().javaOptions(List.of("-cp", other.getAbsolutePath())).reloaderAvailable());
            assertTrue(new DevOperation()
                .classpath(List.of(other.getAbsolutePath()))
                .javaOptions(List.of("-cp", jar.getAbsolutePath()))
                .reloaderAvailable());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testFromProjectKeepsTheOrderOfSeveralArgsOptions()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var arguments = new ArrayList<>(List.of(DevOperation.ARGS_OPTION + "--demo", DevOperation.ARGS_OPTION + "--locale=fr"));
            var project = testProject(work_directory, arguments);

            var operation = new DevOperation().runOptions("configured").fromProject(project);
            assertEquals(List.of("--demo", "--locale=fr", "configured"), operation.runOptions());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testFromProjectSilencesTheCompilations()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var project = testProject(work_directory, new ArrayList<>());

            assertFalse(new DevOperation().fromProject(project).compileOperation().get().silent());
            assertTrue(new DevOperation().silent(true).fromProject(project).compileOperation().get().silent());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testStopKillsTheApplicationThatAnInterruptLeavesBehind()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var ready = new File(work_directory, "ready");
            var spawn = new File(work_directory, "spawn");
            var process = startStubbornProcess(work_directory, ready, spawn);
            await("the reloader is up", ready::exists);

            var others = descendants(process);
            FileUtils.writeString("", spawn);
            await("the application starts", () -> !newDescendants(process, others).isEmpty());
            var application = newDescendants(process, others);

            // an interrupt makes the wait throw straight away, which used to
            // leave the reloader and its application running
            Thread.currentThread().interrupt();
            DevOperation.stop(process, 1000);
            assertTrue(Thread.interrupted());

            await("the reloader is gone", () -> !process.isAlive());
            await("the application is gone", () -> application.stream().noneMatch(ProcessHandle::isAlive));
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    // Windows kills the reloader outright instead of asking it to stop, so it
    // never gets to replace its application while it's stopping
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testStopKillsTheApplicationOfARestart()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            // the application only appears after the stop has looked for it,
            // the way a restart replaces it while the reloader is stopping
            var ready = new File(work_directory, "ready");
            var spawn = new File(work_directory, "spawn");
            var process = startStubbornProcess(work_directory, ready, spawn);
            await("the reloader is up", ready::exists);

            var others = descendants(process);
            assertTrue(newDescendants(process, others).isEmpty());

            var stopper = new Thread(() -> DevOperation.stop(process, 2000));
            stopper.start();
            FileUtils.writeString("", spawn);
            await("the application starts", () -> !newDescendants(process, others).isEmpty());
            var application = newDescendants(process, others);
            stopper.join();

            await("the reloader is gone", () -> !process.isAlive());
            await("the application is gone", () -> application.stream().noneMatch(ProcessHandle::isAlive));
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    static WebProject testProject(File directory, List<String> arguments) {
        return new WebProject() {
            {
                workDirectory = directory;
                pkg = "test.pkg";
                name = "test";
                mainClass = "test.pkg.AppSite";
                version = version(0, 0, 1);
            }

            public List<String> arguments() {
                return arguments;
            }
        };
    }

    // the processes a stop has to deal with, and nothing else that the
    // operating system hangs underneath them, a console host on Windows
    static Set<Long> descendants(Process process) {
        return Set.copyOf(process.descendants().map(ProcessHandle::pid).toList());
    }

    static List<ProcessHandle> newDescendants(Process process, Set<Long> others) {
        return process.descendants().filter(handle -> !others.contains(handle.pid())).toList();
    }

    // a process that survives being asked to stop, and that launches a child
    // which stays alive, so that a forced kill is the only way out of both.
    // It reports that its shutdown hook is in place, since a signal that
    // arrives while it still starts up ends it outright, and it waits for the
    // spawn file before launching the child, so that no test has to assume
    // how long that takes
    static Process startStubbornProcess(File directory, File ready, File spawn)
    throws Exception {
        var source = new File(directory, "Stubborn.java");
        FileUtils.writeString("""
            public class Stubborn {
                public static void main(String[] arguments)
                throws Exception {
                    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                        try {
                            Thread.sleep(60000);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }));
                    if (arguments.length == 1) {
                        Thread.sleep(60000);
                        return;
                    }
                    new java.io.File(arguments[3]).createNewFile();
                    var spawn = new java.io.File(arguments[0]);
                    while (!spawn.exists()) {
                        Thread.sleep(20);
                    }
                    new ProcessBuilder(arguments[1], "-cp", arguments[2], "Stubborn", "child").start();
                    Thread.sleep(60000);
                }
            }
            """, source);
        var classes = new File(directory, "stubborn");
        var compile_operation = new CompileOperation()
            .buildMainDirectory(classes)
            .mainSourceFiles(List.of(source));
        compile_operation.execute();

        var java = new File(new File(System.getProperty("java.home"), "bin"), "java").getAbsolutePath();
        return new ProcessBuilder(java, "-cp", classes.getAbsolutePath(), "Stubborn",
            spawn.getAbsolutePath(), java, classes.getAbsolutePath(), ready.getAbsolutePath()).start();
    }

    static File compileStubReloader(File directory)
    throws Exception {
        var source = new File(directory, "Reloader.java");
        FileUtils.writeString("""
            package rife.engine;
            public class Reloader {
                public static void main(String[] args)
                throws Exception {
                    System.out.println("reloader " + String.join(" ", args));
                    var stop = new java.io.File(System.getProperty("stop"));
                    while (!stop.exists()) {
                        Thread.sleep(50);
                    }
                    System.exit(Integer.parseInt(System.getProperty("code", "0")));
                }
            }
            """, source);
        var classes = new File(directory, "classes");
        var compile_operation = new CompileOperation()
            .buildMainDirectory(classes)
            .mainSourceFiles(List.of(source));
        compile_operation.execute();
        assertTrue(compile_operation.diagnostics().isEmpty());
        return classes;
    }

    static DevOperation stubbedOperation(File classes, File stop, String code, StringBuilder output) {
        return new DevOperation()
            .javaOptions(List.of("-Dstop=" + stop.getAbsolutePath(), "-Dcode=" + code))
            .classpath(List.of(classes.getAbsolutePath()))
            .mainClass("com.example.AppSite")
            .runOptions("8080")
            .outputProcessor(s -> {
                synchronized (output) {
                    output.append(s);
                }
                return true;
            });
    }

    static void await(String reason, BooleanSupplier condition)
    throws InterruptedException {
        var deadline = System.currentTimeMillis() + 20000;
        while (!condition.getAsBoolean()) {
            assertTrue(System.currentTimeMillis() < deadline, reason);
            Thread.sleep(50);
        }
    }

    @Test
    void testExecutePassesTheExitStatusOn()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var classes = compileStubReloader(work_directory);
            var stop = new File(work_directory, "stop");
            FileUtils.writeString("", stop);

            var output = new StringBuilder();
            stubbedOperation(classes, stop, "0", output).execute();
            assertEquals("reloader com.example.AppSite 8080", output.toString());

            var exception = assertThrows(ExitStatusException.class, () -> stubbedOperation(classes, stop, "3", new StringBuilder()).execute());
            assertEquals(3, exception.getExitStatus());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testExecuteStopsWhenTheFirstCompilationFails()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var classes = compileStubReloader(work_directory);
            var stop = new File(work_directory, "stop");
            FileUtils.writeString("", stop);

            var output = new StringBuilder();
            var operation = stubbedOperation(classes, stop, "0", output)
                .compileOperation(() -> new CompileOperation() {
                    public void execute()
                    throws ExitStatusException {
                        throw new ExitStatusException(ExitStatusException.EXIT_FAILURE);
                    }
                });
            assertThrows(ExitStatusException.class, operation::execute);
            assertEquals("", output.toString(), "the application isn't started when its sources don't compile");
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testExecuteCompilesOnceAfterSourcesChange()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        var err = System.err;
        var errors = new ByteArrayOutputStream();
        System.setErr(new PrintStream(errors, true));
        try {
            var classes = compileStubReloader(work_directory);
            var stop = new File(work_directory, "stop");
            var sources = new File(work_directory, "src");
            sources.mkdirs();
            FileUtils.writeString("class A {}", new File(sources, "A.java"));

            var compilations = new AtomicInteger();
            var output = new StringBuilder();
            var operation = stubbedOperation(classes, stop, "0", output)
                .sourceDirectories(List.of(sources))
                .compileOperation(() -> new CompileOperation() {
                    public void execute()
                    throws ExitStatusException {
                        if (compilations.incrementAndGet() == 2) {
                            throw new ExitStatusException(ExitStatusException.EXIT_FAILURE);
                        }
                    }
                });

            var failure = new AtomicReference<Throwable>();
            var runner = new Thread(() -> {
                try {
                    operation.execute();
                } catch (Throwable e) {
                    failure.set(e);
                }
            });
            runner.start();
            try {
                await("the sources compile before the application starts", () -> output.toString().startsWith("reloader"));
                assertEquals(1, compilations.get());

                FileUtils.writeString("class A { int a; }", new File(sources, "A.java"));
                Thread.sleep(100);
                FileUtils.writeString("class B {}", new File(sources, "B.java"));
                await("changed sources are compiled", () -> compilations.get() == 2);
                Thread.sleep(2000);
                assertEquals(2, compilations.get(), "a batch of changes compiles once");
                assertTrue(errors.toString().contains("The compilation failed, the application isn't restarted until the sources compile again."), errors.toString());

                new File(sources, "B.java").delete();
                await("deleted sources are compiled", () -> compilations.get() == 3);
            } finally {
                FileUtils.writeString("", stop);
                runner.join(20000);
            }
            assertFalse(runner.isAlive());
            assertNull(failure.get());
        } finally {
            System.setErr(err);
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testCommandListOnlyPassesTheTriggerFileWhenItsCompiled()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var trigger = new File(work_directory, DevOperation.TRIGGER_FILE_NAME);
            var operation = new DevOperation()
                .workDirectory(work_directory)
                .mainClass("com.example.AppSite")
                .triggerFile(trigger);
            assertFalse(operation.usesTriggerFile(), "the reloader watches the class files when nothing compiles");
            assertFalse(operation.executeConstructProcessCommandList().stream()
                .anyMatch(a -> a.startsWith("-D" + DevOperation.RELOAD_TRIGGER_PROPERTY)));

            operation.compileOperation(CompileOperation::new);
            assertTrue(operation.usesTriggerFile());
            assertTrue(operation.executeConstructProcessCommandList()
                .contains("-D" + DevOperation.RELOAD_TRIGGER_PROPERTY + "=" + trigger.getAbsolutePath()));

            assertFalse(operation.triggerFile(null).usesTriggerFile());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testFromProjectTriggersFromTheBuildDirectory()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var project = testProject(work_directory, new ArrayList<>());
            var operation = new DevOperation().fromProject(project);

            assertEquals(new File(project.buildDirectory(), DevOperation.TRIGGER_FILE_NAME), operation.triggerFile());
            assertTrue(operation.usesTriggerFile());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testFromProjectKeepsAConfiguredCompilation()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var project = testProject(work_directory, new ArrayList<>());
            Supplier<CompileOperation> compilation = CompileOperation::new;
            var operation = new DevOperation().compileOperation(compilation).fromProject(project);

            assertSame(compilation, operation.compileOperation());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testFromProjectKeepsAConfiguredTriggerFile()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var project = testProject(work_directory, new ArrayList<>());
            var trigger = new File(work_directory, "elsewhere");
            var operation = new DevOperation().triggerFile(trigger).fromProject(project);

            assertEquals(trigger, operation.triggerFile());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testFromProjectCompilesWithTheProjectConfiguration()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var project = testProject(work_directory, new ArrayList<>());
            project.compileOperation()
                .compileMainClasspath("extra.jar")
                .mainSourceDirectories(new File(work_directory, "generated"))
                .compileOptions(List.of("-nowarn"));

            var operation = new DevOperation().fromProject(project).compileOperation().get();
            assertTrue(operation.compileMainClasspath().contains("extra.jar"));
            assertTrue(operation.mainSourceDirectories().contains(new File(work_directory, "generated")));
            assertTrue(operation.compileOptions().contains("-nowarn"));
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testFromProjectCompilesWithoutTheSourcesThatWereDeleted()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var project = testProject(work_directory, new ArrayList<>());
            var sources = project.srcMainJavaDirectory();
            assertTrue(sources.mkdirs());
            var gone = new File(sources, "Gone.java");
            FileUtils.writeString("public class Gone {}", gone);
            FileUtils.writeString("public class Stays {}", new File(sources, "Stays.java"));

            // ./bld compile dev enumerates the sources before the dev command runs
            project.compileOperation().fromProject(project);
            assertTrue(project.compileOperation().mainSourceFiles().contains(gone));

            assertTrue(gone.delete());

            var compilation = new DevOperation().silent(true).fromProject(project).compileOperation().get();
            compilation.verbose(true);
            var out = System.out;
            var reported = new ByteArrayOutputStream();
            System.setOut(new PrintStream(reported, true));
            try {
                compilation.execute();
            } finally {
                System.setOut(out);
            }

            // the source that stays is on the enumerated list and on the frozen one
            assertTrue(new File(project.buildMainDirectory(), "Stays.class").isFile());
            assertTrue(reported.toString().contains("Skipped main source file '" + gone.getAbsolutePath() + "' that isn't there"), reported.toString());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testTouchingTheTriggerFileCreatesItAndMovesItsTime()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var trigger = new File(new File(work_directory, "build"), DevOperation.TRIGGER_FILE_NAME);
            var operation = new DevOperation().triggerFile(trigger);

            operation.touchTriggerFile();
            assertTrue(trigger.isFile(), "the directory of the trigger file is created too");

            var past = (System.currentTimeMillis() - 60000) / 1000 * 1000;
            assertTrue(trigger.setLastModified(past));
            operation.touchTriggerFile();
            assertTrue(trigger.lastModified() > past, "the trigger file that exists is touched");
            assertEquals(0, trigger.length(), "only the modification time of the trigger file moves");
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testExecuteOnlyTouchesTheTriggerFileAfterASuccessfulCompilation()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var classes = compileStubReloader(work_directory);
            var stop = new File(work_directory, "stop");
            var sources = new File(work_directory, "src");
            sources.mkdirs();
            var source = new File(sources, "A.java");
            FileUtils.writeString("class A {}", source);

            // the build directory doesn't exist yet, like on a first build
            var trigger = new File(new File(work_directory, "build"), DevOperation.TRIGGER_FILE_NAME);
            var compilations = new AtomicInteger();
            var fails = new AtomicBoolean();
            var output = new StringBuilder();
            var operation = stubbedOperation(classes, stop, "0", output)
                .sourceDirectories(List.of(sources))
                .triggerFile(trigger)
                .compileOperation(() -> new CompileOperation() {
                    public void execute()
                    throws ExitStatusException {
                        compilations.incrementAndGet();
                        if (fails.get()) {
                            throw new ExitStatusException(ExitStatusException.EXIT_FAILURE);
                        }
                    }
                });

            var failure = new AtomicReference<Throwable>();
            var runner = new Thread(() -> {
                try {
                    operation.execute();
                } catch (Throwable e) {
                    failure.set(e);
                }
            });
            runner.start();
            try {
                await("the sources compile before the application starts", () -> output.toString().startsWith("reloader"));
                assertTrue(trigger.isFile(), "the first compilation creates the trigger file");

                // a clean removes it while the application runs
                assertTrue(trigger.delete());
                fails.set(true);
                FileUtils.writeString("class A { int a; }", source);
                await("changed sources are compiled", () -> compilations.get() == 2);
                Thread.sleep(1000);
                assertFalse(trigger.exists(), "a failed compilation leaves the trigger file alone");

                fails.set(false);
                FileUtils.writeString("class A { int a; int b; }", source);
                await("the trigger file is created again", trigger::isFile);
            } finally {
                FileUtils.writeString("", stop);
                runner.join(20000);
            }
            assertFalse(runner.isAlive());
            assertNull(failure.get());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testTheStalePrecompiledTemplatesAreRemovedBeforeTheCompilation()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var templates = new File(work_directory, "main");
            var stale = precompiledTemplate(templates, "html", "hello");

            // there is no compile operation, so the compilation returns right
            // away and only a cleanup ahead of that return can have removed it
            var operation = new DevOperation().templatesDirectory(templates);
            assertNull(operation.compileOperation());

            operation.compile(false);
            assertFalse(stale.exists(), "the stale precompiled template is removed");
            assertFalse(stale.getParentFile().exists(), "the folder of the type goes with it");
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testThePrecompiledTemplatesAreRemovedBeforeTheCompileOperationRuns()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var templates = new File(work_directory, "main");
            var template = precompiledTemplate(templates, "html", "hello");

            // a compile operation of a build file can precompile the templates
            // itself, and removing them after it ran would undo that
            var present = new AtomicBoolean(true);
            var operation = new DevOperation()
                .templatesDirectory(templates)
                .compileOperation(() -> new CompileOperation() {
                    public void execute() {
                        present.set(template.exists());
                    }
                });

            operation.compile(false);
            assertFalse(present.get(), "the precompiled templates are gone before the compilation runs");
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testEveryPrecompiledTemplateTypeIsRemoved()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var templates = new File(work_directory, "main");
            var precompiled = new ArrayList<File>();
            // a copied build directory brings the types of the project it came
            // from, and a type can be dropped from the build file while its
            // classes stay, so none of them is taken on trust
            for (var type : List.of("html", "xml", "svg", "txt", "sql", "json", "mycustomtype")) {
                precompiled.add(precompiledTemplate(templates, type, "hello"));
            }

            new DevOperation().templatesDirectory(templates).cleanPrecompiledTemplates();

            for (var template : precompiled) {
                assertFalse(template.exists(), template.getAbsolutePath());
            }
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testTheClassesOutsideThePrecompiledTemplatesAreKept()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var templates = new File(work_directory, "main");
            var template = precompiledTemplate(templates, "html", "hello");
            var application = new File(templates, "hello/AppSite.class");
            application.getParentFile().mkdirs();
            FileUtils.writeString("", application);
            var beside = new File(templates, "rife/template/Beside.class");
            beside.getParentFile().mkdirs();
            FileUtils.writeString("", beside);

            new DevOperation().templatesDirectory(templates).cleanPrecompiledTemplates();

            assertFalse(template.exists(), "the precompiled template is removed");
            assertTrue(application.isFile(), "a class of the application is kept");
            assertTrue(beside.isFile(), "a class in the template package itself is kept");
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testThereAreNoPrecompiledTemplatesToRemoveWithoutADirectory()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            // a build file can leave the directory unprovided, and a first
            // build has neither the directory nor the template package in it.
            // The unprovided case only pins that nothing throws, since what
            // the guard prevents is a template package relative to the
            // working directory of the JVM
            assertNull(new DevOperation().templatesDirectory());
            new DevOperation().cleanPrecompiledTemplates();
            new DevOperation().templatesDirectory(new File(work_directory, "absent")).cleanPrecompiledTemplates();
            new DevOperation().templatesDirectory(work_directory).cleanPrecompiledTemplates();
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    void testFromProjectTakesTheTemplatesDirectoryOfTheProject()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var project = new WebProject() {
                {
                    workDirectory = work_directory;
                    pkg = "test.pkg";
                    name = "test";
                    mainClass = "test.pkg.AppSite";
                    version = version(0, 0, 1);
                }

                public List<String> arguments() {
                    return new ArrayList<>();
                }
            };

            assertEquals(project.buildTemplatesDirectory(),
                new DevOperation().fromProject(project).templatesDirectory());

            // a directory that the build file provides is kept
            var provided = new File(work_directory, "provided");
            assertEquals(provided,
                new DevOperation().templatesDirectory(provided).fromProject(project).templatesDirectory());
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testThePrecompiledTemplatesThatCantBeRemovedAreReported()
    throws Exception {
        var work_directory = Files.createTempDirectory("test").toFile();
        try {
            var templates = new File(work_directory, "main");
            var template = precompiledTemplate(templates, "html", "hello");
            var type = template.getParentFile();
            // a folder that can't be written to keeps the class inside it,
            // except for root, which removes it anyway
            assumeFalse("root".equals(System.getProperty("user.name")));
            assertTrue(type.setWritable(false));

            var out = new ByteArrayOutputStream();
            var err = new ByteArrayOutputStream();
            var original_out = System.out;
            var original_err = System.err;
            try {
                System.setOut(new PrintStream(out));
                System.setErr(new PrintStream(err));
                new DevOperation().verbose(true).templatesDirectory(templates).cleanPrecompiledTemplates();
            } finally {
                System.setOut(original_out);
                System.setErr(original_err);
                type.setWritable(true);
            }

            assertTrue(template.isFile(), "the removal really didn't happen");
            assertTrue(err.toString().contains("Couldn't remove the precompiled templates in '" + type.getAbsolutePath() + "'."), err.toString());
            assertFalse(out.toString().contains("Removed"), "nothing was removed, so nothing says it was");
        } finally {
            FileUtils.deleteDirectory(work_directory);
        }
    }

    private static File precompiledTemplate(File templates, String type, String name)
    throws Exception {
        var template = new File(templates, "rife/template/" + type + "/" + name + ".class");
        template.getParentFile().mkdirs();
        FileUtils.writeString("", template);
        return template;
    }
}
