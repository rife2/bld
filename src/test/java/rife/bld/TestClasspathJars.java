/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import rife.bld.dependencies.*;
import rife.bld.dependencies.Module;
import rife.bld.operations.AbstractProcessOperation;
import rife.bld.operations.DownloadOperation;
import rife.bld.wrapper.WrapperExtensionResolver;
import rife.tools.FileUtils;

import javax.tools.ToolProvider;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static rife.bld.dependencies.Scope.*;

public class TestClasspathJars {
    static class JarsProject extends Project {
        JarsProject(File tmp, Repository repository) {
            workDirectory = tmp;
            pkg = "test.pkg";
            name = "jars_project";
            version = new VersionNumber(0, 0, 1);
            repositories = List.of(repository);
        }
    }

    @Test
    void testDependencyClasspathJarsTransitives() throws Exception {
        // only the tool and its own transitive tree is returned, the
        // other dependencies that share the scope directory are not
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.1.0")),
            "liba:1.1.0", pom("liba", "1.1.0", dependency("libb", "2.0.0")),
            "libb:2.0.0", pom("libb", "2.0.0", ""),
            "other:3.0.0", pom("other", "3.0.0", dependency("othersub", "1.0.0")),
            "othersub:1.0.0", pom("othersub", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(provided)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "other", new VersionNumber(3, 0, 0)));

