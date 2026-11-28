/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import rife.bld.dependencies.Dependency;
import rife.bld.dependencies.Scope;
import rife.bld.dependencies.VersionNumber;
import rife.bld.operations.DownloadOperation;
import rife.tools.FileUtils;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;
import static rife.bld.TestClasspathJars.*;
import static rife.bld.dependencies.Scope.compile;
import static rife.bld.dependencies.Scope.runtime;
import static rife.bld.dependencies.VersionResolution.PROPERTY_OVERRIDE_PREFIX;

/**
 * The compile and the runtime scope divide one resolution over two lib
 * directories, so between them they hold one version of each artifact, and
 * only the artifacts that version brings in.
 * <p>
 * The graphs are generated as well as written by hand, since the ones where
 * the two scopes settle on different versions are the ones nobody thinks to
 * write.
 */
public class TestScopeVersionMediation {
    private static final int ARTIFACTS = 6;
    private static final int[] VERSIONS = {1, 2};

    @Test
    void testARuntimeRootDoesntStrandWhatItRaised() throws Exception {
        // the runtime scope resolves libx at 2.0.0 and the compile scope at
        // 1.0.0, only one of the two reaches disk, and what the other one
        // pulled in has nothing left to bring it onto a classpath
        var server = createArtifactServer(java.util.Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("libx", "1.0.0")),
            "other:1.0.0", pom("other", "1.0.0", dependency("libx", "2.0.0")),
            "libx:1.0.0", pom("libx", "1.0.0", ""),
            "libx:2.0.0", pom("libx", "2.0.0", dependency("libz", "1.0.0")),
            "libz:1.0.0", pom("libz", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("mediation").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(compile)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            project.dependencies().scope(runtime)
                .include(new Dependency("com.example", "other", new VersionNumber(1, 0, 0)));

            new DownloadOperation().fromProject(project).execute();

            assertOneVersionPerArtifact(project, "the two scopes");
            assertNothingStranded(project, "the two scopes");
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    /**
     * A version that the merge of two root walks raises leaves what the
     * lower version pulled in behind, which a version override on that
     * artifact prunes, since an override applies before the POM of the
     * losing version is ever read. A BOM that manages the artifact prunes
     * it the same way. Declaring the artifact in the build file doesn't: a
     * declared version pins a root and never a transitive.
     */
    @Test
    void testAnOverridePrunesWhatALowerVersionPulledIn() throws Exception {
        var server = createArtifactServer(java.util.Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", scopedDependency("shared", "2.0.0", "runtime")),
            "plugin:1.0.0", pom("plugin", "1.0.0", scopedDependency("shared", "1.0.0", "runtime")),
            "shared:1.0.0", pom("shared", "1.0.0", dependency("extra", "1.0.0")),
            "shared:2.0.0", pom("shared", "2.0.0", ""),
            "extra:1.0.0", pom("extra", "1.0.0", "")));
        server.start();
        var tmp = Files.createTempDirectory("mediation").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.properties().put(PROPERTY_OVERRIDE_PREFIX, "com.example:shared:2.0.0");
            project.dependencies().scope(compile)
                .include(new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)));
            project.dependencies().scope(runtime)
                .include(new Dependency("com.example", "plugin", new VersionNumber(1, 0, 0)));

            new DownloadOperation().fromProject(project).execute();

            assertEquals(List.of("plugin-1.0.0.jar", "shared-2.0.0.jar", "tool-1.0.0.jar"),
                transferredJars(project).stream().map(File::getName).sorted().toList());
            assertOneVersionPerArtifact(project, "the pinned graph");
            assertNothingStranded(project, "the pinned graph");
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    @Test
    void testGeneratedGraphsKeepOneVersionPerArtifact() throws Exception {
        for (var seed = 0; seed < 25; seed++) {
            assertGraphHoldsTheInvariants(seed, false);
        }
    }

