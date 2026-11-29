/*
 * Copyright 2001-2023 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.dependencies;

import rife.bld.dependencies.exceptions.*;
import rife.tools.exceptions.FileUtilsErrorException;

import java.io.*;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static rife.bld.dependencies.Dependency.*;

/**
 * Resolves a dependency within a list of Maven-compatible repositories.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 1.5
 */
public class DependencyResolver {
    private final VersionResolution resolution_;
    private final ArtifactRetriever retriever_;
    private final List<Repository> repositories_;
    private final Dependency dependency_;

    private MavenMetadata metadata_ = null;
    private MavenMetadata snapshotMetadata_ = null;

    /**
     * Creates a new resolver for a particular dependency.
     * <p>
     * The repositories will be checked in the order they're listed.
     *
     * @param resolution   the version resolution state that can be cached
     * @param retriever    the retriever to use to get artifacts
     * @param repositories the repositories to use for the resolution
     * @param dependency   the dependency to resolve
     * @since 2.0
     */
    public DependencyResolver(VersionResolution resolution, ArtifactRetriever retriever, List<Repository> repositories, Dependency dependency) {
        resolution_ = resolution;
        retriever_ = retriever;
        repositories_ = Repository.usable(repositories);
        dependency_ = dependency;
    }

    /**
     * Checks whether the dependency exists in any of the provided repositories.
     *
     * @return {@code true} if the dependency exists; {@code false} otherwise
     * @since 1.5
     */
    public boolean exists() {
        try {
            if (getMavenMetadata() == null) {
                return false;
            }
            if (!dependency_.version().equals(VersionNumber.UNKNOWN)) {
                return getMavenMetadata().getVersions().contains(dependency_.version());
            }
            return true;
        } catch (ArtifactNotFoundException | ArtifactRetrievalErrorException e) {
            return false;
        }
    }

    /**
     * Resolves the dependency version in the provided repositories.
     * <p>
     * When the dependency was defined without a specific version number,
     * the latest version number will be returned if the dependency exists.
     * If the dependency couldn't be found and no specific version number
     * was provided, {@linkplain VersionNumber#UNKNOWN} will be returned.
     *
     * @return the resolved version
     * @since 1.5
     */
    public Version resolveVersion() {
        var version = resolution_.overrideVersion(dependency_);
        if (version.equals(VersionNumber.UNKNOWN)) {
            return latestVersion();
        }
        return version;
    }

    /**
     * Retrieves the direct dependencies of the resolved dependency for the
     * provided scopes.
     *
     * @param scopes the scopes to return the direct dependencies for
     * @return the requested direct dependencies; or an empty {@linkplain DependencySet}
     * if no direct dependencies could be found or the dependency doesn't exist in
     * the provided repositories
     * @since 1.5
     */
    public DependencySet getDirectDependencies(Scope... scopes) {
        var pom_dependencies = getMavenPom(dependency_).getDependencies(scopes);
        var result = new DependencySet();
        for (var dependency : pom_dependencies) {
            result.add(resolution_.overrideTransitiveDependency(dependency.convertToDependency()));
        }
        return result;
    }

    /**
     * Retrieves all the transitive dependencies of the resolved dependency for the
     * provided scopes. This includes the dependency of this resolver also.
     * <p>
     * This can be a slow and expensive operation since querying continues through
     * the complete POM hierarchy until all transitive dependencies have been found.
     *
     * @param scopes the scopes to return the transitive dependencies for
     * @return the requested transitive dependencies; or an empty {@linkplain DependencySet}
     * if no transitive dependencies could be found or the dependency doesn't exist in
     * the provided repositories
     * @since 1.5
     */
    public DependencySet getAllDependencies(Scope... scopes) {
        return getAllDependencies(dependency -> true, scopes);
    }

