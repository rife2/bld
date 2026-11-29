/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld;

import rife.bld.dependencies.ArtifactRetriever;
import rife.bld.dependencies.Dependency;
import rife.bld.dependencies.DependencyResolver;
import rife.bld.dependencies.DependencySet;
import rife.bld.dependencies.Repository;
import rife.bld.dependencies.Scope;
import rife.bld.dependencies.VersionResolution;
import rife.ioc.HierarchicalProperties;

import java.io.File;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Turns the dependencies of a tree walk into the artifacts that were
 * transferred for them, and into the entries that store those artifacts
 * in the cache.
 * <p>
 * The tree of a single dependency is walked on its own, while the files on
 * disk are the ones that resolving and transferring a whole set of
 * dependencies produced. The versions and the directories are read back out
 * of those sets, which is what makes the two agree.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 3.1.0
 */
final class ClasspathJars {
    // a cached classpath entry is one marker character followed by the
    // file name, the marker stands for the directory the artifact was
    // transferred into so that the current directory configuration
    // decides where the entry points, the letters are stored on disk so
    // changing what one means needs a new classpath suffix in BldCache
    private static final char SCOPE_MARKER = 's';
    private static final char SCOPE_MODULES_MARKER = 'S';
    private static final char COMPILE_MARKER = 'c';
    private static final char COMPILE_MODULES_MARKER = 'C';
    private static final char RUNTIME_MARKER = 'r';
    private static final char RUNTIME_MODULES_MARKER = 'R';

    private ClasspathJars() {
    }

    record Target(File directory, File modulesDirectory, char marker, char modulesMarker) {
        File modulesDirectoryOrDefault() {
            return modulesDirectory == null ? directory : modulesDirectory;
        }

        char markerFor(boolean modular) {
            // the wrapper transfers a module next to the other extension
            // artifacts, it has no separate directory, the marker follows
            // the file
            return modular && modulesDirectory != null ? modulesMarker : marker;
        }
    }

    /**
     * A set of dependencies that one transfer wrote, and the directories it
     * wrote them into.
     */
    record Transferred(DependencySet dependencies, Target target) {
    }

    record Jar(File file, String entry) {
    }

    /**
     * What the artifacts were transferred with, enough to derive the file
     * that a transfer wrote.
     */
    record Transfer(HierarchicalProperties properties, VersionResolution resolution, ArtifactRetriever retriever, List<Repository> repositories) {
        /**
         * The transfer of a dependency writes it with the filename of its
         * actual artifact, snapshots are timestamped and the modular and
         * classpath jar types are regular jar files, modules also go into
         * their own directory.
         */
        File file(Dependency dependency, Target target) {
            var directory = dependency.isModularJar() ? target.modulesDirectoryOrDefault() : target.directory();

            // every repository ends up with the same file name, the version
            // of a snapshot is resolved once for all of them
            var transfer_locations = new DependencyResolver(resolution, retriever, repositories, dependency).getTransferLocations();
            if (transfer_locations.isEmpty()) {
                // without a repository to name the artifact, the modular and
                // classpath jar types are regular jar files just the same
                var jar = dependency.isModularJar() || dependency.isClasspathJar()
                    ? new Dependency(dependency.groupId(), dependency.artifactId(), dependency.version(), dependency.classifier())
                    : dependency;
                return new File(directory, jar.toFileName());
            }
            var transfer_location = transfer_locations.get(0);
            return new File(directory, transfer_location.substring(transfer_location.lastIndexOf('/') + 1));
        }
    }

    /**
     * The coordinate that a stored classpath is keyed by, the classifier and
     * the type are part of the identity of a dependency.
     */
    static String coordinate(Dependency dependency) {
        var coordinate = new StringBuilder(dependency.toArtifactString());
        if (!dependency.classifier().isEmpty()) {
            coordinate.append(':').append(dependency.classifier());
        }
        // a module and a plain jar of the same artifact are one declaration,
        // the resolved set doesn't distinguish them either
        if (!dependency.isModularJar() && !dependency.isClasspathJar() && !dependency.type().equals("jar")) {
            coordinate.append('@').append(dependency.type());
        }
        return coordinate.toString();
    }

    static Target scopeTarget(File directory, File modulesDirectory) {
        return new Target(directory, modulesDirectory, SCOPE_MARKER, SCOPE_MODULES_MARKER);
    }

    static Target compileTarget(File directory, File modulesDirectory) {
        return new Target(directory, modulesDirectory, COMPILE_MARKER, COMPILE_MODULES_MARKER);
    }

    static Target runtimeTarget(File directory, File modulesDirectory) {
        return new Target(directory, modulesDirectory, RUNTIME_MARKER, RUNTIME_MODULES_MARKER);
    }

    /**
     * Turns the entries of a cached classpath back into files, in the
     * directories that the current configuration points at.
     */
    static List<File> resolveCachedFiles(List<Target> targets, List<String> entries) {
        var directories = markerDirectories(targets);
        var first = targets.get(0);
        var fallback = first.directory() != null ? first.directory() : first.modulesDirectoryOrDefault();

        return entries.stream().map(entry -> {
            // an entry that this bld can't place keeps all of its
            // characters in the name, in the directory of the scope itself,
            // rather than naming a file in a directory it never came from
            var placed = placedFile(directories, entry);
            return placed != null ? placed : new File(fallback, entry);
        }).toList();
    }

