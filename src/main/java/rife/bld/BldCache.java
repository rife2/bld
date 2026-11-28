/*
 * Copyright 2001-2023 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld;

import rife.bld.dependencies.DependencyScopes;
import rife.bld.dependencies.DependencySet;
import rife.bld.dependencies.Scope;
import rife.bld.dependencies.Repository;
import rife.bld.dependencies.VersionResolution;
import rife.bld.wrapper.Wrapper;
import rife.tools.StringUtils;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

/**
 * Provides functionalities related to dependency hashing and caching.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 2.0
 */
public class BldCache {
    /**
     * Represents the name of a cache file used by bld.
     * @since 2.0
     */
    public static final String BLD_CACHE = "bld.cache";

    private static final String PROPERTY_SUFFIX_HASH = ".hash";
    private static final String PROPERTY_SUFFIX_LOCAL = ".local";
    private static final String PROPERTY_SUFFIX_DOWNLOAD_SOURCES = ".download.sources";
    private static final String PROPERTY_SUFFIX_DOWNLOAD_JAVADOC = ".download.javadoc";
    private static final String PROPERTY_SUFFIX_DEPENDENCY_TREE = ".dependency.tree";

    private static final String WRAPPER_PROPERTIES_HASH = Wrapper.WRAPPER_PROPERTIES + PROPERTY_SUFFIX_HASH;
    private static final String BLD_BUILD_HASH = "bld-build" + PROPERTY_SUFFIX_HASH;

    // the entries that bld 3.0.0 and 3.0.1 stored come from a dependency
    // tree that was resolved on its own, their versions and directories
    // can differ from the artifacts that were transferred, the suffix
    // changed so that they're discarded instead of read
    private static final String PROPERTY_SUFFIX_CLASSPATH = ".classpath2.";
    // the hash key must not start with the prefix of the entries, the
    // sweep that a changed hash performs would remove it
    private static final String PROPERTY_SUFFIX_CLASSPATH_HASH = ".classpath2hash";
    private static final String PROPERTY_SUFFIX_CLASSPATH_LEGACY = ".classpath.";

    private static final String PROPERTY_EXTENSIONS_PREFIX = "bld.extensions";
    private static final String PROPERTY_EXTENSIONS_HASH = PROPERTY_EXTENSIONS_PREFIX + PROPERTY_SUFFIX_HASH;
    private static final String PROPERTY_EXTENSIONS_LOCAL = PROPERTY_EXTENSIONS_PREFIX + PROPERTY_SUFFIX_LOCAL;
    private static final String PROPERTY_EXTENSIONS_DOWNLOAD_SOURCES = PROPERTY_EXTENSIONS_PREFIX + PROPERTY_SUFFIX_DOWNLOAD_SOURCES;
    private static final String PROPERTY_EXTENSIONS_DOWNLOAD_JAVADOC = PROPERTY_EXTENSIONS_PREFIX + PROPERTY_SUFFIX_DOWNLOAD_JAVADOC;
    private static final String PROPERTY_EXTENSIONS_DEPENDENCY_TREE = PROPERTY_EXTENSIONS_PREFIX + PROPERTY_SUFFIX_DEPENDENCY_TREE;
    private static final String PROPERTY_EXTENSIONS_CLASSPATH_PREFIX = PROPERTY_EXTENSIONS_PREFIX + PROPERTY_SUFFIX_CLASSPATH;
    private static final String PROPERTY_EXTENSIONS_CLASSPATH_HASH = PROPERTY_EXTENSIONS_PREFIX + PROPERTY_SUFFIX_CLASSPATH_HASH;
    private static final String PROPERTY_EXTENSIONS_CLASSPATH_LEGACY_PREFIX = PROPERTY_EXTENSIONS_PREFIX + PROPERTY_SUFFIX_CLASSPATH_LEGACY;