    /**
     * Retrieves all the transitive dependencies of the resolved dependency for the
     * provided scopes, without resolving the dependencies of the ones that the
     * provided predicate rejects.
     * <p>
     * A rejected dependency is part of the result, its own tree is not walked and
     * its POM is not retrieved.
     *
     * @param descendInto the predicate that decides whether the dependencies of a
     *                    resolved dependency are resolved in turn, it is called for
     *                    every dependency the resolution considers, more than once
     *                    for one dependency and also for candidates that never reach
     *                    the result, so it may only depend on the identity of the
     *                    dependency it is given
     * @param scopes      the scopes to return the transitive dependencies for
     * @return the requested transitive dependencies; or an empty {@linkplain DependencySet}
     * if no transitive dependencies could be found or the dependency doesn't exist in
     * the provided repositories
     * @since 3.1.0
     */
    public DependencySet getAllDependencies(Predicate<Dependency> descendInto, Scope... scopes) {
        var prefetcher = new PomPrefetcher(resolution_, retriever_, repositories_);
        try {
            return getAllDependencies(prefetcher, descendInto, scopes);
        } finally {
            prefetcher.shutdown();
        }
    }

    DependencySet getAllDependencies(PomPrefetcher prefetcher, Scope... scopes) {
        return getAllDependencies(prefetcher, dependency -> true, scopes);
    }

    DependencySet getAllDependencies(PomPrefetcher prefetcher, Predicate<Dependency> descendInto, Scope... scopes) {
        var result = new DependencySet();
        var overridden = resolution_.overrideDeclaredDependency(dependency_);
        result.add(overridden);

        var dependency_queue = new ArrayList<PomDependency>();

        var parent = overridden;
        Set<PomDependency> next_dependencies = null;
        if (descendInto.test(overridden)) {
            next_dependencies = getMavenPom(parent).getDependencies(scopes);
        }

        while (parent != null && next_dependencies != null) {
            // remove any next dependencies that are already queued
            dependency_queue.forEach(next_dependencies::remove);
            // remove any next dependencies that match the current exclusion context
            final var exclusion_context = parent;
            next_dependencies.removeIf(it -> matchesExclusions(exclusion_context, it));
            // add all next dependencies to the queue
            dependency_queue.addAll(next_dependencies);
            // speculatively retrieve the POMs of the queued dependencies in
            // parallel so that they are cached when they're processed in order
            prefetcher.prefetch(next_dependencies, descendInto);

            // unless we find the next set of dependencies to add, stop resolving
            parent = null;
            next_dependencies = null;

            // iterate through the dependency queue until we find one that isn't
            // part of the results yet
            while (!dependency_queue.isEmpty()) {
                var candidate = dependency_queue.remove(0);
                var dependency = resolution_.overrideTransitiveDependency(candidate.convertToDependency());
                if (!result.contains(dependency)) {
                    result.add(dependency);

                    // we found a dependency that was added to the result, get its
                    // dependencies so that they can be added to the queue after
                    // filtering
                    if (descendInto.test(dependency)) {
                        parent = dependency;
                        next_dependencies = new DependencyResolver(resolution_, retriever_, repositories_, dependency).getMavenPom(parent).getDependencies(scopes);
                        break;
                    }
                }
            }
        }
        return result;
    }

