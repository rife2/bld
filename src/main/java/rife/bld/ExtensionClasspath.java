/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld;

import rife.bld.dependencies.Dependency;
import rife.bld.dependencies.DependencySet;
import rife.bld.dependencies.ParallelDependencyResolver;
import rife.bld.dependencies.Repository;
import rife.bld.dependencies.Scope;
import rife.bld.dependencies.ArtifactRetriever;
import rife.bld.dependencies.VersionResolution;
import rife.bld.wrapper.Wrapper;
import rife.ioc.HierarchicalProperties;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Resolves the classpath jars of a single dependency of the extensions
 * that the bld wrapper declares.
 * <p>
 * Unlike the project dependencies, which are declared in the build file's
 * Java code, the extension declarations live in the wrapper properties on
 * disk, this class reads them the same way the wrapper does.
 * <p>
 * An instance holds the declarations it read when it was created, a
 * lookup creates a new instance so that a wrapper properties file that
 * changed is picked up. Downloading and purging the extension artifacts
 * themselves is done by {@code WrapperExtensionResolver} instead, which
 * the wrapper invokes before the build starts.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 3.0.0
 */
class ExtensionClasspath {
    private static final Dependency BLD_DEPENDENCY = new Dependency("com.uwyn.rife2", "bld");

    private final File libBldDirectory_;
    private final ArtifactRetriever retriever_;
    private final HierarchicalProperties properties_;
    private final VersionResolution resolution_;
    private final List<Repository> repositories_ = new ArrayList<>();
    private final DependencySet extensions_ = new DependencySet();

    private Declarations declarations_ = null;
    private DependencySet resolvedExtensions_ = null;

    /**
     * The declarations that the resolution of the extensions is based on.
     * <p>
     * The categories are kept apart, their string forms overlap: an
     * override renders exactly like the dependency string of an extension
     * with that version.
     */
    private record Declarations(List<String> repositories, List<String> extensions, List<String> overrides) {
    }

    ExtensionClasspath(File workDirectory, File libBldDirectory, ArtifactRetriever retriever) {
        libBldDirectory_ = libBldDirectory;
        retriever_ = retriever;

        var wrapper = new Wrapper();
        wrapper.currentDir(workDirectory);
        try {
            wrapper.initWrapperProperties(BldVersion.getVersion());
        } catch (IOException e) {
            throw new RuntimeException("Unable to read the bld wrapper properties.", e);
        }

        var properties = new HierarchicalProperties().parent(BuildExecutor.setupProperties(workDirectory));
        properties.putAll(wrapper.wrapperProperties());
        properties_ = properties;

        resolution_ = new VersionResolution(properties);
        Repository.resolveMavenLocal(properties);
        for (var repository : wrapper.repositories()) {
            var resolved = Repository.resolveRepository(properties, repository);
            if (!resolved.isUnresolved()) {
                repositories_.add(resolved);
            }
        }
        extensions_.addAll(wrapper.extensions().stream().map(d -> resolution_.overrideDependency(Dependency.parse(d))).toList());

        // the declarations are compared as their string forms, the set
        // equality of dependencies ignores their versions, and the version
        // overrides are part of them since they can change the resolution
        // of a transitive dependency without changing an extension
        declarations_ = new Declarations(
            repositories_.stream().map(Objects::toString).toList(),
            extensions_.stream().map(Objects::toString).toList(),
            resolution_.versionOverrides().entrySet().stream()
                .map(entry -> entry.getKey() + ":" + entry.getValue())
                .sorted()
                .toList());
    }

    private ClasspathJars.Target target() {
        // the wrapper transfers the modules into the same directory as the
        // other extension artifacts, there is no separate one
        return ClasspathJars.scopeTarget(libBldDirectory_, null);
    }

    boolean hasSameDeclarationsAs(ExtensionClasspath other) {
        return declarations_.equals(other.declarations_);
    }

    List<File> classpathJars(Dependency dependency, boolean offline) {
        var coordinate = ClasspathJars.coordinate(dependency);
        // the classpath hash is stored under a property of its own, so
        // writing it never makes the extension transfers of the wrapper
        // look done, it fingerprints the same declarations so that a
        // changed wrapper properties file invalidates it too
        var cache = new BldCache(libBldDirectory_, resolution_);
        cache.cacheExtensionClasspathHash(repositories_, extensions_);
        if (cache.isExtensionClasspathHashValid()) {
            var cached = cache.getCachedExtensionClasspath(coordinate);
            if (cached != null && !cached.isEmpty()) {
                // an entry that this configuration can't place is one to
                // resolve again, offline that resolution reaches for
                // repositories that aren't there and the stored names are
                // all there is
                if (offline || ClasspathJars.placesEveryEntry(List.of(target()), cached)) {
                    return ClasspathJars.resolveCachedFiles(List.of(target()), cached);
                }
            }
        }

        // the resolved set of all the extensions is reused across
        // lookups of different dependencies in the same build
        if (resolvedExtensions_ == null) {
            resolvedExtensions_ = new ParallelDependencyResolver(resolution_, retriever_, repositories_)
                .resolveAllDependencies(extensions_, Scope.compile, Scope.runtime);
        }

        var resolved_dependency = resolvedExtensions_.get(dependency);
        if (resolved_dependency == null) {
            throw new IllegalArgumentException("Dependency '" + coordinate + "' isn't part of the extensions of this project.");
        }

        // the extensions are resolved and transferred together, another
        // extension can raise the version of a transitive dependency,
        // resolving this tree on its own would return a version that
        // isn't the file that was transferred
        // the instance the resolution kept carries the exclusions of the
        // extension edge that won it, which are not the ones of the tree of
        // this dependency itself
        var root = new Dependency(resolved_dependency.groupId(), resolved_dependency.artifactId(),
            resolved_dependency.version(), resolved_dependency.classifier(), resolved_dependency.type());
        var transferred = List.of(new ClasspathJars.Transferred(resolvedExtensions_, target()));
        var transfer = new ClasspathJars.Transfer(properties_, resolution_, retriever_, repositories_);
        // the wrapper leaves bld itself out of the transfers, it already
        // runs the build
        var jars = ClasspathJars.jars(root, transferred, transfer, List.of(BLD_DEPENDENCY));

        // an empty classpath isn't stored, a stored empty value can't be
        // told apart from one that another tool truncated
        if (!jars.isEmpty()) {
            cache.cacheExtensionClasspath(coordinate, jars.stream().map(ClasspathJars.Jar::entry).toList());
            try {
                cache.writeCache();
            } catch (RuntimeException e) {
                // the classpath was resolved, a cache that can't be written
                // only makes the next lookup resolve it again
            }
        }
        return jars.stream().map(ClasspathJars.Jar::file).toList();
    }
}