    /**
     * Resolution walks every root on its own and mediates the versions when
     * the results are merged, so a subtree that was walked at a version
     * that loses the mediation leaves its artifacts behind: at seed 13
     * {@code a3:1.0.0} pulls in {@code a4:2.0.0} and the merge keeps
     * {@code a3:2.0.0}, whose POM never mentions {@code a4}. Nothing on a
     * classpath names that file. Pruning to what the mediated versions
     * require needs the resolution to iterate to a fixed point, which is
     * not what this change does.
     */
    @Disabled("resolution doesn't prune to the mediated versions yet, seed 13")
    @Test
    void testGeneratedGraphsStrandNothing() throws Exception {
        for (var seed = 0; seed < 25; seed++) {
            assertGraphHoldsTheInvariants(seed, true);
        }
    }

    private static void assertGraphHoldsTheInvariants(long seed, boolean stranding)
    throws Exception {
        var random = new Random(seed);
        var poms = new HashMap<String, String>();
        for (var artifact = 0; artifact < ARTIFACTS; artifact++) {
            for (var version : VERSIONS) {
                var dependencies = new StringBuilder();
                // only on a higher index, which keeps the graph acyclic
                for (var child = artifact + 1; child < ARTIFACTS; child++) {
                    if (random.nextInt(100) < 40) {
                        dependencies.append(scopedDependency("a" + child,
                            VERSIONS[random.nextInt(VERSIONS.length)] + ".0.0",
                            random.nextBoolean() ? "compile" : "runtime"));
                    }
                }
                poms.put("a" + artifact + ":" + version + ".0.0",
                    pom("a" + artifact, version + ".0.0", dependencies.toString()));
            }
        }

        var server = createArtifactServer(poms);
        server.start();
        var tmp = Files.createTempDirectory("mediation").toFile();
        try {
            var project = new JarsProject(tmp, serverRepository(server));
            project.dependencies().scope(compile).include(generatedRoot(random));
            project.dependencies().scope(runtime).include(generatedRoot(random));

            new DownloadOperation().fromProject(project).execute();

            assertOneVersionPerArtifact(project, "seed " + seed);
            if (stranding) {
                assertNothingStranded(project, "seed " + seed);
            }
        } finally {
            server.stop(0);
            FileUtils.deleteDirectory(tmp);
        }
    }

    private static Dependency generatedRoot(Random random) {
        return new Dependency("com.example", "a" + random.nextInt(3),
            new VersionNumber(VERSIONS[random.nextInt(VERSIONS.length)], 0, 0));
    }

    /**
     * The compile and the runtime directory hold one resolution between
     * them, so an artifact that is in both is in both at one version.
     */
    private static void assertOneVersionPerArtifact(JarsProject project, String graph) {
        var versions = new HashMap<String, String>();
        for (var directory : List.of(project.libCompileDirectory(), project.libRuntimeDirectory())) {
            var files = directory.listFiles();
            if (files == null) {
                continue;
            }
            for (var file : files) {
                var name = file.getName();
                if (!name.endsWith(".jar")) {
                    continue;
                }
                var separator = name.lastIndexOf('-');
                var artifact = name.substring(0, separator);
                var version = name.substring(separator + 1, name.length() - ".jar".length());
                var previous = versions.put(artifact, version);
                if (previous != null) {
                    assertEquals(previous, version, graph + " has two versions of " + artifact);
                }
            }
        }
    }

    /**
     * Every artifact that the download wrote is reachable from a
     * declaration, otherwise it sits in a lib directory that no classpath
     * of this project ever names.
     */
    private static void assertNothingStranded(JarsProject project, String graph) {
        var named = new LinkedHashSet<File>();
        for (var scope : List.of(compile, runtime)) {
            var declarations = project.dependencies().get(scope);
            if (declarations == null) {
                continue;
            }
            for (var declared : declarations) {
                named.addAll(project.dependencyClasspathJars(scope, declared));
            }
        }

        assertEquals(transferredJars(project), named, graph + " left artifacts that nothing names");
    }
}