    private boolean matchesExclusions(Dependency context, PomDependency checked) {
        while (context != null) {
            if (context.exclusions() != null) {
                for (var exclusion : context.exclusions()) {
                    if (exclusion.matches(checked)) {
                        return true;
                    }
                }
            }
            context = context.parent();
        }

        if (dependency_.exclusions() != null) {
            for (var exclusion : dependency_.exclusions()) {
                if (exclusion.matches(checked)) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * Retrieves all the versions of the resolved dependency.
     *
     * @return this dependency's version list; or an empty list if the dependency
     * couldn't be found in the provided repositories
     * @since 1.5
     */
    public List<Version> listVersions() {
        return getMavenMetadata().getVersions();
    }

    /**
     * Retrieves the latest version of the resolved dependency.
     *
     * @return this dependency's latest version; or {@link VersionNumber#UNKNOWN}
     * if the dependency couldn't be found in the provided repositories
     * @since 1.5
     */
    public Version latestVersion() {
        return getMavenMetadata().getLatest();
    }

    /**
     * Retrieves the release version of the resolved dependency.
     *
     * @return this dependency's release version; or {@link VersionNumber#UNKNOWN}
     * if the dependency couldn't be found in the provided repositories
     * @since 1.5
     */
    public Version releaseVersion() {
        return getMavenMetadata().getRelease();
    }

    /**
     * Transfers the artifacts for the resolved dependency into the provided directory.
     * <p>
     * The destination directory must exist and be writable.
     *
     * @param directory the directory to transfer the dependency artifact into
     * @return the artifact that was successfully transferred; or {@code null} if no artifact was transferred
     * @throws DependencyTransferException when an error occurred during the transfer
     * @since 1.5.10
     */
    public RepositoryArtifact transferIntoDirectory(File directory)
    throws DependencyTransferException {
        DependencyTransferException transient_failure = null;
        for (var artifact : getTransferArtifacts()) {
            try {
                if (retriever_.transferIntoDirectory(artifact, directory)) {
                    return artifact;
                }
            } catch (IOException e) {
                // a transient issue with this repository, try the next one
                // before giving up
                transient_failure = rememberFailure(transient_failure, new DependencyTransferException(dependency_, artifact.location(), directory, e));
            }
        }

        // transient failures never degrade into a null not-found result,
        // an artifact that couldn't be transferred might still exist
        if (transient_failure != null) {
            throw transient_failure;
        }
        return null;
    }

    /**
     * Retrieve the repositories that are used by this dependency resolver.
     *
     * @return the dependency resolver's repositories
     * @since 1.5
     */
    public List<Repository> repositories() {
        return repositories_;
    }

    /**
     * Retrieve the dependency that is resolved.
     *
     * @return the resolved dependency
     * @since 1.5
     */
    public Dependency dependency() {
        return dependency_;
    }

    /**
     * Returns the version resolution state that can be cached.
     *
     * @return the version resolution state
     * @since 2.0
     */
    public VersionResolution resolution() {
        return resolution_;
    }

    /**
     * Retrieves all the potential locations for the dependency
     * within the provided repositories.
     *
     * @return a list of potential transfer locations
     * @since 1.5.10
     */
    public List<String> getTransferLocations() {
        return getTransferArtifacts().stream().map(RepositoryArtifact::location).toList();
    }

    /**
     * Returns the main Maven metadata for this dependency
     *
     * @return this dependency's metadata
     * @since 1.5.8
     */
    public MavenMetadata getMavenMetadata() {
        if (metadata_ == null) {
            var locations = getMetadataLocations();
            metadata_ = parseMavenMetadata(locations);
        }

        return metadata_;
    }

    /**
     * THe Maven metadata with snapshot information when this is a snapshot version.
     *
     * @return Maven metadata if this is a snapshot dependency version; or
     * {@code null} if this version is not a snapshot
     * @since 1.5.8
     */
    public MavenMetadata getSnapshotMavenMetadata() {
        if (snapshotMetadata_ == null) {
            final var version = resolveVersion();
            if (version.isSnapshot()) {
                var locations = getSnapshotMetadataLocations();
                snapshotMetadata_ = parseMavenMetadata(locations);
            }
        }

        return snapshotMetadata_;
    }

    private List<RepositoryArtifact> getTransferArtifacts() {
        final var version = resolveVersion();
        final Version pom_version;
        if (version.isSnapshot()) {
            var metadata = getSnapshotMavenMetadata();
            pom_version = metadata.getSnapshot();
        } else {
            pom_version = version;
        }

        return getArtifactLocations().stream().map(a -> {
            var result = new StringBuilder();
            result.append(version).append('/').append(dependency_.artifactId()).append('-').append(pom_version);
            if (!dependency_.classifier().isEmpty()) {
                result.append('-').append(dependency_.classifier());
            }
            var type = dependency_.type();
            if (type == null || TYPE_JAR.equals(type) || TYPE_MODULAR_JAR.equals(type) || TYPE_CLASSPATH_JAR.equals(type)) {
                type = "jar";
            }
            result.append('.').append(type);

            return a.appendPath(result.toString());
        }).toList();
    }

    // Some published documents start with a UTF-8 byte order mark, for
    // instance dk.brics.automaton:automaton:1.11-8 on Maven Central. Maven
    // reads them, but once the bytes are decoded into a string the mark is
    // a character in front of the document and the XML parser refuses it
    // with "Content is not allowed in prolog".
    private static String stripByteOrderMark(String content) {
        if (content != null && !content.isEmpty() && content.charAt(0) == '\uFEFF') {
            return content.substring(1);
        }
        return content;
    }

    private List<RepositoryArtifact> getArtifactLocations() {
        return repositories_.stream().map(repository -> new RepositoryArtifact(repository, repository.getArtifactLocation(dependency_))).toList();
    }

    private List<RepositoryArtifact> getMetadataLocations() {
        return getArtifactLocations().stream().map(a -> a.appendPath(a.repository().getMetadataName())).toList();
    }

    private List<RepositoryArtifact> getSnapshotMetadataLocations() {
        var version = resolveVersion();
        return getArtifactLocations().stream().map(a -> a.appendPath(version + "/" + a.repository().getMetadataName())).toList();
    }

    private MavenMetadata parseMavenMetadata(List<RepositoryArtifact> artifacts) {
        var retrieved = retrieveFirstAvailable(artifacts, "metadata locations");

        var xml = new Xml2MavenMetadata();
        if (!xml.processXml(stripByteOrderMark(retrieved.content()))) {
            throw new DependencyXmlParsingErrorException(dependency_, retrieved.artifact().location(), xml.getErrors());
        }

        return xml;
    }

    private record RetrievedArtifact(RepositoryArtifact artifact, String content) {
    }

    private RetrievedArtifact retrieveFirstAvailable(List<RepositoryArtifact> artifacts, String locationsDescription) {
        ArtifactRetrievalErrorException transient_failure = null;
        for (var artifact : artifacts) {
            try {
                return new RetrievedArtifact(artifact, retriever_.readString(artifact));
            } catch (FileUtilsErrorException e) {
                if (e.getCause() instanceof FileNotFoundException) {
                    continue;
                }
                // a transient issue with this repository, try the next one
                // before giving up
                transient_failure = rememberFailure(transient_failure, new ArtifactRetrievalErrorException(dependency_, artifact.location(), e));
            }
        }

        // transient failures never degrade into not-found, an artifact
        // that couldn't be retrieved might still exist
        if (transient_failure != null) {
            throw transient_failure;
        }

        throw notFound(artifacts, locationsDescription);
    }

    private ArtifactNotFoundException notFound(List<RepositoryArtifact> artifacts, String locationsDescription) {
        var location = artifacts.stream().map(RepositoryArtifact::location).collect(Collectors.joining(", "));
        if (location.isEmpty()) {
            if (repositories_.isEmpty()) {
                location = "[no repositories defined]";
            }
            else {
                location = "[no " + locationsDescription + " defined]";
            }
        }
        return new ArtifactNotFoundException(dependency_, location);
    }

    private static <T extends Throwable> T rememberFailure(T remembered, T failure) {
        if (remembered == null) {
            return failure;
        }
        remembered.addSuppressed(failure);
        return remembered;
    }

    private List<RepositoryArtifact> getPomLocations() {
        final var version = resolveVersion();
        final Version pom_version;
        if (version.isSnapshot()) {
            var metadata = getSnapshotMavenMetadata();
            pom_version = metadata.getSnapshot();
        } else {
            pom_version = version;
        }

        return getArtifactLocations().stream().map(a -> a.appendPath(version + "/" + dependency_.artifactId() + "-" + pom_version + ".pom")).toList();
    }

    Xml2MavenPom getMavenPom(Dependency parent) {
        var artifacts = getPomLocations();
        ArtifactRetrievalErrorException transient_failure = null;
        DependencyXmlParsingErrorException parsing_failure = null;

        for (var artifact : artifacts) {
            String content;
            try {
                content = retriever_.readString(artifact);
            } catch (FileUtilsErrorException e) {
                if (e.getCause() instanceof FileNotFoundException) {
                    continue;
                }
                // a transient issue with this repository, try the next one
                // before giving up
                transient_failure = rememberFailure(transient_failure, new ArtifactRetrievalErrorException(dependency_, artifact.location(), e));
                continue;
            }

            content = stripByteOrderMark(content);

            var xml = new Xml2MavenPom(parent, resolution_, retriever_, repositories_);
            // first pass only extracts the properties from the pom, the second
            // parses all the rest so that they are available anywhere
            if (xml.processXml(content) && xml.processXml(content)) {
                return xml;
            }
            // a repository that hands out a truncated document answers with a
            // success, so a pom that doesn't parse is as good a reason to try
            // the next repository as one that never arrived
            parsing_failure = rememberFailure(parsing_failure, new DependencyXmlParsingErrorException(dependency_, artifact.location(), xml.getErrors()));
        }

        if (transient_failure != null) {
            throw transient_failure;
        }
        if (parsing_failure != null) {
            throw parsing_failure;
        }
        throw notFound(artifacts, "pom locations");
    }
}