    /**
     * Indicates whether every entry of a cached classpath is one that this
     * configuration can put back where a transfer wrote it.
     * <p>
     * Whether those files are on disk says nothing about the entries: the
     * lookup names what the resolution put on the classpath, and a
     * dependency whose artifact has no jar in any repository is named by a
     * resolution that no transfer ever writes.
     */
    static boolean placesEveryEntry(List<Target> targets, List<String> entries) {
        var directories = markerDirectories(targets);
        return entries.stream().allMatch(entry -> placedFile(directories, entry) != null);
    }

    private static Map<Character, File> markerDirectories(List<Target> targets) {
        var directories = new HashMap<Character, File>();
        for (var target : targets) {
            directories.put(target.marker(), target.directory());
            directories.put(target.modulesMarker(), target.modulesDirectoryOrDefault());
        }
        return directories;
    }

    /**
     * The file that an entry names, or {@code null} when this bld can't
     * place it. A name is what a transfer wrote into one directory, so an
     * unknown marker and a path are both entries to resolve again.
     */
    private static File placedFile(Map<Character, File> directories, String entry) {
        if (entry.isEmpty() || entry.indexOf('/') >= 0 || entry.indexOf(File.separatorChar) >= 0) {
            return null;
        }
        // a marker of a directory that this configuration doesn't have is
        // unknown to it just the same, a scope can hold only modules
        var directory = directories.get(entry.charAt(0));
        return directory == null ? null : new File(directory, entry.substring(1));
    }

    /**
     * Returns the jars of the tree of a dependency, as the artifacts that
     * were transferred for them. The dependencies in {@code untransferred}
     * are left out, and so are the ones that no transfer wrote.
     */
    static List<Jar> jars(Dependency dependency, List<Transferred> transferred, Transfer transfer, Collection<Dependency> untransferred) {
        var versions = new TransferredVersions(transfer.properties(), transferred);
        // the resolution can have raised the version of the dependency
        // itself, its tree is the one of the artifact that was transferred,
        // not the one of the declaration
        var root = versions.overrideDeclaredDependency(dependency);
        // the resolution of the whole set left out the dependencies that no
        // transfer wrote, and left out what they pull in along with them,
        // walking past one reaches a tree that isn't on the classpath
        var walked = new DependencyResolver(versions, transfer.retriever(), transfer.repositories(), root)
            .getAllDependencies(w -> instance(w, transferred) != null, Scope.compile, Scope.runtime);

        return walked.stream()
            // the artifacts of an untransferred dependency were transferred,
            // only the dependency itself stays off the classpath
            .filter(w -> !untransferred.contains(w))
            .map(w -> jar(w, transferred, transfer))
            .filter(Objects::nonNull)
            .toList();
    }

    /**
     * Returns the instance of a dependency that a transfer used, or
     * {@code null} when no transfer wrote it.
     */
    private static Dependency instance(Dependency walked, List<Transferred> transferred) {
        for (var wrote : transferred) {
            var instance = wrote.dependencies().get(walked);
            if (instance != null) {
                return instance;
            }
        }
        return null;
    }

    /**
     * Returns the jar of a dependency that a tree walk produced, or
     * {@code null} when it isn't part of the resolutions that transferred
     * the artifacts.
     * <p>
     * A raised version can reach a tree that an exclusion of another
     * declaration kept out of those resolutions.
     */
    private static Jar jar(Dependency walked, List<Transferred> transferred, Transfer transfer) {
        for (var wrote : transferred) {
            var instance = wrote.dependencies().get(walked);
            if (instance != null) {
                // the transfer used this dependency instance, its version and
                // type decide the file and the directory, both can differ
                // from what the tree walk produced
                var file = transfer.file(instance, wrote.target());
                return new Jar(file, wrote.target().markerFor(instance.isModularJar()) + file.getName());
            }
        }
        return null;
    }

    /**
     * Resolves the version of a dependency to the one of the artifact that
     * was transferred for it.
     * <p>
     * The lookup uses the full identity of the dependency so that a
     * classifier keeps the version of its own transfer.
     */
    static class TransferredVersions extends VersionResolution {
        private final List<Transferred> transferred_;

        TransferredVersions(HierarchicalProperties properties, List<Transferred> transferred) {
            super(properties);
            transferred_ = transferred;
        }

        @Override
        public Dependency overrideDeclaredDependency(Dependency declared) {
            return transferredVersion(super.overrideDeclaredDependency(declared));
        }

        @Override
        public Dependency overrideTransitiveDependency(Dependency transitive) {
            return transferredVersion(super.overrideTransitiveDependency(transitive));
        }

        private Dependency transferredVersion(Dependency dependency) {
            for (var wrote : transferred_) {
                var instance = wrote.dependencies().get(dependency);
                if (instance != null) {
                    return new Dependency(dependency.groupId(), dependency.artifactId(), instance.version(),
                        dependency.classifier(), dependency.type(), dependency.exclusions(), dependency.parent());
                }
            }
            return dependency;
        }
    }
}
