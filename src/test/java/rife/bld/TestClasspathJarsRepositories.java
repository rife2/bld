/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld;

import rife.bld.dependencies.Dependency;
import rife.bld.dependencies.Repository;
import rife.bld.dependencies.Module;
import rife.bld.dependencies.VersionNumber;
import rife.bld.operations.DownloadOperation;
import rife.bld.wrapper.WrapperExtensionResolver;
import rife.bld.testing.RetryTest;
import rife.tools.FileUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static rife.bld.dependencies.RepositoryTestHelper.getNextRepositories;
import static rife.bld.dependencies.Scope.compile;

/**
 * Runs the single dependency lookups against the real Maven repositories,
 * where the artifacts are the ones a real transfer wrote, with the
 * filenames and the directories that bld itself uses.
 */
public class TestClasspathJarsRepositories {
    static class JarsProject extends Project {
        JarsProject(File tmp) {
            workDirectory = tmp;
            pkg = "test.pkg";
            name = "jars_project";
            version = new VersionNumber(0, 0, 1);
            repositories = new ArrayList<>(getNextRepositories());
        }
    }

    static List<String> repositoryLocations(Project project) {
        return project.repositories().stream().map(Repository::location).toList();
    }

    static void writeWrapperProperties(Project project, String extensions)
    throws IOException {
        var lib_bld = project.libBldDirectory();
        lib_bld.mkdirs();
        var properties = """
            bld.downloadExtensionJavadoc=false
            bld.downloadExtensionSources=true
            bld.extensions=%s
            bld.repositories=%s
            bld.version=%s
            """.formatted(extensions, String.join(",", repositoryLocations(project)), BldVersion.getVersion());
        FileUtils.writeString(properties, new File(lib_bld, "bld-wrapper.properties"));
    }

    static List<String> names(List<File> files) {
        return files.stream().map(File::getName).toList();
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testDependencyClasspathJarsRaisedTransitive() throws Exception {
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp);
            // jackson-databind declares jackson-core 2.15.2, the explicit
            // declaration raises it, so the artifact that is transferred
            // for the tree of jackson-databind is jackson-core 2.17.0
            project.dependencies().scope(compile)
                .include(new Dependency("com.fasterxml.jackson.core", "jackson-databind", new VersionNumber(2, 15, 2)))
                .include(new Dependency("com.fasterxml.jackson.core", "jackson-core", new VersionNumber(2, 17, 0)));
            new DownloadOperation().fromProject(project).execute();

            var jars = project.dependencyClasspathJars(compile, "com.fasterxml.jackson.core", "jackson-databind");
            assertEquals(List.of("jackson-databind-2.15.2.jar", "jackson-annotations-2.15.2.jar", "jackson-core-2.17.0.jar"),
                names(jars));
            for (var jar : jars) {
                assertTrue(jar.isFile(), jar + " isn't on disk");
                assertEquals(project.libCompileDirectory(), jar.getParentFile());
            }

            // together with the other declaration they name the whole download
            var all = new ArrayList<>(jars);
            all.addAll(project.dependencyClasspathJars(compile, "com.fasterxml.jackson.core", "jackson-core"));
            assertEquals(Arrays.stream(project.libCompileDirectory().listFiles()).map(File::getName).sorted().toList(),
                all.stream().map(File::getName).distinct().sorted().toList());

            // a second lookup names the same files, there is nothing to
            // count against a real repository
            assertEquals(jars, project.dependencyClasspathJars(compile, "com.fasterxml.jackson.core", "jackson-databind"));
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testDependencyClasspathJarsModuleDirectory() throws Exception {
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp);
            project.dependencies().scope(compile)
                .include(new Module("com.fasterxml.jackson.core", "jackson-core", new VersionNumber(2, 17, 0)));
            new DownloadOperation().fromProject(project).execute();

            var jars = project.dependencyClasspathJars(compile, new Module("com.fasterxml.jackson.core", "jackson-core", new VersionNumber(2, 17, 0)));
            assertEquals(List.of("jackson-core-2.17.0.jar"), names(jars));
            // a module is transferred into the modules directory, the
            // lookup names it there and not next to the other artifacts
            assertEquals(project.libCompileModulesDirectory(), jars.get(0).getParentFile());
            assertTrue(jars.get(0).isFile(), jars.get(0) + " isn't on disk");
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testExtensionClasspathJarsOfARealExtension() throws Exception {
        var tmp = Files.createTempDirectory("classpathjars").toFile();
        try {
            var project = new JarsProject(tmp);
            // the bld extensions are published to the RIFE2 repository
            project.repositories().add(Repository.RIFE2_RELEASES);
            writeWrapperProperties(project, "com.uwyn.rife2:bld-tests-badge:1.6.5");
            new WrapperExtensionResolver(tmp, project.libBldDirectory(),
                new Properties(), new Properties(),
                repositoryLocations(project),
                List.of("com.uwyn.rife2:bld-tests-badge:1.6.5"), true, false).updateExtensions();

            var jars = project.extensionClasspathJars("com.uwyn.rife2", "bld-tests-badge");
            for (var jar : jars) {
                assertTrue(jar.isFile(), jar + " isn't on disk");
                assertEquals(project.libBldDirectory(), jar.getParentFile());
            }
            // the wrapper leaves bld itself out of the transfers, naming it
            // would name a file that isn't there
            assertTrue(names(jars).stream().noneMatch(name -> name.matches("bld-\\d.*")), names(jars).toString());
            assertTrue(names(jars).contains("bld-tests-badge-1.6.5.jar"), names(jars).toString());

            // the sources are transferred next to the jars, a classpath
            // doesn't name them
            assertTrue(Arrays.stream(project.libBldDirectory().listFiles())
                .anyMatch(file -> file.getName().endsWith("-sources.jar")), "no sources were transferred");
            assertTrue(names(jars).stream().noneMatch(name -> name.endsWith("-sources.jar")), names(jars).toString());
        } finally {
            FileUtils.deleteDirectory(tmp);
        }
    }
}