    private static final String PROPERTY_DEPENDENCIES_PREFIX = "bld.dependencies";
    private static final String PROPERTY_DEPENDENCIES_HASH = PROPERTY_DEPENDENCIES_PREFIX + PROPERTY_SUFFIX_HASH;
    private static final String PROPERTY_DEPENDENCIES_DOWNLOAD_SOURCES = PROPERTY_DEPENDENCIES_PREFIX + PROPERTY_SUFFIX_DOWNLOAD_SOURCES;
    private static final String PROPERTY_DEPENDENCIES_DOWNLOAD_JAVADOC = PROPERTY_DEPENDENCIES_PREFIX + PROPERTY_SUFFIX_DOWNLOAD_JAVADOC;
    private static final String PROPERTY_DEPENDENCIES_COMPILE_DEPENDENCY_TREE = PROPERTY_DEPENDENCIES_PREFIX + ".compile" + PROPERTY_SUFFIX_DEPENDENCY_TREE;
    private static final String PROPERTY_DEPENDENCIES_PROVIDED_DEPENDENCY_TREE = PROPERTY_DEPENDENCIES_PREFIX + ".provided" + PROPERTY_SUFFIX_DEPENDENCY_TREE;
    private static final String PROPERTY_DEPENDENCIES_RUNTIME_DEPENDENCY_TREE = PROPERTY_DEPENDENCIES_PREFIX + ".runtime" + PROPERTY_SUFFIX_DEPENDENCY_TREE;
    private static final String PROPERTY_DEPENDENCIES_TEST_DEPENDENCY_TREE = PROPERTY_DEPENDENCIES_PREFIX + ".test" + PROPERTY_SUFFIX_DEPENDENCY_TREE;
    private static final String PROPERTY_DEPENDENCIES_CLASSPATH_PREFIX = PROPERTY_DEPENDENCIES_PREFIX + PROPERTY_SUFFIX_CLASSPATH;
    private static final String PROPERTY_DEPENDENCIES_CLASSPATH_HASH = PROPERTY_DEPENDENCIES_PREFIX + PROPERTY_SUFFIX_CLASSPATH_HASH;
    private static final String PROPERTY_DEPENDENCIES_CLASSPATH_LEGACY_PREFIX = PROPERTY_DEPENDENCIES_PREFIX + PROPERTY_SUFFIX_CLASSPATH_LEGACY;

    private final File cacheDir_;
    private final VersionResolution resolution_;
    private String extensionsHash_;
    private Boolean extensionsDownloadSources_;
    private Boolean extensionsDownloadJavadocs_;
    private List<File> extensionsLocalArtifacts_;
    private String extensionsDependencyTree_;
    private String dependenciesHash_;
    private String extensionClasspathHash_;
    private String dependencyClasspathHash_;
    private boolean clearExtensionClasspaths_ = false;
    private boolean clearDependencyClasspaths_ = false;
    private final Map<String, String> extensionClasspaths_ = new LinkedHashMap<>();
    private final Map<String, String> dependencyClasspaths_ = new LinkedHashMap<>();
    private Boolean dependenciesDownloadSources_;
    private Boolean dependenciesDownloadJavadocs_;
    private String dependenciesCompileDependencyTree_;
    private String dependenciesProvidedDependencyTree_;
    private String dependenciesRuntimeDependencyTree_;
    private String dependenciesTestDependencyTree_;

    /**
     * Creates a new {@code BldCache} instance.
     *
     * @param cacheDir the directory where the bld cache file is stored
     * @param resolution the version resolution that should be used when needed during the cache operations
     * @since 2.0
     */
    public BldCache(File cacheDir, VersionResolution resolution) {
        cacheDir_ = cacheDir;
        resolution_ = resolution;

        new File(cacheDir, WRAPPER_PROPERTIES_HASH).delete();
        new File(cacheDir, BLD_BUILD_HASH).delete();
    }

    /**
     * Calculates the hash that corresponds to the provided repositories and extensions.
     * <p>
     * Every place that reads the extensions of a project has to arrive at the same hash,
     * this takes the resolved repositories and extension dependencies so that their
     * textual form is always derived the same way.
     *
     * @param repositories the resolved repositories to include into the hash
     * @param extensions   the resolved extension dependencies to include into the hash
     * @since 3.0.0
     * @see #cacheExtensionsHash(Collection, Collection)
     */
    public void cacheExtensionsHash(List<Repository> repositories, DependencySet extensions) {
        cacheExtensionsHash(
            repositories.stream().map(Objects::toString).toList(),
            extensions.stream().map(Objects::toString).toList());
    }

    /**
     * Calculates the hash that corresponds to the provided repositories and extensions.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     *
     * @param repositories the repositories to include into the hash
     * @param extensions the extensions to include into the hash
     * @since 2.0
     * @see #isExtensionsHashValid()
     * @see #isExtensionsCacheValid()
     * @see #writeCache()
     */
    public void cacheExtensionsHash(Collection<String> repositories, Collection<String> extensions) {
        extensionsHash_ = extensionsFingerprint(repositories, extensions);
    }