            var jars = project.dependencyClasspathJars(provided, "com.example", "tool");
            assertEquals(List.of("tool-1.0.0.jar", "liba-1.1.0.jar", "libb-2.0.0.jar"),
                jars.stream().map(File::getName).toList());
            for (var jar : jars) {
                assertEquals(project.libProvidedDirectory(), jar.getParentFile());
            }
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsScopeDirectories() throws Exception {
        // the files are mapped into the lib directory of the scope the
        // dependency is declared in, the runtime scope is the exception
        // since its download leaves out what the compile scope holds
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            for (var scope : List.of(compile, provided, runtime, standalone, test)) {
                project.dependencies().scope(scope)
                    .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            }

            var scopes = List.of(compile, provided, runtime, test);
            var cold = new EnumMap<Scope, List<File>>(Scope.class);
            for (var scope : scopes) {
                cold.put(scope, materialize(project.dependencyClasspathJars(scope, "com.example", "tool")));
            }
            assertEquals(project.libCompileDirectory(), cold.get(compile).get(0).getParentFile());
            assertEquals(project.libProvidedDirectory(), cold.get(provided).get(0).getParentFile());
            assertEquals(project.libCompileDirectory(), cold.get(runtime).get(0).getParentFile());
            assertEquals(project.libTestDirectory(), cold.get(test).get(0).getParentFile());

            // a scope without a lib directory has nothing transferred into it
            var exception = assertThrows(IllegalArgumentException.class,
                () -> project.dependencyClasspathJars(standalone, "com.example", "tool"));
            assertTrue(exception.getMessage().contains("no lib directory"));

            // the cached lookups rebuild the same files
            var fresh = new JarsProject(tmp, serverRepository(server));
            for (var scope : List.of(compile, provided, runtime, standalone, test)) {
                fresh.dependencies().scope(scope)
                    .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            }
            for (var scope : scopes) {
                assertEquals(cold.get(scope), fresh.dependencyClasspathJars(scope, "com.example", "tool"));
                assertEquals("tool-1.0.0.jar", fresh.dependencyClasspathJars(scope, "com.example", "tool").get(0).getName());
            }
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsRuntimeSharedWithCompile() throws Exception {
        // the compile scope raises the version of a transitive dependency
        // of a runtime tool, the runtime download leaves that artifact out
        // since the compile scope already holds it
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.0.0")),
            "other:1.0.0", pom("other", "1.0.0", dependency("liba", "2.0.0")),
            "liba:1.0.0", pom("liba", "1.0.0", ""),
            "liba:2.0.0", pom("liba", "2.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(compile)
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            project.dependencies().scope(runtime)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));

            var jars = materialize(project.dependencyClasspathJars(runtime, "com.example", "tool"));
            assertEquals(List.of("tool-1.0.0.jar", "liba-2.0.0.jar"),
                jars.stream().map(File::getName).toList());
            assertEquals(List.of(project.libRuntimeDirectory(), project.libCompileDirectory()),
                jars.stream().map(File::getParentFile).toList());

            // the cached lookup rebuilds the same files
            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(compile)
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            fresh.dependencies().scope(runtime)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(jars, fresh.dependencyClasspathJars(runtime, "com.example", "tool"));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsUndeclared() throws Exception {
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, new Repository("http://localhost:1/"));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));

            var exception = assertThrows(IllegalArgumentException.class,
                () -> project.dependencyClasspathJars(test, "com.example", "unknown"));
            assertTrue(exception.getMessage().contains("isn't declared in the test scope"));

            // declared in another scope doesn't count
            var exception2 = assertThrows(IllegalArgumentException.class,
                () -> project.dependencyClasspathJars(compile, "com.example", "tool"));
            assertTrue(exception2.getMessage().contains("isn't declared in the compile scope"));
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testVersionResolutionAppliesBoms() throws Exception {
        // the version resolution accessor produces the same resolution
        // the build uses for a scope, including the BOMs effective for it
        var server = createArtifactServer(Map.of(
            "bom1:1.0.0", bomPom("bom1", "1.0.0", dependency("liba", "1.4.0"))));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Bom("com.example", "bom1", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "liba"));

            var resolution = project.versionResolution(test);
            assertEquals(new VersionNumber(1, 4, 0), resolution.overrideVersion(new Dependency("com.example", "liba")));

            // the compile scope doesn't declare the BOM, nothing is managed there
            assertEquals(VersionNumber.UNKNOWN, project.versionResolution(compile).overrideVersion(new Dependency("com.example", "liba")));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsTransitiveTool() throws Exception {
        // the tool isn't declared as an extension itself, it's brought in
        // transitively by one, its version comes from the resolved set
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependency("tool", "1.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.1.0")),
            "liba:1.1.0", pom("liba", "1.1.0", ""),
            "ext2:1.0.0", pom("ext2", "1.0.0", dependency("unrelated", "2.0.0")),
            "unrelated:2.0.0", pom("unrelated", "2.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0,com.example:ext2:1.0.0");

            var jars = project.extensionClasspathJars("com.example", "tool");
            assertEquals(List.of("tool-1.0.0.jar", "liba-1.1.0.jar"),
                jars.stream().map(File::getName).toList());
            for (var jar : jars) {
                assertEquals(project.libBldDirectory(), jar.getParentFile());
            }
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsConflictingVersions() throws Exception {
        // two extensions pull different versions of a shared dependency,
        // the returned jar matches the version that resolution picked and
        // that is actually on disk
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependency("shared", "1.0.0")),
            "ext2:1.0.0", pom("ext2", "1.0.0", dependency("shared", "2.0.0")),
            "shared:1.0.0", pom("shared", "1.0.0", ""),
            "shared:2.0.0", pom("shared", "2.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));

            // dependency resolution keeps the highest version of a
            // conflicting dependency, independent of declaration order
            writeWrapperProperties(project, server, "com.example:ext:1.0.0,com.example:ext2:1.0.0");
            var jars = project.extensionClasspathJars("com.example", "shared");
            assertEquals(List.of("shared-2.0.0.jar"), jars.stream().map(File::getName).toList());

            writeWrapperProperties(project, server, "com.example:ext2:1.0.0,com.example:ext:1.0.0");
            var jars_reversed = project.extensionClasspathJars("com.example", "shared");
            assertEquals(List.of("shared-2.0.0.jar"), jars_reversed.stream().map(File::getName).toList());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsUnknown() throws Exception {
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");

            var exception = assertThrows(IllegalArgumentException.class,
                () -> project.extensionClasspathJars("com.example", "unknown"));
            assertTrue(exception.getMessage().contains("isn't part of the extensions"));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    static class ToolOperation extends AbstractProcessOperation<ToolOperation> {
        BaseProject project_;
        final List<String> output_ = new ArrayList<>();

        ToolOperation() {
            outputProcessor(line -> {
                output_.add(line);
                return true;
            });
        }

        @Override
        protected List<String> executeConstructProcessCommandList() {
            final List<String> args = new ArrayList<>();
            args.add("java");
            args.add("-cp");
            args.add(project_.dependencyClasspathJars(provided, "com.example", "tool").stream()
                .map(File::getAbsolutePath).collect(Collectors.joining(File.pathSeparator)));
            args.add("com.example.tool.ToolMain");
            return args;
        }

        @Override
        public ToolOperation fromProject(BaseProject project) {
            project_ = project;
            return this;
        }
    }

    @Test
    void testLaunchToolWithIsolatedClasspath() throws Exception {
        // Erik's use case end to end: an extension operation launches an
        // external tool in its own JVM with a classpath of just the tool
        // and its transitive dependencies, while another dependency that
        // shares the same lib directory stays off the classpath
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.1.0")),
            "liba:1.1.0", pom("liba", "1.1.0", ""),
            "other:3.0.0", pom("other", "3.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            // build real jars: the tool needs its transitive dependency to
            // run and probes whether the decoy leaked onto its classpath
            var src = new File(tmp, "src");
            src.mkdirs();
            var liba_src = new File(src, "LibA.java");
            FileUtils.writeString("""
                package com.example.liba;
                public class LibA {
                    public static String marker() { return "liba-ok"; }
                }""", liba_src);
            var tool_src = new File(src, "ToolMain.java");
            FileUtils.writeString("""
                package com.example.tool;
                import com.example.liba.LibA;
                public class ToolMain {
                    public static void main(String[] args) {
                        System.out.println("marker=" + LibA.marker());
                        try {
                            Class.forName("com.example.decoy.Decoy");
                            System.out.println("decoy=present");
                        } catch (ClassNotFoundException e) {
                            System.out.println("decoy=absent");
                        }
                    }
                }""", tool_src);
            var decoy_src = new File(src, "Decoy.java");
            FileUtils.writeString("""
                package com.example.decoy;
                public class Decoy {
                }""", decoy_src);

            var liba_classes = compile(new File(tmp, "classes_liba"), null, liba_src);
            var tool_classes = compile(new File(tmp, "classes_tool"), liba_classes.getAbsolutePath(), tool_src);
            var decoy_classes = compile(new File(tmp, "classes_decoy"), null, decoy_src);

            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(provided)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "other", new VersionNumber(3, 0, 0)));

            // put the jars where a download would have written them
            var lib_provided = project.libProvidedDirectory();
            lib_provided.mkdirs();
            createJar(tool_classes, new File(lib_provided, "tool-1.0.0.jar"));
            createJar(liba_classes, new File(lib_provided, "liba-1.1.0.jar"));
            createJar(decoy_classes, new File(lib_provided, "other-3.0.0.jar"));

            var operation = new ToolOperation().fromProject(project);
            operation.execute();

            // the transitive dependency was on the classpath, the decoy wasn't
            assertTrue(operation.output_.contains("marker=liba-ok"), operation.output_.toString());
            assertTrue(operation.output_.contains("decoy=absent"), operation.output_.toString());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsCompileRuntimeTransitive() throws Exception {
        // the compile download only follows compile scoped transitives, a
        // runtime one of a compile dependency is transferred by the
        // runtime download instead
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", scopedDependency("libr", "1.0.0", "runtime")),
            "libr:1.0.0", pom("libr", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(compile)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));

            var jars = materialize(project.dependencyClasspathJars(compile, "com.example", "tool"));
            assertEquals(List.of("tool-1.0.0.jar", "libr-1.0.0.jar"),
                jars.stream().map(File::getName).toList());
            assertEquals(List.of(project.libCompileDirectory(), project.libRuntimeDirectory()),
                jars.stream().map(File::getParentFile).toList());
            var stored = FileUtils.readString(new File(project.libBldDirectory(), BldCache.BLD_CACHE));
            assertTrue(stored.contains("ctool-1.0.0.jar"));
            assertTrue(stored.contains("rlibr-1.0.0.jar"));

            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(compile)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(jars, fresh.dependencyClasspathJars(compile, "com.example", "tool"));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsModuleReachedAsJar() throws Exception {
        // the artifact is a module through the declaration that the
        // download used, the tree walk of another dependency reaches it as
        // a plain jar, the file is the one in the modules directory
        var server = createArtifactServer(Map.of(
            "mod:1.0.0", pom("mod", "1.0.0", ""),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("mod", "1.0.0"))));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));

            var jars = materialize(project.dependencyClasspathJars(test, "com.example", "tool"));
            assertEquals(List.of("tool-1.0.0.jar", "mod-1.0.0.jar"),
                jars.stream().map(File::getName).toList());
            assertEquals(List.of(project.libTestDirectory(), project.libTestModulesDirectory()),
                jars.stream().map(File::getParentFile).toList());

            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(test)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(jars, fresh.dependencyClasspathJars(test, "com.example", "tool"));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsWithoutDeclaredVersion() throws Exception {
        // a dependency declared without a version takes part in the
        // resolution of the scope like any other, the tree walk of another
        // dependency has to end up at the artifact that was transferred
        var server = createArtifactServer(Map.of(
            "liba:1.0.0", pom("liba", "1.0.0", ""),
            "liba:2.0.0", pom("liba", "2.0.0", ""),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.0.0"))));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "liba"))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            var jars = project.dependencyClasspathJars(test, "com.example", "tool");
            assertEquals(List.of("tool-1.0.0.jar", "liba-1.0.0.jar"),
                jars.stream().map(File::getName).toList());
            assertEquals(List.of("liba-1.0.0.jar"),
                project.dependencyClasspathJars(test, "com.example", "liba").stream().map(File::getName).toList());
            for (var jar : jars) {
                assertTrue(jar.exists(), jar.toString());
            }
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsMatchTheDownload() throws Exception {
        // the files of every declared dependency of the compile and
        // runtime scopes are the artifacts that the download wrote, across
        // a raised version, a runtime scoped transitive and a module
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.0.0") + scopedDependency("libr", "1.0.0", "runtime")),
            "other:1.0.0", pom("other", "1.0.0", dependency("liba", "2.0.0") + dependency("mod", "1.0.0")),
            "liba:1.0.0", pom("liba", "1.0.0", ""),
            "liba:2.0.0", pom("liba", "2.0.0", ""),
            "libr:1.0.0", pom("libr", "1.0.0", ""),
            "mod:1.0.0", pom("mod", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(compile)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            project.dependencies().scope(runtime)
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            for (var scope : List.of(compile, runtime)) {
                for (var declared : project.dependencies().scope(scope)) {
                    var jars = project.dependencyClasspathJars(scope, declared);
                    assertFalse(jars.isEmpty());
                    for (var jar : jars) {
                        assertTrue(jar.exists(), scope + " " + declared + " -> " + jar);
                    }
                }
            }

            // and the cached entries point at the same files
            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(compile)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            fresh.dependencies().scope(runtime)
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            assertEquals(project.dependencyClasspathJars(compile, "com.example", "tool"),
                fresh.dependencyClasspathJars(compile, "com.example", "tool"));
            assertEquals(project.dependencyClasspathJars(runtime, "com.example", "other"),
                fresh.dependencyClasspathJars(runtime, "com.example", "other"));
            var module = new Module("com.example", "mod");
            assertEquals(List.of(project.libCompileModulesDirectory()),
                project.dependencyClasspathJars(compile, module).stream().map(File::getParentFile).toList());
            assertEquals(project.dependencyClasspathJars(compile, module),
                fresh.dependencyClasspathJars(compile, module));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsDiscardedByATransfer() throws Exception {
        // a transfer can add an artifact to a tree without changing the
        // declarations the stored names were resolved from
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));

            var jars = materialize(project.dependencyClasspathJars(test, "com.example", "tool"));
            var settled = settledRequests(requests);

            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(jars, fresh.dependencyClasspathJars(test, "com.example", "tool"));
            assertEquals(settled, requests.get());

            var cache = new BldCache(project.libBldDirectory(), new VersionResolution(project.properties()));
            cache.clearCachedDependencyClasspaths();
            cache.writeCache();

            var after = new JarsProject(tmp, serverRepository(server));
            after.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(jars, after.dependencyClasspathJars(test, "com.example", "tool"));
            assertTrue(requests.get() > settled);
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsWithoutBld() throws Exception {
        // the wrapper doesn't transfer bld itself, it already runs the build
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", bldDependency("3.0.1")),
            "bld:3.0.1", bldPom("3.0.1")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");

            assertEquals(List.of("ext-1.0.0.jar"),
                project.extensionClasspathJars("com.example", "ext").stream().map(File::getName).toList());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsLegacyCacheEntriesIgnored() throws Exception {
        // entries stored under the old suffix are discarded instead of read
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));

            var cache_file = new File(project.libBldDirectory(), BldCache.BLD_CACHE);
            project.libBldDirectory().mkdirs();
            FileUtils.writeString("bld.dependencies.classpath.test.com.example\\:tool=tool-9.9.9.jar\n" +
                                  "bld.extensions.classpath.com.example\\:tool=tool-9.9.9.jar\n", cache_file);

            assertEquals(List.of("tool-1.0.0.jar"),
                project.dependencyClasspathJars(test, "com.example", "tool").stream().map(File::getName).toList());
            var written = FileUtils.readString(cache_file);
            assertFalse(written.contains("classpath.test"));
            assertFalse(written.contains("extensions.classpath."));
            assertTrue(written.contains("classpath2.test"));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsBelowAnExcludedDependency() throws Exception {
        // libq is only reachable through libz, which the other declaration
        // excluded, the tree walk may not follow a dependency that no
        // transfer wrote
        var server = createArtifactServer(Map.of(
            "other:1.0.0", pom("other", "1.0.0", dependencyExcluding("lib", "2.0.0", "libz") + dependency("libq", "1.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("lib", "1.0.0")),
            "lib:1.0.0", pom("lib", "1.0.0", ""),
            "lib:2.0.0", pom("lib", "2.0.0", dependency("libz", "1.0.0")),
            "libz:1.0.0", pom("libz", "1.0.0", dependency("libq", "1.0.0")),
            "libq:1.0.0", pom("libq", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            assertEquals(List.of("tool-1.0.0.jar", "lib-2.0.0.jar"),
                project.dependencyClasspathJars(test, "com.example", "tool").stream().map(File::getName).toList());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsExclusionOfAnotherExtensionDoesntApply() throws Exception {
        // the exclusion belongs to the edge that ext declared, the tree of
        // lib itself keeps libz, which another extension transferred
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependencyExcluding("lib", "2.0.0", "libz")),
            "ext2:1.0.0", pom("ext2", "1.0.0", dependency("lib", "1.0.0")),
            "lib:1.0.0", pom("lib", "1.0.0", dependency("libz", "1.0.0")),
            "lib:2.0.0", pom("lib", "2.0.0", dependency("libz", "1.0.0")),
            "libz:1.0.0", pom("libz", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0,com.example:ext2:1.0.0");

            assertEquals(List.of("lib-2.0.0.jar", "libz-1.0.0.jar"),
                project.extensionClasspathJars("com.example", "lib").stream().map(File::getName).toList());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsExcludedByAnotherDeclaration() throws Exception {
        // the other declaration excludes libz from the version of lib that
        // the resolution keeps, so libz was never transferred, the tree
        // walk of tool reaches it through that raised version
        var server = createArtifactServer(Map.of(
            "other:1.0.0", pom("other", "1.0.0", dependencyExcluding("lib", "2.0.0", "libz")),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("lib", "1.0.0")),
            "lib:1.0.0", pom("lib", "1.0.0", ""),
            "lib:2.0.0", pom("lib", "2.0.0", dependency("libz", "1.0.0")),
            "libz:1.0.0", pom("libz", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            var jars = project.dependencyClasspathJars(test, "com.example", "tool");
            assertEquals(List.of("tool-1.0.0.jar", "lib-2.0.0.jar"),
                jars.stream().map(File::getName).toList());
            for (var jar : jars) {
                assertTrue(jar.exists(), jar.toString());
            }

            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(test)
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(jars, fresh.dependencyClasspathJars(test, "com.example", "tool"));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsClassifierKeepsItsTree() throws Exception {
        // the scope holds the agent twice, as a classifier and as a plain
        // jar of another version, each tree is the one of its own pom
        var server = createArtifactServer(Map.of(
            "agent:1.0.0", pom("agent", "1.0.0", dependency("liba", "1.1.0")),
            "agent:2.0.0", pom("agent", "2.0.0", dependency("libb", "2.0.0")),
            "other:1.0.0", pom("other", "1.0.0", dependency("agent", "2.0.0")),
            "liba:1.1.0", pom("liba", "1.1.0", ""),
            "libb:2.0.0", pom("libb", "2.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "agent", new VersionNumber(1, 0, 0), "runtime"))
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            var agent_jars = project.dependencyClasspathJars(test, new Dependency("com.example", "agent", null, "runtime"));
            assertEquals(List.of("agent-1.0.0-runtime.jar", "liba-1.1.0.jar"),
                agent_jars.stream().map(File::getName).toList());
            var other_jars = project.dependencyClasspathJars(test, "com.example", "other");
            assertEquals(List.of("other-1.0.0.jar", "agent-2.0.0.jar", "libb-2.0.0.jar"),
                other_jars.stream().map(File::getName).toList());
            for (var jar : agent_jars) {
                assertTrue(jar.exists(), jar.toString());
            }
            for (var jar : other_jars) {
                assertTrue(jar.exists(), jar.toString());
            }
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsRaisedVersionBringsItsTree() throws Exception {
        // the raised version of lib has a dependency that the version this
        // tree declares doesn't have, it was transferred with the scope
        var server = createArtifactServer(Map.of(
            "other:1.0.0", pom("other", "1.0.0", dependency("lib", "2.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("lib", "1.0.0")),
            "lib:1.0.0", pom("lib", "1.0.0", ""),
            "lib:2.0.0", pom("lib", "2.0.0", dependency("libz", "1.0.0")),
            "libz:1.0.0", pom("libz", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            var jars = project.dependencyClasspathJars(test, "com.example", "tool");
            assertEquals(List.of("tool-1.0.0.jar", "lib-2.0.0.jar", "libz-1.0.0.jar"),
                jars.stream().map(File::getName).toList());
            for (var jar : jars) {
                assertTrue(jar.exists(), jar.toString());
            }
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsRaisedVersionBringsItsTree() throws Exception {
        // another extension raises the version of liba, which brings a
        // dependency that the version the tool declares doesn't have
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependency("tool", "1.0.0")),
            "ext2:1.0.0", pom("ext2", "1.0.0", dependency("liba", "2.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.0.0")),
            "liba:1.0.0", pom("liba", "1.0.0", ""),
            "liba:2.0.0", pom("liba", "2.0.0", dependency("libq", "1.0.0")),
            "libq:1.0.0", pom("libq", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0,com.example:ext2:1.0.0");

            assertEquals(List.of("tool-1.0.0.jar", "liba-2.0.0.jar", "libq-1.0.0.jar"),
                project.extensionClasspathJars("com.example", "tool").stream().map(File::getName).toList());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsRaisedDependencyItself() throws Exception {
        // the resolution of the scope raised the version of the dependency
        // that is looked up, its tree is the one of the raised version
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", ""),
            "tool:2.0.0", pom("tool", "2.0.0", dependency("libz", "1.0.0")),
            "other:1.0.0", pom("other", "1.0.0", dependency("tool", "2.0.0")),
            "libz:1.0.0", pom("libz", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            var jars = project.dependencyClasspathJars(test, "com.example", "tool");
            assertEquals(List.of("tool-2.0.0.jar", "libz-1.0.0.jar"),
                jars.stream().map(File::getName).toList());
            for (var jar : jars) {
                assertTrue(jar.exists(), jar.toString());
            }
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsDiscardedByTheDownloadCommand() throws Exception {
        // the download writes the artifacts the stored names point at
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            var jars = materialize(project.dependencyClasspathJars(test, "com.example", "tool"));
            project.download();
            var settled = settledRequests(requests);

            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(jars, fresh.dependencyClasspathJars(test, "com.example", "tool"));
            assertTrue(requests.get() > settled);
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsDoesntSkipTheTransfer() throws Exception {
        // the lookup stores a hash of its own, the wrapper still has to
        // transfer the extension artifacts
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependency("tool", "1.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");

            project.extensionClasspathJars("com.example", "tool");
            assertFalse(new File(project.libBldDirectory(), "ext-1.0.0.jar").exists());

            new WrapperExtensionResolver(tmp, project.libBldDirectory(),
                new Properties(), new Properties(),
                List.of("http://localhost:" + server.getAddress().getPort() + "/"),
                List.of("com.example:ext:1.0.0"), false, false).updateExtensions();
            assertTrue(new File(project.libBldDirectory(), "ext-1.0.0.jar").exists());
            assertTrue(new File(project.libBldDirectory(), "tool-1.0.0.jar").exists());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsRuntimeModule() throws Exception {
        // a module of the runtime scope goes into its own modules directory
        var server = createArtifactServer(Map.of(
            "mod:1.0.0", pom("mod", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(runtime)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            var module = new Module("com.example", "mod");
            var jars = project.dependencyClasspathJars(runtime, module);
            assertEquals(List.of("mod-1.0.0.jar"), jars.stream().map(File::getName).toList());
            assertEquals(List.of(project.libRuntimeModulesDirectory()), jars.stream().map(File::getParentFile).toList());
            assertTrue(jars.get(0).exists());

            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(runtime)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            assertEquals(jars, fresh.dependencyClasspathJars(runtime, module));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsUnknownCacheMarker() throws Exception {
        // an entry of a bld that stored a directory this one doesn't know,
        // its marker is one this bld can't place so the lookup resolves
        // again
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            materialize(project.dependencyClasspathJars(test, "com.example", "tool"));

            var cache_file = new File(project.libBldDirectory(), BldCache.BLD_CACHE);
            FileUtils.writeString(FileUtils.readString(cache_file).replace("=stool-1.0.0.jar", "=xtool-1.0.0.jar"), cache_file);

            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            // the marker is one this bld can't place, so it resolves again
            var jars = fresh.dependencyClasspathJars(test, "com.example", "tool");
            assertEquals(List.of("tool-1.0.0.jar"), jars.stream().map(File::getName).toList());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsRestoredDeclarationsResolveAgain() throws Exception {
        // the entries of the previous declarations are discarded, they were
        // resolved out of a different set
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", ""),
            "other:1.0.0", pom("other", "1.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var first = new JarsProject(tmp, serverRepository(server));
            first.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            var jars = materialize(first.dependencyClasspathJars(test, "com.example", "tool"));

            var changed = new JarsProject(tmp, serverRepository(server));
            changed.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            changed.dependencyClasspathJars(test, "com.example", "other");
            var settled = settledRequests(requests);

            var restored = new JarsProject(tmp, serverRepository(server));
            restored.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(jars, restored.dependencyClasspathJars(test, "com.example", "tool"));
            assertTrue(requests.get() > settled);
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsExcludedByAnotherExtension() throws Exception {
        // the other extension excludes libz from the version of lib that
        // the resolution keeps, so libz was never transferred
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependencyExcluding("lib", "2.0.0", "libz")),
            "ext2:1.0.0", pom("ext2", "1.0.0", dependency("tool", "1.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("lib", "1.0.0")),
            "lib:1.0.0", pom("lib", "1.0.0", ""),
            "lib:2.0.0", pom("lib", "2.0.0", dependency("libz", "1.0.0")),
            "libz:1.0.0", pom("libz", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0,com.example:ext2:1.0.0");

            assertEquals(List.of("tool-1.0.0.jar", "lib-2.0.0.jar"),
                project.extensionClasspathJars("com.example", "tool").stream().map(File::getName).toList());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsLeavesNoTemporaryCache() throws Exception {
        // the cache is written through a temp file next to it
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", ""),
            "other:1.0.0", pom("other", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            materialize(project.dependencyClasspathJars(test, "com.example", "tool"));

            var cache_path = new File(project.libBldDirectory(), BldCache.BLD_CACHE).toPath();
            var written = Files.readAttributes(cache_path, java.nio.file.attribute.BasicFileAttributes.class).fileKey();
            materialize(project.dependencyClasspathJars(test, "com.example", "other"));
            // the move puts a different file in place instead of writing
            // into the one that was there, Windows has no file key to tell
            // the two apart so there it stays unchecked
            if (written != null) {
                assertNotEquals(written, Files.readAttributes(cache_path, java.nio.file.attribute.BasicFileAttributes.class).fileKey());
            }
            assertEquals(List.of(BldCache.BLD_CACHE),
                Arrays.stream(project.libBldDirectory().list()).filter(name -> name.startsWith(BldCache.BLD_CACHE)).toList());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsDiscardedByThePurgeCommand() throws Exception {
        // the purge deletes artifacts that the stored names point at
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            project.dependencyClasspathJars(test, "com.example", "tool");
            var cache_file = new File(project.libBldDirectory(), BldCache.BLD_CACHE);
            assertTrue(FileUtils.readString(cache_file).contains("classpath2"));

            project.purge();
            assertFalse(FileUtils.readString(cache_file).contains("classpath2"));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsKeptByAnOfflineCommand() throws Exception {
        // an offline command transfers and deletes nothing, the stored
        // names are the only thing that can answer a lookup
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            materialize(project.dependencyClasspathJars(test, "com.example", "tool"));
            var cache_file = new File(project.libBldDirectory(), BldCache.BLD_CACHE);

            project.offline(true);
            project.download();
            project.purge();
            assertTrue(FileUtils.readString(cache_file).contains("classpath2"));

            server.stop(0);
            var offline = new JarsProject(tmp, serverRepository(server));
            offline.offline(true);
            offline.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(List.of("tool-1.0.0.jar"),
                offline.dependencyClasspathJars(test, "com.example", "tool").stream().map(File::getName).toList());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsTellsGroupsApart() throws Exception {
        // two groups publish the same artifact, each tree is its own
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.0.0")),
            "liba:1.0.0", pom("liba", "1.0.0", ""),
            "com.other:tool:2.0.0", groupPom("com.other", "tool", "2.0.0", groupDependency("com.other", "liba", "3.0.0")),
            "com.other:liba:3.0.0", groupPom("com.other", "liba", "3.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.other", "tool", new VersionNumber(2, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            var example_jars = project.dependencyClasspathJars(test, "com.example", "tool");
            assertEquals(List.of("tool-1.0.0.jar", "liba-1.0.0.jar"),
                example_jars.stream().map(File::getName).toList());
            var other_jars = project.dependencyClasspathJars(test, "com.other", "tool");
            assertEquals(List.of("tool-2.0.0.jar", "liba-3.0.0.jar"),
                other_jars.stream().map(File::getName).toList());
            for (var jar : example_jars) {
                assertTrue(jar.exists(), jar.toString());
            }
            for (var jar : other_jars) {
                assertTrue(jar.exists(), jar.toString());
            }
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsDiscardedByATransfer() throws Exception {
        // the wrapper transfers again for the same declarations when the
        // sources are added, which can replace the stored artifacts
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependency("tool", "1.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");
            var repositories = List.of("http://localhost:" + server.getAddress().getPort() + "/");
            var extensions = List.of("com.example:ext:1.0.0");
            new WrapperExtensionResolver(tmp, project.libBldDirectory(), new Properties(), new Properties(),
                repositories, extensions, false, false).updateExtensions();

            project.extensionClasspathJars("com.example", "tool");
            var cache_file = new File(project.libBldDirectory(), BldCache.BLD_CACHE);
            assertTrue(FileUtils.readString(cache_file).contains("classpath2"));

            new WrapperExtensionResolver(tmp, project.libBldDirectory(), new Properties(), new Properties(),
                repositories, extensions, true, false).updateExtensions();
            assertFalse(FileUtils.readString(cache_file).contains("classpath2"));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsStaleEntryIsSweptByANewHash() throws Exception {
        // the entries of another set of declarations are discarded, the
        // coordinate that isn't looked up again may not answer out of them
        var server = createArtifactServer(Map.of(
            "bom1:1.0.0", bomPom("bom1", "1.0.0", dependency("libb", "1.5.0")),
            "bom1:2.0.0", bomPom("bom1", "2.0.0", dependency("libb", "2.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("libb", "3.0.0")),
            "other:1.0.0", pom("other", "1.0.0", ""),
            "libb:1.5.0", pom("libb", "1.5.0", ""),
            "libb:2.0.0", pom("libb", "2.0.0", ""),
            "libb:3.0.0", pom("libb", "3.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var first = new JarsProject(tmp, serverRepository(server));
            first.dependencies().scope(test)
                .include(new Bom("com.example", "bom1", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            assertEquals(List.of("tool-1.0.0.jar", "libb-1.5.0.jar"),
                first.dependencyClasspathJars(test, "com.example", "tool").stream().map(File::getName).toList());

            // the changed BOM makes a new hash, stored while another
            // coordinate is looked up
            var changed = new JarsProject(tmp, serverRepository(server));
            changed.dependencies().scope(test)
                .include(new Bom("com.example", "bom1", new VersionNumber(2, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            changed.dependencyClasspathJars(test, "com.example", "other");

            var after = new JarsProject(tmp, serverRepository(server));
            after.dependencies().scope(test)
                .include(new Bom("com.example", "bom1", new VersionNumber(2, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            assertEquals(List.of("tool-1.0.0.jar", "libb-2.0.0.jar"),
                after.dependencyClasspathJars(test, "com.example", "tool").stream().map(File::getName).toList());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    /**
     * Creates the files of a classpath, a stored classpath is only used
     * while the artifacts it names are on disk.
     */
    static List<File> materialize(List<File> files) throws IOException {
        for (var file : files) {
            file.getParentFile().mkdirs();
            file.createNewFile();
        }
        return files;
    }

    @Test
    void testDependencyClasspathJarsSharedModulesDirectory() throws Exception {
        // the modules of the scope go next to the other artifacts, a module
        // and a plain jar are stored the same way
        var server = createArtifactServer(Map.of(
            "mod:1.0.0", pom("mod", "1.0.0", ""),
            "tool:1.0.0", pom("tool", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server)) {
                @Override
                public File libTestModulesDirectory() {
                    return libTestDirectory();
                }
            };
            project.dependencies().scope(test)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            var module_jars = project.dependencyClasspathJars(test, new Module("com.example", "mod"));
            var tool_jars = project.dependencyClasspathJars(test, "com.example", "tool");
            assertEquals(List.of(project.libTestDirectory()), module_jars.stream().map(File::getParentFile).toList());
            assertEquals(List.of(project.libTestDirectory()), tool_jars.stream().map(File::getParentFile).toList());

            // the entry of a plain jar stands for the directory of the
            // scope, whether or not the modules go into the same one
            var stored = FileUtils.readString(new File(project.libBldDirectory(), BldCache.BLD_CACHE));
            assertTrue(stored.contains("=stool-1.0.0.jar"), stored);
            assertTrue(stored.contains("=Smod-1.0.0.jar"), stored);
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsModuleSharesItsKey() throws Exception {
        // a module and a plain jar of the same artifact are one declaration
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "mod:1.0.0", pom("mod", "1.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            var jars = project.dependencyClasspathJars(test, new Module("com.example", "mod"));
            var settled = settledRequests(requests);

            // the plain coordinate reads the entry that the module stored
            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(test)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            assertEquals(jars, fresh.dependencyClasspathJars(test, new Dependency("com.example", "mod")));
            assertEquals(settled, requests.get());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsQuietCommandsKeepTheCacheFile() throws Exception {
        // a command that has nothing to discard may not touch the cache,
        // the timestamp of the file is what a build cache keys on
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            project.dependencyClasspathJars(test, "com.example", "tool");
            project.download();

            // the entries are gone now, the next command has nothing to do
            var cache_file = new File(project.libBldDirectory(), BldCache.BLD_CACHE);
            var stamp = cache_file.lastModified() - 5000;
            assertTrue(cache_file.setLastModified(stamp));
            project.download();
            assertEquals(stamp, cache_file.lastModified());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsHandlesAMangledCache() throws Exception {
        // a cache file that bld can't read is one it writes again, an entry
        // that holds a path is one to resolve again
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            var jars = materialize(project.dependencyClasspathJars(test, "com.example", "tool"));

            var cache_file = new File(project.libBldDirectory(), BldCache.BLD_CACHE);
            FileUtils.writeString(FileUtils.readString(cache_file).replace("=stool-1.0.0.jar", "=s../../../tool-1.0.0.jar"), cache_file);
            var escaped = new JarsProject(tmp, serverRepository(server));
            escaped.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(jars, escaped.dependencyClasspathJars(test, "com.example", "tool"));

            FileUtils.writeString("bld.dependencies.classpath2hash=\\uZZZZ\n", cache_file);
            var mangled = new JarsProject(tmp, serverRepository(server));
            mangled.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(jars, mangled.dependencyClasspathJars(test, "com.example", "tool"));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsCachedAcrossBothDirectories() throws Exception {
        // the entries of a compile lookup name four directories, the cached
        // read has to put every one of them back where the download wrote it
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", scopedDependency("libr", "1.0.0", "runtime")),
            "mod:1.0.0", pom("mod", "1.0.0", ""),
            "libr:1.0.0", pom("libr", "1.0.0", ""),
            "other:1.0.0", pom("other", "1.0.0", ""),
            "modr:1.0.0", pom("modr", "1.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(compile)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            project.dependencies().scope(runtime)
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)))
                .include(new Module("com.example", "modr", new VersionNumber(1, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            var jars = project.dependencyClasspathJars(compile, "com.example", "tool");
            var module_jars = project.dependencyClasspathJars(compile, new Module("com.example", "mod"));
            var runtime_jars = project.dependencyClasspathJars(runtime, new Module("com.example", "modr"));
            assertEquals(List.of(project.libCompileDirectory(), project.libRuntimeDirectory()),
                jars.stream().map(File::getParentFile).toList());
            assertEquals(List.of(project.libCompileModulesDirectory()),
                module_jars.stream().map(File::getParentFile).toList());
            assertEquals(List.of(project.libRuntimeModulesDirectory()),
                runtime_jars.stream().map(File::getParentFile).toList());
            for (var jar : jars) {
                assertTrue(jar.exists(), jar.toString());
            }
            for (var jar : module_jars) {
                assertTrue(jar.exists(), jar.toString());
            }
            for (var jar : runtime_jars) {
                assertTrue(jar.exists(), jar.toString());
            }
            var settled = settledRequests(requests);

            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(compile)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            fresh.dependencies().scope(runtime)
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)))
                .include(new Module("com.example", "modr", new VersionNumber(1, 0, 0)));
            assertEquals(jars, fresh.dependencyClasspathJars(compile, "com.example", "tool"));
            assertEquals(module_jars, fresh.dependencyClasspathJars(compile, new Module("com.example", "mod")));
            assertEquals(runtime_jars, fresh.dependencyClasspathJars(runtime, new Module("com.example", "modr")));
            assertEquals(settled, requests.get());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    /**
     * The jar files that a download left in the lib directories of a
     * project, which is what the classpaths of its dependencies may name.
     */
    static Set<File> transferredJars(JarsProject project) {
        var directories = new ArrayList<File>();
        for (var scope : List.of(compile, provided, runtime, standalone, test)) {
            directories.add(switch (scope) {
                case compile -> project.libCompileDirectory();
                case provided -> project.libProvidedDirectory();
                case runtime -> project.libRuntimeDirectory();
                case standalone -> project.libStandaloneDirectory();
                case test -> project.libTestDirectory();
            });
            directories.add(switch (scope) {
                case compile -> project.libCompileModulesDirectory();
                case provided -> project.libProvidedModulesDirectory();
                case runtime -> project.libRuntimeModulesDirectory();
                case standalone -> project.libStandaloneModulesDirectory();
                case test -> project.libTestModulesDirectory();
            });
        }

        var jars = new LinkedHashSet<File>();
        for (var directory : directories) {
            var files = directory == null ? null : directory.listFiles();
            if (files != null) {
                for (var file : files) {
                    if (file.isFile() && file.getName().endsWith(".jar")) {
                        jars.add(file);
                    }
                }
            }
        }
        return jars;
    }

    /**
     * Downloads the dependencies of a project and asserts that the
     * classpath of every declared dependency names artifacts that are on
     * disk, and that together they name all of them.
     * <p>
     * Naming all of them holds as long as the download agrees with itself.
     * An artifact that the compile and the runtime scope resolve at
     * different versions only reaches disk at the compile scope's version,
     * since the subtraction of the compile set ignores versions, and what
     * the runtime version pulled in stays behind with nothing naming it.
     */
    static void assertClasspathsAgreeWithTheDownload(JarsProject project, Map<String, List<String>> expected) {
        new DownloadOperation().fromProject(project).execute();

        var named = new LinkedHashSet<File>();
        for (var scope : List.of(compile, provided, runtime, test)) {
            // reading through scope() would declare the empty scopes, which
            // changes the hash that the stored classpaths are keyed by
            var declarations = project.dependencies().get(scope);
            if (declarations == null) {
                continue;
            }
            for (var declared : declarations) {
                var jars = project.dependencyClasspathJars(scope, declared);
                for (var jar : jars) {
                    assertTrue(jar.isFile(), scope + " " + declared + " names " + jar);
                }
                // the tree of one dependency, whose artifacts another
                // declaration can have raised or excluded
                var key = scope + " " + ClasspathJars.coordinate(declared);
                assertEquals(expected.get(key), jars.stream().map(File::getName).toList(), key);
                // a second lookup of the same project instance names the
                // same files, the counted cache hits are in their own tests
                assertEquals(jars, project.dependencyClasspathJars(scope, declared), key + " repeated");
                named.addAll(jars);
            }
        }

        // together they name everything the download wrote, and nothing else
        assertEquals(transferredJars(project), named);
    }

    @Test
    void testExtensionClasspathJarsOfBldItselfStoresNothing() throws Exception {
        // the wrapper leaves bld out of the transfers, so its classpath is
        // empty and an empty one is never stored
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", groupDependency("com.uwyn.rife2", "bld", "3.0.0")),
            "com.uwyn.rife2:bld:3.0.0", groupPom("com.uwyn.rife2", "bld", "3.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");

            assertEquals(List.of(), project.extensionClasspathJars("com.uwyn.rife2", "bld"));

            // nothing was stored, so the cache was never written at all
            assertFalse(new File(project.libBldDirectory(), BldCache.BLD_CACHE).exists());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsWhenTheCacheCantBeWritten() throws Exception {
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.1.0")),
            "liba:1.1.0", pom("liba", "1.1.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(compile)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));

            // a regular file where the cache directory goes, nothing can be
            // written into it
            project.libBldDirectory().getParentFile().mkdirs();
            FileUtils.writeString("", project.libBldDirectory());

            assertEquals(List.of("tool-1.0.0.jar", "liba-1.1.0.jar"),
                project.dependencyClasspathJars(compile, "com.example", "tool").stream().map(File::getName).toList());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsWithoutPairedScopeDirectory() throws Exception {
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            // the compile lookup reaches into the runtime directory too,
            // and a scope with neither directory transfers nothing at all
            var project = new JarsProject(tmp, serverRepository(server)) {
                public File libRuntimeDirectory() {
                    return null;
                }

                public File libRuntimeModulesDirectory() {
                    return null;
                }
            };
            project.dependencies().scope(compile)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));

            var e = assertThrows(IllegalArgumentException.class,
                () -> project.dependencyClasspathJars(compile, "com.example", "tool"));
            // the message names the scope that has no directory, not the
            // one that was asked for
            assertTrue(e.getMessage().contains("The runtime scope of this project has no lib directory"), e.getMessage());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsOfflineKeepsAnEntryItCantPlace() throws Exception {
        // offline a lookup that resolves again reaches for repositories
        // that aren't there, so the stored names answer even when one of
        // them is an entry this bld can't place
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            project.dependencyClasspathJars(test, "com.example", "tool");

            var cache_file = new File(project.libBldDirectory(), BldCache.BLD_CACHE);
            FileUtils.writeString(FileUtils.readString(cache_file).replace("=stool-1.0.0.jar", "=xtool-1.0.0.jar"), cache_file);
            var settled = settledRequests(requests);

            var offline = new JarsProject(tmp, serverRepository(server));
            offline.offline(true);
            offline.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(List.of(new File(offline.libTestDirectory(), "xtool-1.0.0.jar")),
                offline.dependencyClasspathJars(test, "com.example", "tool"));
            assertEquals(settled, requests.get());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsOfflineKeepsAnEntryItCantPlace() throws Exception {
        // the extension lookup keeps what was stored offline the same way
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");
            project.extensionClasspathJars("com.example", "ext");

            var cache_file = new File(project.libBldDirectory(), BldCache.BLD_CACHE);
            FileUtils.writeString(FileUtils.readString(cache_file).replace("=sext-1.0.0.jar", "=xext-1.0.0.jar"), cache_file);
            var settled = settledRequests(requests);

            var offline = new JarsProject(tmp, serverRepository(server));
            offline.offline(true);
            assertEquals(List.of(new File(offline.libBldDirectory(), "xext-1.0.0.jar")),
                offline.extensionClasspathJars("com.example", "ext"));
            assertEquals(settled, requests.get());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }


    @Test
    void testDependencyClasspathJarsOfAModulesOnlyScope() throws Exception {
        // a module is transferred into the modules directory and a module
        // pulls in modules, so a scope that has one and no directory of
        // its own transfers everything it declares
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "mod:1.0.0", pom("mod", "1.0.0", dependency("modsub", "1.0.0")),
            "modsub:1.0.0", pom("modsub", "1.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var modules = new File(tmp, "mods");
            var project = new JarsProject(tmp, serverRepository(server)) {
                public File libStandaloneModulesDirectory() {
                    return modules;
                }
            };
            project.dependencies().scope(standalone)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            new DownloadOperation().fromProject(project).execute();

            var jars = project.dependencyClasspathJars(standalone, new Module("com.example", "mod"));
            assertEquals(List.of("mod-1.0.0.jar", "modsub-1.0.0.jar"),
                jars.stream().map(File::getName).toList());
            assertEquals(List.of(modules, modules), jars.stream().map(File::getParentFile).toList());
            for (var jar : jars) {
                assertTrue(jar.isFile(), jar.toString());
            }

            // the stored entries name the same files, without resolving
            var settled = settledRequests(requests);
            var fresh = new JarsProject(tmp, serverRepository(server)) {
                public File libStandaloneModulesDirectory() {
                    return modules;
                }
            };
            fresh.dependencies().scope(standalone)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            assertEquals(jars, fresh.dependencyClasspathJars(standalone, new Module("com.example", "mod")));
            assertEquals(settled, requests.get());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }


    @Test
    void testDependencyClasspathJarsAgreeWithTheDownloadForRaisedVersions() throws Exception {
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("lib", "1.0.0")),
            "other:1.0.0", pom("other", "1.0.0", dependency("lib", "2.0.0")),
            "lib:1.0.0", pom("lib", "1.0.0", ""),
            "lib:2.0.0", pom("lib", "2.0.0", dependency("libz", "1.0.0")),
            "libz:1.0.0", pom("libz", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            assertClasspathsAgreeWithTheDownload(project, Map.of(
                "test com.example:tool", List.of("tool-1.0.0.jar", "lib-2.0.0.jar", "libz-1.0.0.jar"),
                "test com.example:other", List.of("other-1.0.0.jar", "lib-2.0.0.jar", "libz-1.0.0.jar")));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsAgreeWithTheDownloadAcrossScopes() throws Exception {
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.0.0") + scopedDependency("libr", "1.0.0", "runtime")),
            "other:1.0.0", pom("other", "1.0.0", dependency("liba", "2.0.0")),
            "agent:1.0.0", pom("agent", "1.0.0", ""),
            "liba:1.0.0", pom("liba", "1.0.0", ""),
            "liba:2.0.0", pom("liba", "2.0.0", ""),
            "libr:1.0.0", pom("libr", "1.0.0", ""),
            "mod:1.0.0", pom("mod", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(compile)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            project.dependencies().scope(runtime)
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "agent", new VersionNumber(1, 0, 0), "runtime"));
            assertClasspathsAgreeWithTheDownload(project, Map.of(
                // the runtime download leaves out what the compile scope
                // holds, so both trees name the compile scope's liba
                "compile com.example:tool", List.of("tool-1.0.0.jar", "liba-1.0.0.jar", "libr-1.0.0.jar"),
                "compile com.example:mod", List.of("mod-1.0.0.jar"),
                "runtime com.example:other", List.of("other-1.0.0.jar", "liba-1.0.0.jar"),
                "test com.example:agent:runtime", List.of("agent-1.0.0-runtime.jar")));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsAgreeWithTheDownloadForExclusionsAndBoms() throws Exception {
        var server = createArtifactServer(Map.of(
            "bom1:1.0.0", bomPom("bom1", "1.0.0", dependency("libb", "1.5.0")),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("libb", "3.0.0") + dependency("lib", "1.0.0")),
            "other:1.0.0", pom("other", "1.0.0", dependencyExcluding("lib", "2.0.0", "libz")),
            "lib:1.0.0", pom("lib", "1.0.0", ""),
            "lib:2.0.0", pom("lib", "2.0.0", dependency("libz", "1.0.0")),
            "libz:1.0.0", pom("libz", "1.0.0", ""),
            "libb:1.5.0", pom("libb", "1.5.0", ""),
            "libb:3.0.0", pom("libb", "3.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Bom("com.example", "bom1", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            assertClasspathsAgreeWithTheDownload(project, Map.of(
                "test com.example:tool", List.of("tool-1.0.0.jar", "libb-1.5.0.jar", "lib-2.0.0.jar"),
                "test com.example:other", List.of("other-1.0.0.jar", "lib-2.0.0.jar")));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsAgreeWithTheDownloadWithoutDeclaredVersions() throws Exception {
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.0.0")),
            "liba:1.0.0", pom("liba", "1.0.0", ""),
            "liba:2.0.0", pom("liba", "2.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "liba"))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertClasspathsAgreeWithTheDownload(project, Map.of(
                "test com.example:liba", List.of("liba-1.0.0.jar"),
                "test com.example:tool", List.of("tool-1.0.0.jar", "liba-1.0.0.jar")));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    static File compile(File outDir, String classpath, File source) {
        outDir.mkdirs();
        var args = new ArrayList<>(List.of("-d", outDir.getAbsolutePath()));
        if (classpath != null) {
            args.add("-cp");
            args.add(classpath);
        }
        args.add(source.getAbsolutePath());
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(new String[0])));
        return outDir;
    }

    static void createJar(File classesDir, File jarFile) throws IOException {
        try (var jar = new JarOutputStream(new FileOutputStream(jarFile))) {
            var base = classesDir.toPath();
            try (var walk = Files.walk(base)) {
                for (var path : walk.filter(Files::isRegularFile).toList()) {
                    jar.putNextEntry(new JarEntry(base.relativize(path).toString().replace(File.separatorChar, '/')));
                    jar.write(Files.readAllBytes(path));
                    jar.closeEntry();
                }
            }
        }
    }

    /**
     * Writes the wrapper properties of a project with the provided
     * extension declarations.
     */
    static void writeWrapperProperties(Project project, HttpServer server, String extensions)
    throws IOException {
        writeWrapperProperties(project, server, extensions, "");
    }

    /**
     * Writes the wrapper properties of a project with the provided
     * extension declarations and one more property line, for instance a
     * version override, which the extension resolution reads from the
     * wrapper properties and not from the properties of the project.
     */
    static void writeWrapperProperties(Project project, HttpServer server, String extensions, String additionalProperty)
    throws IOException {
        var lib_bld = project.libBldDirectory();
        lib_bld.mkdirs();
        var properties = """
            bld.downloadExtensionJavadoc=false
            bld.downloadExtensionSources=false
            bld.extensions=%s
            bld.repositories=http://localhost:%d/
            bld.version=%s
            %s
            """.formatted(extensions, server.getAddress().getPort(), BldVersion.getVersion(), additionalProperty);
        FileUtils.writeString(properties, new File(lib_bld, "bld-wrapper.properties"));
    }


    @Test
    void testDependencyClasspathJarsCaching() throws Exception {
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.1.0")),
            "liba:1.1.0", pom("liba", "1.1.0", ""),
            "tool:2.0.0", pom("tool", "2.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(provided)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));

            var jars = materialize(project.dependencyClasspathJars(provided, "com.example", "tool"));
            var resolution_requests = settledRequests(requests);
            assertTrue(resolution_requests > 0);

            // a repeated call in the same build resolves nothing
            assertEquals(jars, project.dependencyClasspathJars(provided, "com.example", "tool"));
            assertEquals(resolution_requests, requests.get());

            // a fresh project instance reads the persisted cache instead
            // of resolving, like a new build invocation would
            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(provided)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(jars, fresh.dependencyClasspathJars(provided, "com.example", "tool"));
            assertEquals(resolution_requests, requests.get());

            // changing the declared version invalidates the cache
            var changed = new JarsProject(tmp, serverRepository(server));
            changed.dependencies().scope(provided)
                .include(new Dependency("com.example", "tool", new VersionNumber(2, 0, 0)));
            assertEquals(List.of("tool-2.0.0.jar"),
                changed.dependencyClasspathJars(provided, "com.example", "tool").stream().map(File::getName).toList());
            assertTrue(requests.get() > resolution_requests);
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testResolveCachedFilesPlacesEntriesByTheirMarker() {
        // an entry is the name a transfer wrote into one directory, with a
        // marker for which directory that was, an entry that this
        // configuration can't place is one the lookup resolves again
        var lib = new File("lib");
        var modules = new File("modules");
        var targets = List.of(ClasspathJars.scopeTarget(lib, modules));

        var known = List.of("stool-1.0.0.jar", "Smod-1.0.0.jar");
        assertEquals(List.of(new File(lib, "tool-1.0.0.jar"), new File(modules, "mod-1.0.0.jar")),
            ClasspathJars.resolveCachedFiles(targets, known));
        assertTrue(ClasspathJars.placesEveryEntry(targets, known));

        // a marker of a directory that this bld doesn't know keeps its
        // character in the name, rather than naming a file out of one of
        // the directories it does know
        var unknown_marker = List.of("xtool-1.0.0.jar");
        assertEquals(List.of(new File(lib, "xtool-1.0.0.jar")),
            ClasspathJars.resolveCachedFiles(targets, unknown_marker));
        assertFalse(ClasspathJars.placesEveryEntry(targets, unknown_marker));

        // an entry that holds a path is kept whole, it is never split into
        // a directory of its own
        var path_entry = List.of("s../../../tool-1.0.0.jar");
        assertEquals(List.of(new File(lib, "s../../../tool-1.0.0.jar")),
            ClasspathJars.resolveCachedFiles(targets, path_entry));
        assertFalse(ClasspathJars.placesEveryEntry(targets, path_entry));

        assertEquals(List.of(new File(lib, "")), ClasspathJars.resolveCachedFiles(targets, List.of("")));
        assertFalse(ClasspathJars.placesEveryEntry(targets, List.of("")));

        // one entry that can't be placed is enough to resolve again
        assertFalse(ClasspathJars.placesEveryEntry(targets, List.of("stool-1.0.0.jar", "xmod-1.0.0.jar")));

        // a scope that only writes modules places its own entries there,
        // and that is where an entry it can't place is named as well
        var modules_only = List.of(ClasspathJars.scopeTarget(null, modules));
        assertEquals(List.of(new File(modules, "mod-1.0.0.jar"), new File(modules, "xtool-1.0.0.jar")),
            ClasspathJars.resolveCachedFiles(modules_only, List.of("Smod-1.0.0.jar", "xtool-1.0.0.jar")));
        assertTrue(ClasspathJars.placesEveryEntry(modules_only, List.of("Smod-1.0.0.jar")));
        // it has no directory for the artifacts that aren't modules
        assertFalse(ClasspathJars.placesEveryEntry(modules_only, List.of("stool-1.0.0.jar")));
    }

    @Test
    void testDependencyClasspathJarsCachedWithoutTheFilesOnDisk() throws Exception {
        // the lookup names what the resolution put on the classpath, and an
        // artifact that no repository has a jar for is named by a
        // resolution that no transfer ever writes, so a stored classpath
        // whose files aren't on disk is still the answer of the next build
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.1.0")),
            "liba:1.1.0", pom("liba", "1.1.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(provided)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));

            var jars = project.dependencyClasspathJars(provided, "com.example", "tool");
            assertEquals(List.of("liba-1.1.0.jar", "tool-1.0.0.jar"),
                jars.stream().map(File::getName).sorted().toList());
            assertTrue(jars.stream().noneMatch(File::isFile));
            var resolution_requests = settledRequests(requests);
            assertTrue(resolution_requests > 0);

            // a fresh project instance answers out of the stored entries,
            // not one of which is a file
            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(provided)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(jars, fresh.dependencyClasspathJars(provided, "com.example", "tool"));
            assertEquals(resolution_requests, requests.get());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsCaching() throws Exception {
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependency("tool", "1.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.1.0")),
            "liba:1.1.0", pom("liba", "1.1.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");

            var jars = materialize(project.extensionClasspathJars("com.example", "tool"));
            var resolution_requests = settledRequests(requests);
            assertTrue(resolution_requests > 0);

            // repeated lookups in the same build resolve nothing, also
            // for another dependency out of the same extension universe
            assertEquals(jars, project.extensionClasspathJars("com.example", "tool"));
            assertEquals(resolution_requests, requests.get());
            // a fresh project instance reads the persisted cache
            var fresh = new JarsProject(tmp, serverRepository(server));
            assertEquals(jars, fresh.extensionClasspathJars("com.example", "tool"));
            assertEquals(resolution_requests, requests.get());

            // changing the declared extensions invalidates the cache
            writeWrapperProperties(project, server, "com.example:tool:1.0.0");
            var changed = new JarsProject(tmp, serverRepository(server));
            assertEquals(List.of("tool-1.0.0.jar", "liba-1.1.0.jar"),
                changed.extensionClasspathJars("com.example", "tool").stream().map(File::getName).toList());
            assertTrue(requests.get() > resolution_requests);
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }


    @Test
    void testExtensionClasspathJarsCachedWithoutTheFilesOnDisk() throws Exception {
        // the extension lookup names the artifacts of the extension
        // resolution the same way, a stored classpath whose files the
        // wrapper never transferred is still the answer of the next build
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependency("tool", "1.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.1.0")),
            "liba:1.1.0", pom("liba", "1.1.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");

            var jars = project.extensionClasspathJars("com.example", "tool");
            assertEquals(List.of("liba-1.1.0.jar", "tool-1.0.0.jar"),
                jars.stream().map(File::getName).sorted().toList());
            assertTrue(jars.stream().noneMatch(File::isFile));
            var resolution_requests = settledRequests(requests);
            assertTrue(resolution_requests > 0);

            // a fresh project instance answers out of the stored entries,
            // not one of which is a file
            var fresh = new JarsProject(tmp, serverRepository(server));
            assertEquals(jars, fresh.extensionClasspathJars("com.example", "tool"));
            assertEquals(resolution_requests, requests.get());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }


    @Test
    void testDependencyClasspathJarsBomChangeInvalidates() throws Exception {
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "bom1:1.0.0", bomPom("bom1", "1.0.0", dependency("libb", "1.5.0")),
            "bom1:2.0.0", bomPom("bom1", "2.0.0", dependency("libb", "2.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", dependency("libb", "3.0.0")),
            "libb:1.5.0", pom("libb", "1.5.0", ""),
            "libb:2.0.0", pom("libb", "2.0.0", ""),
            "libb:3.0.0", pom("libb", "3.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Bom("com.example", "bom1", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(List.of("tool-1.0.0.jar", "libb-1.5.0.jar"),
                project.dependencyClasspathJars(test, "com.example", "tool").stream().map(File::getName).toList());
            var warm_requests = settledRequests(requests);

            // a different BOM version changes the hash and the pinned jar
            var changed = new JarsProject(tmp, serverRepository(server));
            changed.dependencies().scope(test)
                .include(new Bom("com.example", "bom1", new VersionNumber(2, 0, 0)))
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(List.of("tool-1.0.0.jar", "libb-2.0.0.jar"),
                changed.dependencyClasspathJars(test, "com.example", "tool").stream().map(File::getName).toList());
            assertTrue(requests.get() > warm_requests);
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsOverrideChangeInvalidates() throws Exception {
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("libb", "2.0.0")),
            "libb:2.0.0", pom("libb", "2.0.0", ""),
            "libb:2.5.0", pom("libb", "2.5.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(List.of("tool-1.0.0.jar", "libb-2.0.0.jar"),
                project.dependencyClasspathJars(test, "com.example", "tool").stream().map(File::getName).toList());
            var warm_requests = settledRequests(requests);

            // a version override changes the hash and the resolved jar
            var overridden = new JarsProject(tmp, serverRepository(server));
            overridden.properties().put(VersionResolution.PROPERTY_OVERRIDE_PREFIX, "com.example:libb:2.5.0");
            overridden.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(List.of("tool-1.0.0.jar", "libb-2.5.0.jar"),
                overridden.dependencyClasspathJars(test, "com.example", "tool").stream().map(File::getName).toList());
            assertTrue(requests.get() > warm_requests);
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsRepositoryChangeInvalidates() throws Exception {
        var requests1 = new AtomicInteger();
        var requests2 = new AtomicInteger();
        var poms = Map.of("tool:1.0.0", pom("tool", "1.0.0", ""));
        var server1 = createArtifactServer(poms, requests1);
        var server2 = createArtifactServer(poms, requests2);
        server1.start();
        server2.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server1));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            materialize(project.dependencyClasspathJars(test, "com.example", "tool"));
            assertTrue(requests1.get() > 0);

            // a different repository list changes the hash, the second
            // server sees the resolution instead of the cache answering
            var moved = new JarsProject(tmp, serverRepository(server2));
            moved.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            moved.dependencyClasspathJars(test, "com.example", "tool");
            assertTrue(requests2.get() > 0);
        } finally {
            server1.stop(0);
            server2.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsScopeKeysIsolated() throws Exception {
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", ""),
            "tool:2.0.0", pom("tool", "2.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(provided)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(2, 0, 0)));

            // the same coordinate is cached per scope, with its own version
            assertEquals(List.of("tool-1.0.0.jar"),
                materialize(project.dependencyClasspathJars(provided, "com.example", "tool")).stream().map(File::getName).toList());
            assertEquals(List.of("tool-2.0.0.jar"),
                materialize(project.dependencyClasspathJars(test, "com.example", "tool")).stream().map(File::getName).toList());
            var warm_requests = settledRequests(requests);

            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(provided)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            fresh.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(2, 0, 0)));
            assertEquals(List.of("tool-1.0.0.jar"),
                fresh.dependencyClasspathJars(provided, "com.example", "tool").stream().map(File::getName).toList());
            assertEquals(List.of("tool-2.0.0.jar"),
                fresh.dependencyClasspathJars(test, "com.example", "tool").stream().map(File::getName).toList());
            assertEquals(warm_requests, requests.get());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testClasspathCacheCoexistsWithDependencyTrees() throws Exception {
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", ""),
            "other:1.0.0", pom("other", "1.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            materialize(project.dependencyClasspathJars(test, "com.example", "tool"));
            var warm_requests = settledRequests(requests);

            // the lookup stores a hash of its own, a valid dependencies
            // hash here would make the automatic download and purge skip
            // the transfer
            var cache = new BldCache(project.libBldDirectory(), new VersionResolution(project.properties()));
            cache.cacheDependenciesHash(project.repositories(), project.dependencies());
            assertFalse(cache.isDependenciesHashValid());

            // another BldCache user writing to the same file preserves
            // the classpath entries
            cache.cacheDependenciesTestDependencyTree("tree placeholder");
            cache.writeCache();

            assertEquals("tree placeholder", cache.getCachedDependenciesTestDependencyTree());
            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));
            fresh.dependencyClasspathJars(test, "com.example", "tool");
            assertEquals(warm_requests, requests.get());

            // and storing the classpath of another dependency preserves it
            fresh.dependencyClasspathJars(test, "com.example", "other");
            assertEquals("tree placeholder", cache.getCachedDependenciesTestDependencyTree());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsUndeclaredAfterCached() throws Exception {
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependency("tool", "1.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", ""),
            "other:1.0.0", pom("other", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");
            assertEquals(1, project.extensionClasspathJars("com.example", "tool").size());

            // the extension that brought the tool in is replaced, a stale
            // cache entry must not keep answering for it
            writeWrapperProperties(project, server, "com.example:other:1.0.0");
            var changed = new JarsProject(tmp, serverRepository(server));
            var exception = assertThrows(IllegalArgumentException.class,
                () -> changed.extensionClasspathJars("com.example", "tool"));
            assertTrue(exception.getMessage().contains("isn't part of the extensions"));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }


    @Test
    void testExtensionClasspathJarsCoexistsWithWrapperResolver() throws Exception {
        // the scenario of an extension calling extensionClasspathJars in
        // every build: the wrapper resolves the extensions first, the
        // classpath lookup must not invalidate the wrapper's cache or the
        // next build downloads all the extension artifacts again
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependency("tool", "1.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");
            var repository = "http://localhost:" + server.getAddress().getPort() + "/";

            // first build: the wrapper resolves and downloads the extensions
            new WrapperExtensionResolver(tmp, project.libBldDirectory(),
                new Properties(), new Properties(),
                List.of(repository), List.of("com.example:ext:1.0.0"),
                false, false).updateExtensions();
            assertTrue(new File(project.libBldDirectory(), "ext-1.0.0.jar").exists());
            assertTrue(new File(project.libBldDirectory(), "tool-1.0.0.jar").exists());

            // the extension asks for its tool classpath during the build
            assertEquals(List.of("tool-1.0.0.jar"),
                project.extensionClasspathJars("com.example", "tool").stream().map(File::getName).toList());
            var settled = settledRequests(requests);

            // second build: the wrapper has to consider its cache valid
            // and transfer nothing
            new WrapperExtensionResolver(tmp, project.libBldDirectory(),
                new Properties(), new Properties(),
                List.of(repository), List.of("com.example:ext:1.0.0"),
                false, false).updateExtensions();
            assertEquals(settled, requests.get());

            // and the classpath lookup of the second build answers from
            // the cache without resolving
            var second_build = new JarsProject(tmp, serverRepository(server));
            assertEquals(List.of("tool-1.0.0.jar"),
                second_build.extensionClasspathJars("com.example", "tool").stream().map(File::getName).toList());
            assertEquals(settled, requests.get());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }


    @Test
    void testDependencyClasspathJarsClassifier() throws Exception {
        // an artifact that is declared with a classifier, like the
        // org.jacoco:org.jacoco.agent:runtime agent jar
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "agent:1.0.0", pom("agent", "1.0.0", dependency("liba", "1.1.0")),
            "liba:1.1.0", pom("liba", "1.1.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "agent", new VersionNumber(1, 0, 0), "runtime"));

            // the plain coordinate doesn't match a classified declaration
            var exception = assertThrows(IllegalArgumentException.class,
                () -> project.dependencyClasspathJars(test, "com.example", "agent"));
            assertTrue(exception.getMessage().contains("isn't declared in the test scope"));

            // the dependency variant carries the classifier
            var jars = materialize(project.dependencyClasspathJars(test, new Dependency("com.example", "agent", null, "runtime")));
            assertEquals(List.of("agent-1.0.0-runtime.jar", "liba-1.1.0.jar"),
                jars.stream().map(File::getName).toList());
            var settled = settledRequests(requests);

            // the classifier is part of the cache key, a fresh project
            // answers without resolving
            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(test)
                .include(new Dependency("com.example", "agent", new VersionNumber(1, 0, 0), "runtime"));
            assertEquals(jars, fresh.dependencyClasspathJars(test, new Dependency("com.example", "agent", null, "runtime")));
            assertEquals(settled, requests.get());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsModule() throws Exception {
        // a module is transferred into the modules directory of the scope
        // and is written with a regular jar suffix, not modular-jar
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "mod:1.0.0", pom("mod", "1.0.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));

            var jars = materialize(project.dependencyClasspathJars(test, new Module("com.example", "mod")));
            assertEquals(List.of("mod-1.0.0.jar"), jars.stream().map(File::getName).toList());
            assertEquals(project.libTestModulesDirectory(), jars.get(0).getParentFile());
            var settled = settledRequests(requests);

            // the cached lookup rebuilds the same module path
            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(test)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            var cached = fresh.dependencyClasspathJars(test, new Module("com.example", "mod"));
            assertEquals(jars, cached);
            assertEquals(project.libTestModulesDirectory(), cached.get(0).getParentFile());
            assertEquals(settled, requests.get());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsClasspathJarType() throws Exception {
        // a classpath jar stays in the regular scope directory and is
        // also written with a regular jar suffix
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0), null, Dependency.TYPE_CLASSPATH_JAR));

            var lookup = new Dependency("com.example", "tool", null, null, Dependency.TYPE_CLASSPATH_JAR);
            var jars = materialize(project.dependencyClasspathJars(test, lookup));
            assertEquals(List.of("tool-1.0.0.jar"), jars.stream().map(File::getName).toList());
            assertEquals(project.libTestDirectory(), jars.get(0).getParentFile());

            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0), null, Dependency.TYPE_CLASSPATH_JAR));
            assertEquals(jars, fresh.dependencyClasspathJars(test, lookup));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testDependencyClasspathJarsSnapshot() throws Exception {
        // a snapshot is transferred with its timestamped filename, the
        // logical SNAPSHOT name doesn't exist on disk
        var requests = new AtomicInteger();
        var server = createSnapshotServer(requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", VersionNumber.parse("1.0.0-SNAPSHOT")));

            var jars = materialize(project.dependencyClasspathJars(test, "com.example", "tool"));
            assertEquals(List.of("tool-1.0.0-20260727.123456-4.jar"),
                jars.stream().map(File::getName).toList());
            var settled = settledRequests(requests);

            // the cached lookup keeps the timestamped filename
            var fresh = new JarsProject(tmp, serverRepository(server));
            fresh.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", VersionNumber.parse("1.0.0-SNAPSHOT")));
            assertEquals(jars, fresh.dependencyClasspathJars(test, "com.example", "tool"));
            assertEquals(settled, requests.get());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testClasspathJarsFollowChangedDeclarationsInSameInstance() throws Exception {
        // changing the declarations of a project instance after a lookup
        // has to be reflected, the result of the previous lookup can't be
        // handed out again
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", ""),
            "tool:2.0.0", pom("tool", "2.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            assertEquals(List.of("tool-1.0.0.jar"),
                project.dependencyClasspathJars(test, "com.example", "tool").stream().map(File::getName).toList());

            // the same instance moves to another version
            project.dependencies().scope(test).clear();
            project.dependencies().scope(test)
                .include(new Dependency("com.example", "tool", new VersionNumber(2, 0, 0)));
            assertEquals(List.of("tool-2.0.0.jar"),
                project.dependencyClasspathJars(test, "com.example", "tool").stream().map(File::getName).toList());

            // and removing it makes the lookup fail again
            project.dependencies().scope(test).clear();
            assertThrows(IllegalArgumentException.class,
                () -> project.dependencyClasspathJars(test, "com.example", "tool"));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }


    @Test
    void testExtensionClasspathJarsFollowChangedWrapperInSameInstance() throws Exception {
        // the wrapper properties can change while a project instance is
        // alive, a later lookup has to use the new declarations
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependency("tool", "1.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", ""),
            "other:1.0.0", pom("other", "1.0.0", dependency("othertool", "2.0.0")),
            "othertool:2.0.0", pom("othertool", "2.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");
            assertEquals(List.of("tool-1.0.0.jar"),
                project.extensionClasspathJars("com.example", "tool").stream().map(File::getName).toList());

            // the extensions are replaced on the same project instance
            writeWrapperProperties(project, server, "com.example:other:1.0.0");
            assertEquals(List.of("othertool-2.0.0.jar"),
                project.extensionClasspathJars("com.example", "othertool").stream().map(File::getName).toList());

            // and the tool of the removed extension is gone
            var exception = assertThrows(IllegalArgumentException.class,
                () -> project.extensionClasspathJars("com.example", "tool"));
            assertTrue(exception.getMessage().contains("isn't part of the extensions"));
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }


    @Test
    void testDependencyClasspathJarsFollowsChangedModulesDirectory() throws Exception {
        // the modules directory can be reconfigured while the declared
        // dependencies stay the same, a cached classpath has to point at
        // the new location
        var server = createArtifactServer(Map.of(
            "mod:1.0.0", pom("mod", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(test)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            var lookup = new Module("com.example", "mod");
            assertEquals(project.libTestModulesDirectory(),
                materialize(project.dependencyClasspathJars(test, lookup)).get(0).getParentFile());

            // a fresh project reads the cache but with another modules
            // directory configured
            var moved = new JarsProject(tmp, serverRepository(server));
            var custom_modules = new File(tmp, "custom-modules");
            moved.libTestModulesDirectory = custom_modules;
            moved.dependencies().scope(test)
                .include(new Module("com.example", "mod", new VersionNumber(1, 0, 0)));
            var jars = moved.dependencyClasspathJars(test, lookup);
            assertEquals("mod-1.0.0.jar", jars.get(0).getName());
            assertEquals(custom_modules, jars.get(0).getParentFile());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testExtensionClasspathJarsReusesResolvedExtensions() throws Exception {
        // looking up several dependencies of the same unchanged wrapper
        // resolves the extension universe only once, an uncached
        // retriever makes the repeated resolution visible as requests
        var requests = new AtomicInteger();
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependency("tool", "1.0.0") + dependency("liba", "1.1.0")),
            "tool:1.0.0", pom("tool", "1.0.0", ""),
            "liba:1.1.0", pom("liba", "1.1.0", "")), requests);
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server)) {
                private final ArtifactRetriever uncached_ = ArtifactRetriever.instance();

                @Override
                public ArtifactRetriever artifactRetriever() {
                    return uncached_;
                }
            };
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");

            assertEquals(List.of("tool-1.0.0.jar"),
                project.extensionClasspathJars("com.example", "tool").stream().map(File::getName).toList());
            var first = settledRequests(requests);

            // the second cold lookup reuses the resolved extensions of the
            // first one, it only resolves its own subtree
            assertEquals(List.of("liba-1.1.0.jar"),
                project.extensionClasspathJars("com.example", "liba").stream().map(File::getName).toList());
            var second = settledRequests(requests) - first;
            assertTrue(second < first, "second lookup used " + second + " requests, first used " + first);

            // changing the wrapper drops the reuse, the universe is
            // resolved again for the new declarations
            writeWrapperProperties(project, server, "com.example:tool:1.0.0");
            var before_change = settledRequests(requests);
            assertEquals(List.of("tool-1.0.0.jar"),
                project.extensionClasspathJars("com.example", "tool").stream().map(File::getName).toList());
            assertTrue(settledRequests(requests) > before_change);
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }


    @Test
    void testExtensionClasspathJarsFollowChangedOverrides() throws Exception {
        // a version override can change the resolution of a transitive
        // dependency of an extension without the extension declarations
        // changing at all, a later lookup has to use the new version
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", dependency("tool", "1.0.0")),
            "tool:1.0.0", pom("tool", "1.0.0", ""),
            "tool:2.0.0", pom("tool", "2.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            writeWrapperProperties(project, server, "com.example:ext:1.0.0");
            assertEquals(List.of("tool-1.0.0.jar"),
                project.extensionClasspathJars("com.example", "tool").stream().map(File::getName).toList());

            // the extensions stay the same, only an override for the
            // transitive dependency is added to the wrapper properties
            writeWrapperProperties(project, server, "com.example:ext:1.0.0",
                VersionResolution.PROPERTY_OVERRIDE_PREFIX + "=com.example:tool:2.0.0");
            assertEquals(List.of("tool-2.0.0.jar"),
                project.extensionClasspathJars("com.example", "tool").stream().map(File::getName).toList());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }


    @Test
    void testExtensionClasspathJarsDistinguishesOverrideFromExtension() throws Exception {
        // an override renders like the dependency string of an extension
        // with that version, so both configurations below flatten to the
        // same strings while their extension universes differ: the
        // override adds nothing since the extension doesn't use the tool,
        // declaring it brings it in
        var server = createArtifactServer(Map.of(
            "ext:1.0.0", pom("ext", "1.0.0", ""),
            "tool:2.0.0", pom("tool", "2.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));

            // an override for a tool that is not part of any extension
            writeWrapperProperties(project, server, "com.example:ext:1.0.0",
                VersionResolution.PROPERTY_OVERRIDE_PREFIX + "=com.example:tool:2.0.0");
            assertThrows(IllegalArgumentException.class,
                () -> project.extensionClasspathJars("com.example", "tool"));

            // the same coordinate and version, now declared as an
            // extension instead, which flattens to the same strings
            writeWrapperProperties(project, server, "com.example:ext:1.0.0,com.example:tool:2.0.0");
            assertEquals(List.of("tool-2.0.0.jar"),
                project.extensionClasspathJars("com.example", "tool").stream().map(File::getName).toList());
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }


    static HttpServer createSnapshotServer(AtomicInteger requests)
    throws IOException {
        var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            var path = exchange.getRequestURI().getPath();
            byte[] body = null;
            if (path.endsWith("maven-metadata.xml")) {
                body = """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <metadata>
                        <groupId>com.example</groupId>
                        <artifactId>tool</artifactId>
                        <version>1.0.0-SNAPSHOT</version>
                        <versioning>
                            <snapshot>
                                <timestamp>20260727.123456</timestamp>
                                <buildNumber>4</buildNumber>
                            </snapshot>
                            <snapshotVersions>
                                <snapshotVersion>
                                    <extension>jar</extension>
                                    <value>1.0.0-20260727.123456-4</value>
                                </snapshotVersion>
                            </snapshotVersions>
                        </versioning>
                    </metadata>""".getBytes();
            } else if (path.endsWith(".pom")) {
                body = pom("tool", "1.0.0-SNAPSHOT", "").getBytes();
            } else if (path.endsWith(".jar")) {
                body = "jar".getBytes();
            }
            if (body == null) {
                exchange.sendResponseHeaders(404, -1);
            } else {
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.setExecutor(Executors.newCachedThreadPool());
        return server;
    }

    // the POM prefetcher can still have a speculative request in flight
    // when resolution returns, count requests only after they settle
    static int settledRequests(AtomicInteger requests)
    throws InterruptedException {
        var last = requests.get();
        var stable_since = System.currentTimeMillis();
        while (System.currentTimeMillis() - stable_since < 300) {
            Thread.sleep(50);
            var current = requests.get();
            if (current != last) {
                last = current;
                stable_since = System.currentTimeMillis();
            }
        }
        return last;
    }

    static Repository serverRepository(HttpServer server) {
        return new Repository("http://localhost:" + server.getAddress().getPort() + "/");
    }

    static HttpServer createArtifactServer(Map<String, String> poms)
    throws IOException {
        return createArtifactServer(poms, new AtomicInteger());
    }

    static HttpServer createArtifactServer(Map<String, String> poms, AtomicInteger requests)
    throws IOException {
        return createArtifactServer(poms, Map.of(), requests);
    }

    static HttpServer createArtifactServer(Map<String, String> poms, Map<String, byte[]> jars, AtomicInteger requests)
    throws IOException {
        var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            var segments = exchange.getRequestURI().getPath().split("/");
            var filename = segments[segments.length - 1];
            byte[] body = null;
            var group = String.join(".", Arrays.asList(segments).subList(1, Math.max(1, segments.length - 3)));
            if (filename.equals("maven-metadata.xml") && segments.length >= 2) {
                var artifact = segments[segments.length - 2];
                var versions = poms.keySet().stream()
                    .filter(key -> key.startsWith(artifact + ":"))
                    .map(key -> key.substring(artifact.length() + 1))
                    .sorted()
                    .toList();
                if (!versions.isEmpty()) {
                    body = ("""
                        <?xml version="1.0" encoding="UTF-8"?>
                        <metadata>
                            <groupId>com.example</groupId>
                            <artifactId>%s</artifactId>
                            <versioning>
                                <latest>%s</latest>
                                <release>%s</release>
                                <versions>%s</versions>
                            </versioning>
                        </metadata>""".formatted(artifact, versions.get(versions.size() - 1), versions.get(versions.size() - 1),
                        versions.stream().map(v -> "<version>" + v + "</version>").collect(Collectors.joining()))).getBytes();
                }
            } else if (filename.endsWith(".pom") && segments.length >= 3) {
                var artifact = segments[segments.length - 3] + ":" + segments[segments.length - 2];
                var content = poms.getOrDefault(group + ":" + artifact, poms.get(artifact));
                if (content != null) {
                    body = content.getBytes();
                }
            } else if (filename.endsWith(".jar") && segments.length >= 3) {
                var artifact = segments[segments.length - 3] + ":" + segments[segments.length - 2];
                var coordinate = poms.containsKey(group + ":" + artifact) ? group + ":" + artifact : artifact;
                if (jars.containsKey(coordinate)) {
                    body = jars.get(coordinate);
                } else if (poms.containsKey(coordinate)) {
                    body = "jar".getBytes();
                }
            }
            if (body == null) {
                exchange.sendResponseHeaders(404, -1);
            } else {
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.setExecutor(Executors.newCachedThreadPool());
        return server;
    }

    static String dependency(String artifact, String version) {
        return "<dependency><groupId>com.example</groupId><artifactId>" + artifact + "</artifactId><version>" + version + "</version></dependency>";
    }

    static String dependencyExcluding(String artifact, String version, String excludedArtifact) {
        return "<dependency><groupId>com.example</groupId><artifactId>" + artifact + "</artifactId><version>" + version +
               "</version><exclusions><exclusion><groupId>com.example</groupId><artifactId>" + excludedArtifact +
               "</artifactId></exclusion></exclusions></dependency>";
    }

    static String bldDependency(String version) {
        return "<dependency><groupId>com.uwyn.rife2</groupId><artifactId>bld</artifactId><version>" + version + "</version></dependency>";
    }

    static String bldPom(String version) {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.uwyn.rife2</groupId>
                <artifactId>bld</artifactId>
                <version>%s</version>
                <dependencies></dependencies>
            </project>""".formatted(version);
    }

    static String scopedDependency(String artifact, String version, String scope) {
        return "<dependency><groupId>com.example</groupId><artifactId>" + artifact + "</artifactId><version>" + version +
               "</version><scope>" + scope + "</scope></dependency>";
    }

    static String groupPom(String group, String artifact, String version, String dependencies) {
        return pom(artifact, version, dependencies).replace("<groupId>com.example</groupId>", "<groupId>" + group + "</groupId>");
    }

    static String groupDependency(String group, String artifact, String version) {
        return dependency(artifact, version).replace("<groupId>com.example</groupId>", "<groupId>" + group + "</groupId>");
    }

    static String pom(String artifact, String version, String dependencies) {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>%s</artifactId>
                <version>%s</version>
                <dependencies>%s</dependencies>
            </project>""".formatted(artifact, version, dependencies);
    }

    static String bomPom(String artifact, String version, String managedDependencies) {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>%s</artifactId>
                <version>%s</version>
                <packaging>pom</packaging>
                <dependencyManagement>
                    <dependencies>%s</dependencies>
                </dependencyManagement>
            </project>""".formatted(artifact, version, managedDependencies);
    }
}