    private String extensionsFingerprint(Collection<String> repositories, Collection<String> extensions) {
        var overrides_fp = String.join("\n", resolution_.versionOverrides().entrySet().stream().map(e -> e.getKey() + ":" + e.getValue()).toList());
        var repositories_fp = String.join("\n", repositories);
        var extensions_fp = String.join("\n", extensions);
        return digest(overrides_fp + "\n" + repositories_fp + "\n" + extensions_fp + "\n");
    }

    private static String digest(String fingerprint) {
        try {
            var digest = MessageDigest.getInstance("SHA-1");
            digest.update(fingerprint.getBytes(StandardCharsets.UTF_8));
            return StringUtils.encodeHexLower(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            // should not happen
            throw new RuntimeException(e);
        }
    }

    /**
     * Determined whether the extensions hash stored in this {@code BldCache} instance is the same as the one stored
     * in the cache on disk.
     *
     * @return {@code true} is the extensions hash is the same; or {@code false} otherwise
     * @since 2.0
     * @see #cacheExtensionsHash
     * @see #isExtensionsCacheValid
     */
    public boolean isExtensionsHashValid() {
        return validateExtensionsHash(extensionsHash_);
    }

    /**
     * Sets which other artifacts should be downloaded besides main jars for the extensions.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     *
     * @param downloadSources whether the extensions sources should be downloaded or not
     * @param downloadJavadoc whether the extensions javadocs should be downloaded or not
     * @since 2.0
     * @see #isExtensionsCacheValid()
     * @see #writeCache()
     */
    public void cacheExtensionsDownloads(boolean downloadSources, boolean downloadJavadoc) {
        extensionsDownloadSources_ = downloadSources;
        extensionsDownloadJavadocs_ = downloadJavadoc;
    }

    /**
     * Sets which local artifacts were used by the transfer of the extensions into the project.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     *
     * @param extensionsLocalArtifacts the list of extension files that were pulled from local storage
     * @since 2.0
     * @see #isExtensionsCacheValid()
     * @see #writeCache()
     */
    public void cacheExtensionsLocalArtifacts(List<File> extensionsLocalArtifacts) {
        extensionsLocalArtifacts_ = extensionsLocalArtifacts;
    }

    /**
     * Sets the textual presentation of the extensions dependency tree.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     *
     * @param dependencyTree the textual presentation of the extensions dependency tree
     * @since 2.0
     * @see #getCachedExtensionsDependencyTree
     * @see #writeCache()
     */
    public void cacheExtensionsDependencyTree(String dependencyTree) {
        extensionsDependencyTree_ = dependencyTree;
    }

    /**
     * Retrieves the textual presentation of the extensions dependency tree from the cache state on disk.
     *
     * @return the cached textual presentation of the extensions dependency tree; or {@code null} of this dependency
     * tree wasn't found in the stored cache
     * @since 2.0
     * @see #cacheExtensionsDependencyTree
     */
    public String getCachedExtensionsDependencyTree() {
        return hashProperties().getProperty(PROPERTY_EXTENSIONS_DEPENDENCY_TREE);
    }

    /**
     * Determines whether the extensions state stored in this {@code BldCache} instance is the same as the state of the cache on disk.
     *
     * @return {@code true} if state is identical; or {@code false} otherwise
     * @since 2.0
     * @see #cacheExtensionsHash
     * @see #cacheExtensionsDownloads
     * @see #cacheExtensionsLocalArtifacts
     */
    public boolean isExtensionsCacheValid() {
        var properties = hashProperties();
        if (properties.isEmpty()) {
            return false;
        }

        if (extensionsDownloadSources_ != Boolean.parseBoolean(properties.getProperty(PROPERTY_EXTENSIONS_DOWNLOAD_SOURCES))) {
            return false;
        }

        if (extensionsDownloadJavadocs_ != Boolean.parseBoolean(properties.getProperty(PROPERTY_EXTENSIONS_DOWNLOAD_JAVADOC))) {
            return false;
        }

        return validateExtensionsHash(extensionsHash_);
    }

    private boolean validateExtensionsHash(String hash) {
        var properties = hashProperties();
        if (properties.isEmpty()) {
            return false;
        }

        if (!hash.equals(properties.getProperty(PROPERTY_EXTENSIONS_HASH))) {
            return false;
        }

        return areLocalExtensionArtifactsUnchanged(properties);
    }

    private boolean areLocalExtensionArtifactsUnchanged(Properties properties) {
        var local_files = properties.getProperty(PROPERTY_EXTENSIONS_LOCAL);
        if (local_files != null && !local_files.isEmpty()) {
            var lines = StringUtils.split(local_files, "\n");
            if (!lines.isEmpty()) {
                // other lines are last modified timestamps of local files
                // that were dependency artifacts
                while (!lines.isEmpty()) {
                    var line = lines.get(0);
                    var parts = line.split(":", 2);
                    // verify that the local file has the same modified timestamp still
                    if (parts.length == 2) {
                        var file = new File(parts[1]);
                        if (!file.exists() || !file.canRead() || file.lastModified() != Long.parseLong(parts[0])) {
                            break;
                        }
                    } else {
                        break;
                    }
                    lines.remove(0);
                }

                // there were no invalid lines, so the hash file contents are valid
                return lines.isEmpty();
            }
        }

        return true;
    }

    /**
     * Calculates the hash that corresponds to the provided repositories and dependencies.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     *
     * @param repositories the repositories to include into the hash
     * @param dependencies the dependencies to include into the hash
     * @since 2.0
     * @see #isDependenciesHashValid()
     * @see #isDependenciesCacheValid()
     * @see #writeCache()
     */
    public void cacheDependenciesHash(List<Repository> repositories, DependencyScopes dependencies) {
        dependenciesHash_ = dependenciesFingerprint(repositories, dependencies);
    }

    private String dependenciesFingerprint(List<Repository> repositories, DependencyScopes dependencies) {
        var finger_print = new StringBuilder();
        finger_print.append(String.join("\n", resolution_.versionOverrides().entrySet().stream().map(e -> e.getKey() + ":" + e.getValue()).toList()));
        for (var repository : repositories) {
            finger_print.append(repository.toString());
            finger_print.append('\n');
        }
        for (var entry : dependencies.entrySet()) {
            finger_print.append(entry.getKey());
            finger_print.append('\n');
            if (entry.getValue() != null) {
                for (var bom : entry.getValue().boms()) {
                    finger_print.append(bom.toString());
                    finger_print.append('\n');
                }
                for (var dependency : entry.getValue()) {
                    finger_print.append(dependency.toString());
                    finger_print.append('\n');
                }
            }
        }

        return digest(finger_print.toString());
    }

    /**
     * Determined whether the dependencies hash stored in this {@code BldCache} instance is the same as the one stored
     * in the cache on disk.
     *
     * @return {@code true} is the dependencies hash is the same; or {@code false} otherwise
     * @since 2.0
     * @see #cacheDependenciesHash
     * @see #isDependenciesCacheValid
     */
    public boolean isDependenciesHashValid() {
        return validateDependenciesHash(dependenciesHash_);
    }

    /**
     * Sets which other artifacts should be downloaded besides main jars for the dependencies.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     *
     * @param downloadSources whether the dependencies sources should be downloaded or not
     * @param downloadJavadoc whether the dependencies javadocs should be downloaded or not
     * @since 2.0
     * @see #isDependenciesCacheValid()
     * @see #writeCache()
     */
    public void cacheDependenciesDownloads(boolean downloadSources, boolean downloadJavadoc) {
        dependenciesDownloadSources_ = downloadSources;
        dependenciesDownloadJavadocs_ = downloadJavadoc;
    }

    /**
     * Sets the textual presentation of the compile scope dependency tree.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     *
     * @param compileTree the textual presentation of the compile scope dependency tree
     * @since 2.0
     * @see #getCachedDependenciesCompileDependencyTree
     * @see #writeCache()
     */
    public void cacheDependenciesCompileDependencyTree(String compileTree) {
        dependenciesCompileDependencyTree_ = compileTree;
    }

    /**
     * Retrieves the textual presentation of the compile scope dependency tree from the cache state on disk.
     *
     * @return the cached textual presentation of the compile scope dependency tree; or {@code null} of this dependency
     * tree wasn't found in the stored cache
     * @since 2.0
     * @see #cacheDependenciesCompileDependencyTree
     */
    public String getCachedDependenciesCompileDependencyTree() {
        return hashProperties().getProperty(PROPERTY_DEPENDENCIES_COMPILE_DEPENDENCY_TREE);
    }

    /**
     * Sets the textual presentation of the provided scope dependency tree.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     *
     * @param providedTree the textual presentation of the provided scope dependency tree
     * @since 2.0
     * @see #getCachedDependenciesProvidedDependencyTree
     * @see #writeCache()
     */
    public void cacheDependenciesProvidedDependencyTree(String providedTree) {
        dependenciesProvidedDependencyTree_ = providedTree;
    }

    /**
     * Retrieves the textual presentation of the provided scope dependency tree from the cache state on disk.
     *
     * @return the cached textual presentation of the provided scope dependency tree; or {@code null} of this dependency
     * tree wasn't found in the stored cache
     * @since 2.0
     * @see #cacheDependenciesProvidedDependencyTree
     */
    public String getCachedDependenciesProvidedDependencyTree() {
        return hashProperties().getProperty(PROPERTY_DEPENDENCIES_PROVIDED_DEPENDENCY_TREE);
    }

    /**
     * Sets the textual presentation of the runtime scope dependency tree.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     *
     * @param runtimeTree the textual presentation of the runtime scope dependency tree
     * @since 2.0
     * @see #getCachedDependenciesRuntimeDependencyTree
     * @see #writeCache()
     */
    public void cacheDependenciesRuntimeDependencyTree(String runtimeTree) {
        dependenciesRuntimeDependencyTree_ = runtimeTree;
    }

    /**
     * Retrieves the textual presentation of the runtime scope dependency tree from the cache state on disk.
     *
     * @return the cached textual presentation of the runtime scope dependency tree; or {@code null} of this dependency
     * tree wasn't found in the stored cache
     * @since 2.0
     * @see #cacheDependenciesRuntimeDependencyTree
     */
    public String getCachedDependenciesRuntimeDependencyTree() {
        return hashProperties().getProperty(PROPERTY_DEPENDENCIES_RUNTIME_DEPENDENCY_TREE);
    }

    /**
     * Sets the textual presentation of the test scope dependency tree.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     *
     * @param testTree the textual presentation of the test scope dependency tree
     * @since 2.0
     * @see #getCachedDependenciesTestDependencyTree
     * @see #writeCache()
     */
    public void cacheDependenciesTestDependencyTree(String testTree) {
        dependenciesTestDependencyTree_ = testTree;
    }

    /**
     * Retrieves the textual presentation of the test scope dependency tree from the cache state on disk.
     *
     * @return the cached textual presentation of the test scope dependency tree; or {@code null} of this dependency
     * tree wasn't found in the stored cache
     * @since 2.0
     * @see #cacheDependenciesTestDependencyTree
     */
    public String getCachedDependenciesTestDependencyTree() {
        return hashProperties().getProperty(PROPERTY_DEPENDENCIES_TEST_DEPENDENCY_TREE);
    }

    /**
     * Determines whether the dependencies state stored in this {@code BldCache} instance is the same as the state of the cache on disk.
     *
     * @return {@code true} if state is identical; or {@code false} otherwise
     * @since 2.0
     * @see #cacheDependenciesHash
     * @see #cacheDependenciesDownloads
     */
    public boolean isDependenciesCacheValid() {
        var properties = hashProperties();
        if (properties.isEmpty()) {
            return false;
        }

        if (dependenciesDownloadSources_ != Boolean.parseBoolean(properties.getProperty(PROPERTY_DEPENDENCIES_DOWNLOAD_SOURCES))) {
            return false;
        }

        if (dependenciesDownloadJavadocs_ != Boolean.parseBoolean(properties.getProperty(PROPERTY_DEPENDENCIES_DOWNLOAD_JAVADOC))) {
            return false;
        }

        return validateDependenciesHash(dependenciesHash_);
    }

    private boolean validateDependenciesHash(String hash) {
        var properties = hashProperties();
        if (properties.isEmpty()) {
            return false;
        }

        return hash.equals(properties.getProperty(PROPERTY_DEPENDENCIES_HASH));
    }

    private void writeClasspaths(Properties properties) {
        properties.keySet().removeIf(key -> key.toString().startsWith(PROPERTY_EXTENSIONS_CLASSPATH_LEGACY_PREFIX) ||
                                            key.toString().startsWith(PROPERTY_DEPENDENCIES_CLASSPATH_LEGACY_PREFIX));
        // a transfer of one of the two doesn't touch the artifacts of the
        // other, discarding both would resolve them again for nothing
        if (clearExtensionClasspaths_) {
            clearClasspaths(properties, PROPERTY_EXTENSIONS_CLASSPATH_HASH, PROPERTY_EXTENSIONS_CLASSPATH_PREFIX);
        } else {
            storeClasspaths(properties, extensionClasspathHash_, PROPERTY_EXTENSIONS_CLASSPATH_HASH, PROPERTY_EXTENSIONS_CLASSPATH_PREFIX, extensionClasspaths_);
        }
        if (clearDependencyClasspaths_) {
            clearClasspaths(properties, PROPERTY_DEPENDENCIES_CLASSPATH_HASH, PROPERTY_DEPENDENCIES_CLASSPATH_PREFIX);
        } else {
            storeClasspaths(properties, dependencyClasspathHash_, PROPERTY_DEPENDENCIES_CLASSPATH_HASH, PROPERTY_DEPENDENCIES_CLASSPATH_PREFIX, dependencyClasspaths_);
        }
    }

    private static void clearClasspaths(Properties properties, String hashKey, String prefix) {
        properties.remove(hashKey);
        properties.keySet().removeIf(key -> key.toString().startsWith(prefix));
    }

    private static void storeClasspaths(Properties properties, String hash, String hashKey, String prefix, Map<String, String> classpaths) {
        if (hash == null) {
            return;
        }
        if (!hash.equals(properties.get(hashKey))) {
            properties.put(hashKey, hash);
            properties.keySet().removeIf(key -> key.toString().startsWith(prefix));
        }
        classpaths.forEach((coordinate, jars) -> properties.put(prefix + coordinate, jars));
    }

    private File getCacheFile() {
        return new File(cacheDir_, BLD_CACHE);
    }

    private Properties hashProperties() {
        var properties = new Properties();
        if (getCacheFile().exists()) {
            try {
                // the cache holds dependency trees with box drawing
                // characters, the platform charset can't encode those on
                // every JVM and would corrupt them
                try (var reader = new BufferedReader(new FileReader(getCacheFile(), StandardCharsets.UTF_8))) {
                    properties.load(reader);
                }
            } catch (IOException | IllegalArgumentException e) {
                // a cache that can't be read is one that will be written
                // again, a malformed unicode escape throws the second
            }
        }
        return properties;
    }

    /**
     * Sets the resolved classpath entries of a single extension
     * dependency, to store with {@link #writeCache()}.
     * <p>
     * The entries are only meaningful while the extension classpath hash is
     * valid, check {@link #isExtensionClasspathHashValid()} before using
     * them. Without {@link #cacheExtensionClasspathHash(List, DependencySet)} they aren't stored.
     *
     * @param coordinate the {@code groupId:artifactId} of the dependency, with
     *                   its classifier and its type when those are part of its identity
     * @param entries    the entries of its transitive classpath, stored and
     *                   returned as they are
     * @see #getCachedExtensionClasspath
     * @since 3.0.0
     */
    public void cacheExtensionClasspath(String coordinate, List<String> entries) {
        extensionClasspaths_.put(coordinate, String.join("\n", entries));
    }

    /**
     * Calculates the hash that corresponds to the stored classpaths of
     * single extension dependencies.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     * <p>
     * This is kept apart from {@link #cacheExtensionsHash(List, DependencySet)},
     * so that storing a classpath never makes a transfer look done.
     *
     * @param repositories the repositories to include into the hash
     * @param extensions   the extensions to include into the hash
     * @since 3.1.0
     * @see #isExtensionClasspathHashValid()
     * @see #writeCache()
     */
    public void cacheExtensionClasspathHash(List<Repository> repositories, DependencySet extensions) {
        extensionClasspathHash_ = extensionsFingerprint(
            repositories.stream().map(Objects::toString).toList(),
            extensions.stream().map(Objects::toString).toList());
    }

    /**
     * Determines whether the extension classpath hash stored in this
     * {@code BldCache} instance is the same as the one stored in the cache
     * on disk.
     *
     * @return {@code true} if the extension classpath hash is the same; or {@code false} otherwise
     * @since 3.1.0
     * @see #cacheExtensionClasspathHash
     */
    public boolean isExtensionClasspathHashValid() {
        var properties = hashProperties();
        if (properties.isEmpty()) {
            return false;
        }
        if (extensionClasspathHash_ == null || !extensionClasspathHash_.equals(properties.getProperty(PROPERTY_EXTENSIONS_CLASSPATH_HASH))) {
            return false;
        }
        return areLocalExtensionArtifactsUnchanged(properties);
    }

    /**
     * Calculates the hash that corresponds to the stored classpaths of
     * single dependencies.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     * <p>
     * This is kept apart from {@link #cacheDependenciesHash(List, DependencyScopes)}, so that
     * storing a classpath never makes a download look done.
     *
     * @param repositories the repositories to include into the hash
     * @param dependencies the dependencies to include into the hash
     * @since 3.1.0
     * @see #isDependencyClasspathHashValid()
     * @see #writeCache()
     */
    public void cacheDependencyClasspathHash(List<Repository> repositories, DependencyScopes dependencies) {
        dependencyClasspathHash_ = dependenciesFingerprint(repositories, dependencies);
    }

    /**
     * Determines whether the dependency classpath hash stored in this
     * {@code BldCache} instance is the same as the one stored in the cache
     * on disk.
     *
     * @return {@code true} if the dependency classpath hash is the same; or {@code false} otherwise
     * @since 3.1.0
     * @see #cacheDependencyClasspathHash
     */
    public boolean isDependencyClasspathHashValid() {
        var properties = hashProperties();
        if (properties.isEmpty()) {
            return false;
        }
        return dependencyClasspathHash_ != null && dependencyClasspathHash_.equals(properties.getProperty(PROPERTY_DEPENDENCIES_CLASSPATH_HASH));
    }

    String dependencyClasspathHash() {
        return dependencyClasspathHash_;
    }

    boolean hasCachedDependencyClasspaths() {
        return hashProperties().keySet().stream().anyMatch(key -> key.toString().startsWith(PROPERTY_DEPENDENCIES_CLASSPATH_PREFIX));
    }

    /**
     * Discards the stored classpaths of single extension dependencies.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     * <p>
     * A transfer can add or replace artifacts without changing the
     * declarations they were resolved from, so every transfer discards them.
     *
     * @since 3.1.0
     * @see #writeCache()
     */
    public void clearCachedExtensionClasspaths() {
        clearExtensionClasspaths_ = true;
    }

    /**
     * Discards the stored classpaths of single dependencies.
     * <p>
     * This will be stored with this instance of {@code BldCache}, using {@link #writeCache()} is required to store it to disk.
     * <p>
     * A transfer can add or replace artifacts without changing the
     * declarations they were resolved from, so every transfer discards them.
     *
     * @since 3.1.0
     * @see #writeCache()
     */
    public void clearCachedDependencyClasspaths() {
        clearDependencyClasspaths_ = true;
    }

    /**
     * Retrieves the previously stored classpath entries of a single
     * extension dependency.
     *
     * @param coordinate the {@code groupId:artifactId} of the dependency, with
     *                   its classifier and its type when those are part of its identity
     * @return the stored entries; or {@code null} when nothing was stored
     * for the coordinate
     * @since 3.0.0
     * @see #cacheExtensionClasspath
     */
    public List<String> getCachedExtensionClasspath(String coordinate) {
        var stored = hashProperties().getProperty(PROPERTY_EXTENSIONS_CLASSPATH_PREFIX + coordinate);
        if (stored == null || stored.isEmpty()) {
            return null;
        }
        return List.of(stored.split("\n"));
    }

    /**
     * Sets the resolved classpath entries of a single dependency in a
     * scope, to store with {@link #writeCache()}.
     * <p>
     * The entries are only meaningful while the dependency classpath hash is
     * valid, check {@link #isDependencyClasspathHashValid()} before using
     * them. Without {@link #cacheDependencyClasspathHash(List, DependencyScopes)} they aren't stored.
     *
     * @param scope      the scope the dependency is declared in
     * @param coordinate the {@code groupId:artifactId} of the dependency, with
     *                   its classifier and its type when those are part of its identity
     * @param entries    the entries of its transitive classpath, stored and
     *                   returned as they are
     * @since 3.0.0
     * @see #getCachedDependencyClasspath
     */
    public void cacheDependencyClasspath(Scope scope, String coordinate, List<String> entries) {
        dependencyClasspaths_.put(scope + "." + coordinate, String.join("\n", entries));
    }

    /**
     * Retrieves the previously stored classpath entries of a single
     * dependency in a scope.
     *
     * @param scope      the scope the dependency is declared in
     * @param coordinate the {@code groupId:artifactId} of the dependency, with
     *                   its classifier and its type when those are part of its identity
     * @return the stored entries; or {@code null} when nothing was stored
     * for the coordinate
     * @since 3.0.0
     * @see #cacheDependencyClasspath
     */
    public List<String> getCachedDependencyClasspath(Scope scope, String coordinate) {
        var stored = hashProperties().getProperty(PROPERTY_DEPENDENCIES_CLASSPATH_PREFIX + scope + "." + coordinate);
        if (stored == null || stored.isEmpty()) {
            return null;
        }
        return List.of(stored.split("\n"));
    }

    /**
     * Writes the state of this {@code BldCache} instance to disk.
     *
     * @since 2.0
     */
    public void writeCache() {
        var properties = hashProperties();
        writeClasspaths(properties);
        try {
            if (extensionsHash_ != null) {
                if (!extensionsHash_.equals(properties.get(PROPERTY_EXTENSIONS_HASH))) {
                    properties.put(PROPERTY_EXTENSIONS_HASH, extensionsHash_);
                    properties.remove(PROPERTY_EXTENSIONS_DEPENDENCY_TREE);
                }

                if (extensionsDependencyTree_ != null) {
                    properties.put(PROPERTY_EXTENSIONS_DEPENDENCY_TREE, extensionsDependencyTree_);
                }
            }

            if (extensionsDownloadSources_ != null) {
                properties.put(PROPERTY_EXTENSIONS_DOWNLOAD_SOURCES, String.valueOf(extensionsDownloadSources_));
            }

            if (extensionsDownloadJavadocs_ != null) {
                properties.put(PROPERTY_EXTENSIONS_DOWNLOAD_JAVADOC, String.valueOf(extensionsDownloadJavadocs_));
            }

            if (extensionsLocalArtifacts_ != null) {
                var extensions_local = new StringBuilder();
                for (var file : extensionsLocalArtifacts_) {
                    if (file.exists() && file.canRead()) {
                        if (!extensions_local.isEmpty()) {
                            extensions_local.append("\n");
                        }
                        extensions_local.append(file.lastModified()).append(':').append(file.getAbsolutePath());
                    }
                }
                properties.put(PROPERTY_EXTENSIONS_LOCAL, extensions_local.toString());
            }

            if (dependenciesHash_ != null) {
                if (!dependenciesHash_.equals(properties.get(PROPERTY_DEPENDENCIES_HASH))) {
                    properties.put(PROPERTY_DEPENDENCIES_HASH, dependenciesHash_);
                    properties.remove(PROPERTY_DEPENDENCIES_COMPILE_DEPENDENCY_TREE);
                    properties.remove(PROPERTY_DEPENDENCIES_PROVIDED_DEPENDENCY_TREE);
                    properties.remove(PROPERTY_DEPENDENCIES_RUNTIME_DEPENDENCY_TREE);
                    properties.remove(PROPERTY_DEPENDENCIES_TEST_DEPENDENCY_TREE);
                }

                if (dependenciesCompileDependencyTree_ != null) {
                    properties.put(PROPERTY_DEPENDENCIES_COMPILE_DEPENDENCY_TREE, dependenciesCompileDependencyTree_);
                }

                if (dependenciesProvidedDependencyTree_ != null) {
                    properties.put(PROPERTY_DEPENDENCIES_PROVIDED_DEPENDENCY_TREE, dependenciesProvidedDependencyTree_);
                }

                if (dependenciesRuntimeDependencyTree_ != null) {
                    properties.put(PROPERTY_DEPENDENCIES_RUNTIME_DEPENDENCY_TREE, dependenciesRuntimeDependencyTree_);
                }

                if (dependenciesTestDependencyTree_ != null) {
                    properties.put(PROPERTY_DEPENDENCIES_TEST_DEPENDENCY_TREE, dependenciesTestDependencyTree_);
                }
            }

            if (dependenciesDownloadSources_ != null) {
                properties.put(PROPERTY_DEPENDENCIES_DOWNLOAD_SOURCES, String.valueOf(dependenciesDownloadSources_));
            }

            if (dependenciesDownloadJavadocs_ != null) {
                properties.put(PROPERTY_DEPENDENCIES_DOWNLOAD_JAVADOC, String.valueOf(dependenciesDownloadJavadocs_));
            }

            cacheDir_.mkdirs();

            // a cache file that was written over and cut short parses
            // without complaining, the entries that are left are read as
            // if they were all that was stored
            File temp_file;
            try {
                temp_file = File.createTempFile(BLD_CACHE, null, cacheDir_);
            } catch (IOException e) {
                // the directory doesn't take new files, writing the cache
                // itself can still work and is better than not writing it
                try (var writer = new BufferedWriter(new FileWriter(getCacheFile(), StandardCharsets.UTF_8))) {
                    properties.store(writer, null);
                }
                return;
            }

            try {
                try (var writer = new BufferedWriter(new FileWriter(temp_file, StandardCharsets.UTF_8))) {
                    properties.store(writer, null);
                }
                // the temp file is in the cache directory so that the move
                // stays on the same filesystem and can be atomic
                try {
                    Files.move(temp_file.toPath(), getCacheFile().toPath(), StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp_file.toPath(), getCacheFile().toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                temp_file.delete();
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
}

