/*
 * Copyright 2001-2023 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld;

import rife.bld.dependencies.*;
import rife.bld.dependencies.Module;
import rife.bld.help.*;
import rife.bld.operations.*;
import rife.tools.FileUtils;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

import static rife.bld.dependencies.Scope.runtime;
import static rife.bld.dependencies.VersionNumber.SNAPSHOT_QUALIFIER;
import static rife.tools.FileUtils.JAR_FILE_PATTERN;

/**
 * Provides the base configuration and commands of a Java project for the
 * build system.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 1.5.20
 */
public class BaseProject extends BuildExecutor {
    /**
     * The CLI option to trigger automatic dependency download and purge.
     *
     * @since 3.0.0
     */
    public static final String AUTO_DOWNLOAD_PURGE_OPTION = "--auto-download-purge";

    /**
     * The work directory of the project.
     *
     * @see #workDirectory()
     * @since 1.5
     */
    protected File workDirectory = new File(System.getProperty("user.dir"));
    /**
     * The project's package.
     *
     * @see #pkg()
     * @since 1.5
     */
    protected String pkg = null;
    /**
     * The project's name.
     *
     * @see #name()
     * @since 1.5
     */
    protected String name = null;
    /**
     * The project's version.
     *
     * @see #version()
     * @since 1.5
     */
    protected VersionNumber version = null;
    /**
     * The project's main class to execute.
     *
     * @see #mainClass()
     * @since 1.5
     */
    protected String mainClass = null;
    /**
     * The project's module to execute.
     *
     * @see #module()
     * @since 2.1
     */
    protected String module = null;

    /**
     * The project's repositories for dependency resolution.
     *
     * @see #repositories()
     * @since 1.5
     */
    protected List<Repository> repositories = new ArrayList<>();
    /**
     * The project's dependencies.
     *
     * @see #dependencies()
     * @since 1.5
     */
    protected DependencyScopes dependencies = new DependencyScopes();

    /**
     * The project's Java release version for compilation.
     *
     * @see #javaRelease()
     * @since 1.5.6
     */
    protected Integer javaRelease = null;
    /**
     * The tool that is used for running the java main class.
     *
     * @see #javaTool()
     * @since 1.5
     */
    protected String javaTool = null;
    /**
     * The base name that is used for creating archives.
     *
     * @see #archiveBaseName()
     * @since 1.5
     */
    protected String archiveBaseName = null;
    /**
     * The filename to use for the main jar archive creation.
     *
     * @see #jarFileName()
     * @since 1.5
     */
    protected String jarFileName = null;
    /**
     * The filename to use for the sources jar archive creation.
     *
     * @see #sourcesJarFileName()
     * @since 1.5.10
     */
    protected String sourcesJarFileName = null;
    /**
     * The filename to use for the javadoc jar archive creation.
     *
     * @see #javadocJarFileName()
     * @since 1.5.10
     */
    protected String javadocJarFileName = null;
    /**
     * The filename to use for the uber jar archive creation.
     *
     * @see #uberJarFileName()
     * @since 1.5
     */
    protected String uberJarFileName = null;
    /**
     * The main class to run the UberJar with.
     *
     * @see #uberJarMainClass()
     * @since 1.5
     */
    protected String uberJarMainClass = null;
    /**
     * Indicates whether dependencies should be automatically downloaded and purged when changes are detected.
     *
     * @see #autoDownloadPurge()
     * @since 1.5.16
     */
    protected Boolean autoDownloadPurge = null;
    /**
     * Indicates whether sources should be downloaded for the dependencies.
     *
     * @see #downloadSources()
     * @since 1.5.6
     */
    protected Boolean downloadSources = null;
    /**
     * Indicates whether javadocs should be downloaded for the dependencies.
     *
     * @see #downloadJavadoc()
     * @since 1.5.6
     */
    protected Boolean downloadJavadoc = null;

    /**
     * The source code directory.
     *
     * @see #srcDirectory()
     * @since 1.5
     */
    protected File srcDirectory = null;
    /**
     * The bld source code directory.
     *
     * @see #srcBldDirectory()
     * @since 1.5
     */
    protected File srcBldDirectory = null;
    /**
     * The bld java source code directory.
     *
     * @see #srcBldJavaDirectory()
     * @since 1.5
     */
    protected File srcBldJavaDirectory = null;
    /**
     * The bld resources source code directory.
     *
     * @see #srcBldResourcesDirectory()
     * @since 1.5.6
     */
    protected File srcBldResourcesDirectory = null;
    /**
     * The main source code directory.
     *
     * @see #srcMainDirectory()
     * @since 1.5
     */
    protected File srcMainDirectory = null;
    /**
     * The main java source code directory.
     *
     * @see #srcMainJavaDirectory()
     * @since 1.5
     */
    protected File srcMainJavaDirectory = null;
    /**
     * The main resources source code directory.
     *
     * @see #srcMainResourcesDirectory()
     * @since 1.5
     */
    protected File srcMainResourcesDirectory = null;
    /**
     * The main template resources source code directory.
     *
     * @see #srcMainResourcesTemplatesDirectory()
     * @since 1.5
     */
    protected File srcMainResourcesTemplatesDirectory = null;
    /**
     * The test source code directory.
     *
     * @see #srcTestDirectory()
     * @since 1.5
     */
    protected File srcTestDirectory = null;
    /**
     * The test java source code directory.
     *
     * @see #srcTestJavaDirectory()
     * @since 1.5
     */
    protected File srcTestJavaDirectory = null;
    /**
     * The test resources source code directory.
     *
     * @see #srcTestResourcesDirectory()
     * @since 1.5.18
     */
    protected File srcTestResourcesDirectory = null;
    /**
     * The lib directory.
     *
     * @see #libDirectory()
     * @since 1.5
     */
    protected File libDirectory = null;
    /**
     * The compile scope lib directory.
     *
     * @see #libCompileDirectory()
     * @since 1.5
     */
    protected File libCompileDirectory = null;
    /**
     * The modules compile scope lib directory.
     *
     * @see #libCompileModulesDirectory()
     * @since 2.1
     */
    protected File libCompileModulesDirectory = null;
    /**
     * The provided scope lib directory.
     *
     * @see #libProvidedDirectory()
     * @since 1.8
     */
    protected File libProvidedDirectory = null;
    /**
     * The modules provided scope lib directory.
     *
     * @see #libProvidedModulesDirectory()
     * @since 2.1
     */
    protected File libProvidedModulesDirectory = null;
    /**
     * The runtime scope lib directory.
     *
     * @see #libRuntimeDirectory()
     * @since 1.5
     */
    protected File libRuntimeDirectory = null;
    /**
     * The modules runtime scope lib directory.
     *
     * @see #libRuntimeModulesDirectory()
     * @since 2.1
     */
    protected File libRuntimeModulesDirectory = null;
    /**
     * The standalone scope lib directory.
     *
     * @see #libStandaloneDirectory()
     * @since 1.5
     */
    protected File libStandaloneDirectory = null;
    /**
     * The modules standalone scope lib directory.
     *
     * @see #libStandaloneModulesDirectory()
     * @since 2.1
     */
    protected File libStandaloneModulesDirectory = null;
    /**
     * The test scope lib directory.
     *
     * @see #libTestDirectory()
     * @since 1.5
     */
    protected File libTestDirectory = null;
    /**
     * The modules test scope lib directory.
     *
     * @see #libTestModulesDirectory()
     * @since 2.1
     */
    protected File libTestModulesDirectory = null;
    /**
     * The build directory.
     *
     * @see #buildDirectory()
     * @since 1.5
     */
    protected File buildDirectory = null;
    /**
     * The bld build directory.
     *
     * @see #buildBldDirectory()
     * @since 1.5
     */
    protected File buildBldDirectory = null;
    /**
     * The dist build directory.
     *
     * @see #buildDistDirectory()
     * @since 1.5
     */
    protected File buildDistDirectory = null;
    /**
     * The javadoc build directory.
     *
     * @see #buildJavadocDirectory()
     * @since 1.5.10
     */
    protected File buildJavadocDirectory = null;
    /**
     * The main build directory.
     *
     * @see #buildMainDirectory()
     * @since 1.5
     */
    protected File buildMainDirectory = null;
    /**
     * The templates build directory.
     *
     * @see #buildTemplatesDirectory()
     * @since 1.5
     */
    protected File buildTemplatesDirectory = null;
    /**
     * The test build directory.
     *
     * @see #buildTestDirectory()
     * @since 1.5
     */
    protected File buildTestDirectory = null;

    /*
     * Standard build commands
     */

    private final ArtifactRetriever retriever_ = ArtifactRetriever.cachingInstance();

    /**
     * Returns the artifact retriever that is used.
     *
     * @return the artifact retriever
     * @since 1.5.21
     */
    public ArtifactRetriever artifactRetriever() {
        return retriever_;
    }

    private final CleanOperation cleanOperation_ = new CleanOperation();
    private final CompileOperation compileOperation_ = new CompileOperation();
    private final DependencyTreeOperation dependencyTreeOperation_ = new DependencyTreeOperation();
    private final DownloadOperation downloadOperation_ = new DownloadOperation();
    private final McpOperation mcpOperation_ = new McpOperation();
    private final PurgeOperation purgeOperation_ = new PurgeOperation();
    private final PublishOperation publishOperation_ = new PublishOperation();
    private final RunOperation runOperation_ = new RunOperation();
    private final TestOperation<?, ?> testOperation_ = new TestOperation<>();
    private final UpdatesOperation updatesOperation_ = new UpdatesOperation();
    private final VersionOperation versionOperation_ = new VersionOperation();

    /**
     * Retrieves the project's default clean operation.
     *
     * @return the default clean operation instance
     * @since 1.5.18
     */
    public CleanOperation cleanOperation() {
        return cleanOperation_;
    }

    /**
     * Retrieves the project's default compile operation.
     *
     * @return the default compile operation instance
     * @since 1.5.18
     */
    public CompileOperation compileOperation() {
        return compileOperation_;
    }

    /**
     * Retrieves the project's default dependency tree operation.
     *
     * @return the default dependency tree operation instance
     * @since 1.5.21
     */
    public DependencyTreeOperation dependencyTreeOperation() {
        return dependencyTreeOperation_;
    }

    /**
     * Retrieves the project's default download operation.
     *
     * @return the default download operation instance
     * @since 1.5.18
     */
    public DownloadOperation downloadOperation() {
        return downloadOperation_;
    }

    /**
     * Retrieves the project's default MCP operation.
     *
     * @return the default MCP operation instance
     * @since 3.0.0
     */
    public McpOperation mcpOperation() {
        return mcpOperation_;
    }

    /**
     * Retrieves the project's default publish operation.
     *
     * @return the default publish operation instance
     * @since 1.5.18
     */
    public PublishOperation publishOperation() {
        return publishOperation_;
    }

    /**
     * Retrieves the project's default purge operation.
     *
     * @return the default purge operation instance
     * @since 1.5.18
     */
    public PurgeOperation purgeOperation() {
        return purgeOperation_;
    }

    /**
     * Retrieves the project's default run operation.
     *
     * @return the default run operation instance
     * @since 1.5.18
     */
    public RunOperation runOperation() {
        return runOperation_;
    }

    /**
     * Retrieves the project's default test operation.
     *
     * @return the default test operation instance
     * @since 1.5.18
     */
    public TestOperation<?, ?> testOperation() {
        return testOperation_;
    }

    /**
     * Retrieves the project's default updates operation.
     *
     * @return the default updates operation instance
     * @since 1.5.18
     */
    public UpdatesOperation updatesOperation() {
        return updatesOperation_;
    }

    /**
     * Retrieves the project's default version operation.
     *
     * @return the default version operation instance
     * @since 1.5.18
     */
    public VersionOperation versionOperation() {
        return versionOperation_;
    }

    /**
     * Standard build command, cleans the build files.
     *
     * @since 1.5
     */
    @BuildCommand(help = CleanHelp.class)
    public void clean()
    throws Exception {
        cleanOperation().executeOnce(() -> cleanOperation().fromProject(this));
    }

    /**
     * Standard build command, compiles the project.
     *
     * @since 1.5
     */
    @BuildCommand(help = CompileHelp.class)
    public void compile()
    throws Exception {
        compileOperation().executeOnce(() -> compileOperation().fromProject(this));
    }

    /**
     * Standard build command, output the dependency tree.
     *
     * @since 1.5.21
     */
    @BuildCommand(value = "dependency-tree", help = DependencyTreeHelp.class)
    public void dependencyTree()
    throws Exception {
        dependencyTreeOperation().executeOnce(() -> dependencyTreeOperation().fromProject(this));
    }

    /**
     * Standard build command, downloads all dependencies of the project.
     *
     * @since 1.5
     */
    @BuildCommand(help = DownloadHelp.class)
    public void download()
    throws Exception {
        var transferred = false;
        try {
            downloadOperation().executeOnce(() -> downloadOperation().fromProject(this));
            transferred = true;
        } finally {
            clearCachedDependencyClasspaths(transferred);
        }
    }

    /**
     * Standard build command, starts an MCP server that exposes the build
     * commands as tools.
     *
     * @since 3.0.0
     */
    @BuildCommand(help = McpHelp.class)
    public void mcp()
    throws Exception {
        mcpOperation().executeOnce(() -> mcpOperation().fromProject(this));
    }

    /**
     * Standard build command, purges all unused artifacts from the project.
     *
     * @since 1.5
     */
    @BuildCommand(help = PurgeHelp.class)
    public void purge()
    throws Exception {
        var purged = false;
        try {
            purgeOperation().executeOnce(() -> purgeOperation().fromProject(this));
            purged = true;
        } finally {
            clearCachedDependencyClasspaths(purged);
        }
    }

    /**
     * Standard build command, runs the project.
     *
     * @since 1.5
     */
    @BuildCommand(help = RunHelp.class)
    public void run()
    throws Exception {
        runOperation().executeOnce(() -> runOperation().fromProject(this));
    }

    /**
     * Standard build command, tests the project.
     *
     * @since 1.5
     */
    @BuildCommand(help = TestHelp.class)
    public void test()
    throws Exception {
        testOperation().executeOnce(() -> testOperation().fromProject(this));
    }

    /**
     * Standard build command, outputs the version of the build system.
     *
     * @since 1.5.2
     */
    @BuildCommand(value = "version", help = VersionHelp.class)
    public void printVersion()
    throws Exception {
        versionOperation().executeOnce();
    }

    /**
     * Standard build command, checks for updates of the project dependencies.
     *
     * @since 1.5
     */
    @BuildCommand(help = UpdatesHelp.class)
    public void updates()
    throws Exception {
        updatesOperation().executeOnce(() -> updatesOperation().fromProject(this));
    }

    /*
     * Useful methods
     */

    private Dependency rife2Agent_ = null;

    /**
     * Includes the RIFE2 instrumentation agent as a runtime dependency,
     * and activates it for run and test commands.
     *
     * @param version the version of the instrumentation agent to use
     * @since 1.5.5
     */
    public void useRife2Agent(VersionNumber version) {
        rife2Agent_ = new Dependency("com.uwyn.rife2", "rife2", version, "agent");
        scope(runtime).include(rife2Agent_);
    }

    /**
     * Indicates whether the RIFE2 instrumentation agent should be used.
     *
     * @return {@code true} if the RIFE2 instrumentation agent should be used; or
     * {@code false} otherwise
     * @since 1.5.18
     */
    public boolean usesRife2Agent() {
        return rife2Agent_ != null;
    }

    /**
     * Returns the jar file of the RIFE2 instrumentation agent that should be used.
     *
     * @return the jar file of the RIFE2 instrumentation agent; or
     * {@code null} if no agent should be used
     * @since 1.5.18
     */
    public File getRife2AgentFile() {
        if (rife2Agent_ == null) {
            return null;
        }

        var directory = libRuntimeDirectory();
        var logical = rife2Agent_.toFileName();

        // for a released version the on-disk name matches the dependency exactly
        if (!rife2Agent_.version().isSnapshot()) {
            return new File(directory, logical);
        }

        // snapshot artifacts keep their resolved, timestamped names on disk, so
        // the logical name with the SNAPSHOT qualifier won't exist; locate the
        // resolved file by matching that qualifier against the timestamp part,
        // e.g. rife2-1.10.0-SNAPSHOT-agent.jar resolves to a file like
        // rife2-1.10.0-20240101.120000-1-agent.jar
        var marker = logical.toUpperCase().indexOf(SNAPSHOT_QUALIFIER);
        if (marker >= 0) {
            var prefix = logical.substring(0, marker);
            var suffix = logical.substring(marker + SNAPSHOT_QUALIFIER.length());
            var matches = directory.listFiles((dir, name) ->
                name.length() > prefix.length() + suffix.length() &&
                name.startsWith(prefix) && name.endsWith(suffix));
            if (matches != null && matches.length > 0) {
                // when several resolved snapshots are present, pick the most
                // recent one; timestamped names sort chronologically
                var latest = matches[0];
                for (var candidate : matches) {
                    if (candidate.getName().compareTo(latest.getName()) > 0) {
                        latest = candidate;
                    }
                }
                return latest;
            }
        }

        // fall back to the logical name if no resolved file could be found
        return new File(directory, logical);
    }

    /**
     * Creates a new repository instance.
     * <p>
     * Instead of providing the repository location, it's also possible to provide a name
     * that will be used to look up the repository credentials in the hierarchical
     * properties.
     * <p>
     * For instance, using the name {@code myrepo} will look for the following properties:<br>
     * {@code bld.repo.myrepo}<br>
     * {@code bld.repo.myrepo.username} (optional)<br>
     * {@code bld.repo.myrepo.password} (optional)
     *
     * @param locationOrName the repository location or name
     * @return a newly created {@code Repository} instance; or
     * {@link Repository#UNRESOLVED} when the name isn't declared anywhere,
     * which is reported as a warning and is left out wherever repositories
     * are used, instead of stopping the build
     * @since 1.5.6
     */
    public Repository repository(String locationOrName) {
        return Repository.resolveRepository(properties(), locationOrName);
    }

    /**
     * Creates a new repository instance with basic username and password authentication.
     *
     * @param location the repository location
     * @param username the repository username
     * @param password the repository password
     * @return a newly created {@code Repository} instance
     * @since 1.5.7
     */
    public Repository repository(String location, String username, String password) {
        return new Repository(location, username, password);
    }

    /**
     * Creates a new version instance.
     *
     * @param major the major component of the version number
     * @return a newly created {@code VersionNumber} instance
     * @since 1.5
     */
    public VersionNumber version(int major) {
        return new VersionNumber(major);
    }

    /**
     * Creates a new version instance.
     *
     * @param major the major component of the version number
     * @param minor the minor component of the version number
     * @return a newly created {@code VersionNumber} instance
     * @since 1.5
     */
    public VersionNumber version(int major, int minor) {
        return new VersionNumber(major, minor);
    }

    /**
     * Creates a new version instance.
     *
     * @param major    the major component of the version number
     * @param minor    the minor component of the version number
     * @param revision the revision component of the version number
     * @return a newly created {@code VersionNumber} instance
     * @since 1.5
     */
    public VersionNumber version(int major, int minor, int revision) {
        return new VersionNumber(major, minor, revision);
    }

    /**
     * Creates a new version instance.
     *
     * @param major     the major component of the version number
     * @param minor     the minor component of the version number
     * @param revision  the revision component of the version number
     * @param qualifier the qualifier component of the version number
     * @return a newly created {@code VersionNumber} instance
     * @since 1.5
     */
    public VersionNumber version(int major, int minor, int revision, String qualifier) {
        return new VersionNumber(major, minor, revision, qualifier);
    }

    /**
     * Creates a new version instance.
     *
     * @param description the textual description of the version number
     * @return a newly created {@code VersionNumber} instance; or
     * {@link VersionNumber#UNKNOWN} if the description couldn't be parsed
     * @since 1.5
     */
    public Version version(String description) {
        return Version.parse(description);
    }

    /**
     * Creates a new snapshot version instance.
     *
     * @param major the major component of the snapshot version number
     * @return a newly created snapshot {@code VersionNumber} instance
     * @since 1.7.4
     */
    public VersionNumber snapshot(int major) {
        return new VersionNumber(major, null, null, SNAPSHOT_QUALIFIER);
    }

    /**
     * Creates a new snapshot version instance.
     *
     * @param major the major component of the snapshot version number
     * @param minor the minor component of the snapshot version number
     * @return a newly created snapshot {@code VersionNumber} instance
     * @since 1.7.4
     */
    public VersionNumber snapshot(int major, int minor) {
        return new VersionNumber(major, minor, null, SNAPSHOT_QUALIFIER);
    }

    /**
     * Creates a new snapshot version instance.
     *
     * @param major    the major component of the snapshot version number
     * @param minor    the minor component of the snapshot version number
     * @param revision the revision component of the snapshot version number
     * @return a newly created snapshot {@code VersionNumber} instance
     * @since 1.7.4
     */
    public VersionNumber snapshot(int major, int minor, int revision) {
        return new VersionNumber(major, minor, revision, SNAPSHOT_QUALIFIER);
    }

    /**
     * Retrieves the dependency set for a particular scope, initializing it
     * if it doesn't exist yet.
     *
     * @param scope the scope to retrieve dependencies for
     * @return the scope's dependency set
     * @since 1.5
     */
    public DependencySet scope(Scope scope) {
        return dependencies().scope(scope);
    }

    /**
     * Creates a new dependency instance.
     *
     * @param groupId    the dependency group identifier
     * @param artifactId the dependency artifact identifier
     * @return a newly created {@code Dependency} instance
     * @since 1.5
     */
    public Dependency dependency(String groupId, String artifactId) {
        return new Dependency(groupId, artifactId);
    }

    /**
     * Creates a new dependency instance.
     *
     * @param groupId    the dependency group identifier
     * @param artifactId the dependency artifact identifier
     * @param version    the dependency version
     * @return a newly created {@code Dependency} instance
     * @since 1.5.16
     */
    public Dependency dependency(String groupId, String artifactId, String version) {
        return new Dependency(groupId, artifactId, version(version));
    }

    /**
     * Creates a new dependency instance.
     *
     * @param groupId    the dependency group identifier
     * @param artifactId the dependency artifact identifier
     * @param version    the dependency version
     * @param classifier the dependency classifier
     * @return a newly created {@code Dependency} instance
     * @since 1.5.16
     */
    public Dependency dependency(String groupId, String artifactId, String version, String classifier) {
        return new Dependency(groupId, artifactId, version(version), classifier);
    }

    /**
     * Creates a new dependency instance.
     *
     * @param groupId    the dependency group identifier
     * @param artifactId the dependency artifact identifier
     * @param version    the dependency version
     * @param classifier the dependency classifier
     * @param type       the dependency type
     * @return a newly created {@code Dependency} instance
     * @since 1.5.16
     */
    public Dependency dependency(String groupId, String artifactId, String version, String classifier, String type) {
        return new Dependency(groupId, artifactId, version(version), classifier, type);
    }

    /**
     * Creates a new dependency instance.
     *
     * @param groupId    the dependency group identifier
     * @param artifactId the dependency artifact identifier
     * @param version    the dependency version
     * @return a newly created {@code Dependency} instance
     * @since 1.5
     */
    public Dependency dependency(String groupId, String artifactId, Version version) {
        return new Dependency(groupId, artifactId, version);
    }

    /**
     * Creates a new dependency instance.
     *
     * @param groupId    the dependency group identifier
     * @param artifactId the dependency artifact identifier
     * @param version    the dependency version
     * @param classifier the dependency classifier
     * @return a newly created {@code Dependency} instance
     * @since 1.5
     */
    public Dependency dependency(String groupId, String artifactId, Version version, String classifier) {
        return new Dependency(groupId, artifactId, version, classifier);
    }

    /**
     * Creates a new dependency instance.
     *
     * @param groupId    the dependency group identifier
     * @param artifactId the dependency artifact identifier
     * @param version    the dependency version
     * @param classifier the dependency classifier
     * @param type       the dependency type
     * @return a newly created {@code Dependency} instance
     * @since 1.5
     */
    public Dependency dependency(String groupId, String artifactId, Version version, String classifier, String type) {
        return new Dependency(groupId, artifactId, version, classifier, type);
    }

    /**
     * Creates a new dependency instance from a string representation.
     * The format is {@code groupId:artifactId:version:classifier@type}.
     * The {@code version}, {@code classifier} and {@code type} are optional.
     * <p>
     * If the string can't be successfully parsed, {@code null} will be returned.
     *
     * @param description the dependency string to parse
     * @return a parsed instance of {@code Dependency}; or
     * {@code null} when the string couldn't be parsed
     * @since 1.5.2
     */
    public Dependency dependency(String description) {
        return Dependency.parse(description);
    }

    /**
     * Creates a local dependency instance.
     * <p>
     * If the local dependency points to a directory, it will be scanned for jar files.
     *
     * @param path the file system path (absolute or relative to the {@link #workDirectory})
     *             of the local dependency
     * @since 1.5.2
     */
    public LocalDependency local(String path) {
        return new LocalDependency(path);
    }

    /**
     * Creates a local dependency instance.
     * <p>
     * If the local dependency points to a directory, it will be scanned for jar files.
     *
     * @param path the file system path (absolute or relative to the {@link #workDirectory})
     *             of the local dependency
     * @since 3.0.0
     */
    public LocalDependency local(Path path) {
        return new LocalDependency(path.toString());
    }

    /**
     * Creates a local dependency instance.
     * <p>
     * If the local dependency points to a directory, it will be scanned for jar files.
     *
     * @param path the file system path (absolute or relative to the {@link #workDirectory})
     *             of the local dependency
     * @since 3.0.0
     */
    public LocalDependency local(File path) {
        return new LocalDependency(path.getPath());
    }

    /**
     * Creates a new module instance.
     *
     * @param groupId    the module group identifier
     * @param artifactId the module artifact identifier
     * @return a newly created {@code Module} instance
     * @since 2.1
     */
    public Module module(String groupId, String artifactId) {
        return new Module(groupId, artifactId);
    }

    /**
     * Creates a new module instance.
     *
     * @param groupId    the module group identifier
     * @param artifactId the module artifact identifier
     * @param version    the module version
     * @return a newly created {@code Module} instance
     * @since 2.1
     */
    public Module module(String groupId, String artifactId, String version) {
        return new Module(groupId, artifactId, version(version));
    }

    /**
     * Creates a new module instance.
     *
     * @param groupId    the module group identifier
     * @param artifactId the module artifact identifier
     * @param version    the module version
     * @param classifier the module classifier
     * @return a newly created {@code Module} instance
     * @since 2.1
     */
    public Module module(String groupId, String artifactId, String version, String classifier) {
        return new Module(groupId, artifactId, version(version), classifier);
    }

    /**
     * Creates a new module instance.
     *
     * @param groupId    the module group identifier
     * @param artifactId the module artifact identifier
     * @param version    the module version
     * @return a newly created {@code Module} instance
     * @since 2.1
     */
    public Module module(String groupId, String artifactId, Version version) {
        return new Module(groupId, artifactId, version);
    }

    /**
     * Creates a new module instance.
     *
     * @param groupId    the module group identifier
     * @param artifactId the module artifact identifier
     * @param version    the module version
     * @param classifier the module classifier
     * @return a newly created {@code Module} instance
     * @since 2.1
     */
    public Module module(String groupId, String artifactId, Version version, String classifier) {
        return new Module(groupId, artifactId, version, classifier);
    }

    /**
     * Creates a new module instance from a string representation.
     * The format is {@code groupId:artifactId:version:classifier}.
     * The {@code version} and {@code classifier} are optional.
     * <p>
     * If the string can't be successfully parsed, {@code null} will be returned.
     *
     * @param description the module string to parse
     * @return a parsed instance of {@code Module}; or
     * {@code null} when the string couldn't be parsed
     * @since 2.1
     */
    public Module module(String description) {
        return Module.parse(description);
    }

    /**
     * Creates a new bill of materials instance.
     *
     * @param groupId    the BOM group identifier
     * @param artifactId the BOM artifact identifier
     * @return a newly created {@code Bom} instance
     * @since 3.0.0
     */
    public Bom bom(String groupId, String artifactId) {
        return new Bom(groupId, artifactId);
    }

    /**
     * Creates a new bill of materials instance.
     *
     * @param groupId    the BOM group identifier
     * @param artifactId the BOM artifact identifier
     * @param version    the BOM version
     * @return a newly created {@code Bom} instance
     * @since 3.0.0
     */
    public Bom bom(String groupId, String artifactId, String version) {
        return new Bom(groupId, artifactId, version(version));
    }

    /**
     * Creates a new bill of materials instance.
     *
     * @param groupId    the BOM group identifier
     * @param artifactId the BOM artifact identifier
     * @param version    the BOM version
     * @return a newly created {@code Bom} instance
     * @since 3.0.0
     */
    public Bom bom(String groupId, String artifactId, Version version) {
        return new Bom(groupId, artifactId, version);
    }

    /**
     * Creates a new bill of materials instance from a string representation.
     * The format is {@code groupId:artifactId:version}.
     * The {@code version} is optional, and an optional {@code @bom} or
     * {@code @pom} type suffix is accepted. BOMs can't have classifiers,
     * strings that contain one are rejected.
     * <p>
     * If the string can't be successfully parsed, {@code null} will be returned.
     *
     * @param description the BOM string to parse
     * @return a parsed instance of {@code Bom}; or
     * {@code null} when the string couldn't be parsed
     * @since 3.0.0
     */
    public Bom bom(String description) {
        return Bom.parse(description);
    }

    /**
     * Creates a local module instance.
     * <p>
     * If the local module points to a directory, it will be scanned for jar files.
     *
     * @param path the file system path (absolute or relative to the {@link #workDirectory})
     *             of the local module
     * @since 2.1
     */
    public LocalModule localModule(String path) {
        return new LocalModule(path);
    }

    /**
     * Creates a local module instance.
     * <p>
     * If the local module points to a directory, it will be scanned for jar files.
     *
     * @param path the file system path (absolute or relative to the {@link #workDirectory})
     *             of the local module
     * @since 3.0.0
     */
    public LocalModule localModule(Path path) {
        return new LocalModule(path.toString());
    }

    /**
     * Creates a local module instance.
     * <p>
     * If the local module points to a directory, it will be scanned for jar files.
     *
     * @param path the file system path (absolute or relative to the {@link #workDirectory})
     *             of the local module
     * @since 3.0.0
     */
    public LocalModule localModule(File path) {
        return new LocalModule(path.getPath());
    }

    /*
     * Project directories
     */

    /**
     * {@inheritDoc}
     *
     * @since 1.5
     */
    public File workDirectory() {
        return Objects.requireNonNullElseGet(workDirectory, super::workDirectory);
    }

    /**
     * Returns the project source code directory.
     * Defaults to {@code "src"} relative to {@link #workDirectory()}.
     *
     * @since 1.5
     */
    public File srcDirectory() {
        return Objects.requireNonNullElseGet(srcDirectory, () -> new File(workDirectory(), "src"));
    }

    /**
     * Returns the project bld source code directory.
     * Defaults to {@code "bld"} relative to {@link #srcDirectory()}.
     *
     * @since 1.5
     */
    public File srcBldDirectory() {
        return Objects.requireNonNullElseGet(srcBldDirectory, () -> new File(srcDirectory(), "bld"));
    }

    /**
     * Returns the project bld java source code directory.
     * Defaults to {@code "java"} relative to {@link #srcBldDirectory()}.
     *
     * @since 1.5
     */
    public File srcBldJavaDirectory() {
        return Objects.requireNonNullElseGet(srcBldJavaDirectory, () -> new File(srcBldDirectory(), "java"));
    }

    /**
     * Returns the project bld resources source code directory.
     * Defaults to {@code "resources"} relative to {@link #srcMainDirectory()}.
     *
     * @since 1.5.5
     */
    public File srcBldResourcesDirectory() {
        return Objects.requireNonNullElseGet(srcBldResourcesDirectory, () -> new File(srcBldDirectory(), "resources"));
    }

    /**
     * Returns the project main source code directory.
     * Defaults to {@code "main"} relative to {@link #srcDirectory()}.
     *
     * @since 1.5
     */
    public File srcMainDirectory() {
        return Objects.requireNonNullElseGet(srcMainDirectory, () -> new File(srcDirectory(), "main"));
    }

    /**
     * Returns the project main java source code directory.
     * Defaults to {@code "java"} relative to {@link #srcMainDirectory()}.
     *
     * @since 1.5
     */
    public File srcMainJavaDirectory() {
        return Objects.requireNonNullElseGet(srcMainJavaDirectory, () -> new File(srcMainDirectory(), "java"));
    }

    /**
     * Returns the project main resources source code directory.
     * Defaults to {@code "resources"} relative to {@link #srcMainDirectory()}.
     *
     * @since 1.5
     */
    public File srcMainResourcesDirectory() {
        return Objects.requireNonNullElseGet(srcMainResourcesDirectory, () -> new File(srcMainDirectory(), "resources"));
    }

    /**
     * Returns the project main template resources source code directory.
     * Defaults to {@code "templates"} relative to {@link #srcMainResourcesDirectory()}.
     *
     * @since 1.5
     */
    public File srcMainResourcesTemplatesDirectory() {
        return Objects.requireNonNullElseGet(srcMainResourcesTemplatesDirectory, () -> new File(srcMainResourcesDirectory(), "templates"));
    }

    /**
     * Returns the project test source code directory.
     * Defaults to {@code "test"} relative to {@link #srcDirectory()}.
     *
     * @since 1.5
     */
    public File srcTestDirectory() {
        return Objects.requireNonNullElseGet(srcTestDirectory, () -> new File(srcDirectory(), "test"));
    }

    /**
     * Returns the project test resources source code directory.
     * Defaults to {@code "resources"} relative to {@link #srcTestDirectory()}.
     *
     * @since 1.5.18
     */
    public File srcTestResourcesDirectory() {
        return Objects.requireNonNullElseGet(srcTestResourcesDirectory, () -> new File(srcTestDirectory(), "resources"));
    }

    /**
     * Returns the project test java source code directory.
     * Defaults to {@code "java"} relative to {@link #srcTestDirectory()}.
     *
     * @since 1.5
     */
    public File srcTestJavaDirectory() {
        return Objects.requireNonNullElseGet(srcTestJavaDirectory, () -> new File(srcTestDirectory(), "java"));
    }

    /**
     * Returns the project lib directory.
     * Defaults to {@code "lib"} relative to {@link #workDirectory()}.
     *
     * @since 1.5
     */
    public File libDirectory() {
        return Objects.requireNonNullElseGet(libDirectory, () -> new File(workDirectory(), "lib"));
    }

    /**
     * Returns the {@code lib/bld} directory relative to {@link #workDirectory()}.
     *
     * @since 1.5
     */
    public final File libBldDirectory() {
        return new File(new File(workDirectory(), "lib"), "bld");
    }

    /**
     * Returns the project compile scope lib directory.
     * Defaults to {@code "compile"} relative to {@link #libDirectory()}.
     *
     * @since 1.5
     */
    public File libCompileDirectory() {
        return Objects.requireNonNullElseGet(libCompileDirectory, () -> new File(libDirectory(), "compile"));
    }

    /**
     * Returns the project modules compile scope lib directory.
     * Defaults to {@code "modules"} relative to {@link #libCompileDirectory()}.
     *
     * @since 2.1
     */
    public File libCompileModulesDirectory() {
        return Objects.requireNonNullElseGet(libCompileModulesDirectory, () -> new File(libCompileDirectory(), "modules"));
    }

    /**
     * Returns the project provided scope lib directory.
     * Defaults to {@code "provided"} relative to {@link #libDirectory()}.
     *
     * @since 1.8
     */
    public File libProvidedDirectory() {
        return Objects.requireNonNullElseGet(libProvidedDirectory, () -> new File(libDirectory(), "provided"));
    }

    /**
     * Returns the project modules provided scope lib directory.
     * Defaults to {@code "modules"} relative to {@link #libProvidedDirectory()}.
     *
     * @since 2.1
     */
    public File libProvidedModulesDirectory() {
        return Objects.requireNonNullElseGet(libProvidedModulesDirectory, () -> new File(libProvidedDirectory(), "modules"));
    }

    /**
     * Returns the project runtime scope lib directory.
     * Defaults to {@code "runtime"} relative to {@link #libDirectory()}.
     *
     * @since 1.5
     */
    public File libRuntimeDirectory() {
        return Objects.requireNonNullElseGet(libRuntimeDirectory, () -> new File(libDirectory(), "runtime"));
    }

    /**
     * Returns the project modules runtime scope lib directory.
     * Defaults to {@code "modules"} relative to {@link #libRuntimeDirectory()}.
     *
     * @since 1.5
     */
    public File libRuntimeModulesDirectory() {
        return Objects.requireNonNullElseGet(libRuntimeModulesDirectory, () -> new File(libRuntimeDirectory(), "modules"));
    }

    /**
     * Returns the project standalone scope lib directory.
     * Defaults to {@code null}.
     *
     * @since 1.5
     */
    public File libStandaloneDirectory() {
        return libStandaloneDirectory;
    }

    /**
     * Returns the project standalone scope lib directory.
     * Defaults to {@code null}.
     *
     * @since 2.1
     */
    public File libStandaloneModulesDirectory() {
        return libStandaloneModulesDirectory;
    }

    /**
     * Returns the project test scope lib directory.
     * Defaults to {@code "test"} relative to {@link #libDirectory()}.
     *
     * @since 1.5
     */
    public File libTestDirectory() {
        return Objects.requireNonNullElseGet(libTestDirectory, () -> new File(libDirectory(), "test"));
    }

    /**
     * Returns the project modules test scope lib directory.
     * Defaults to {@code "modules"} relative to {@link #libTestDirectory()}.
     *
     * @since 2.1
     */
    public File libTestModulesDirectory() {
        return Objects.requireNonNullElseGet(libTestModulesDirectory, () -> new File(libTestDirectory(), "modules"));
    }

    /**
     * Returns the project build directory.
     * Defaults to {@code "build"} relative to {@link #workDirectory()}.
     *
     * @since 1.5
     */
    public File buildDirectory() {
        return Objects.requireNonNullElseGet(buildDirectory, () -> new File(workDirectory(), "build"));
    }

    /**
     * Returns the project bld build directory.
     * Defaults to {@code "bld"} relative to {@link #buildDirectory()}.
     *
     * @since 1.5
     */
    public File buildBldDirectory() {
        return Objects.requireNonNullElseGet(buildBldDirectory, () -> new File(buildDirectory(), "bld"));
    }

    /**
     * Returns the project dist build directory.
     * Defaults to {@code "dist"} relative to {@link #buildDirectory()}.
     *
     * @since 1.5
     */
    public File buildDistDirectory() {
        return Objects.requireNonNullElseGet(buildDistDirectory, () -> new File(buildDirectory(), "dist"));
    }

    /**
     * Returns the project javadoc build directory.
     * Defaults to {@code "javadoc"} relative to {@link #buildDirectory()}.
     *
     * @since 1.5.10
     */
    public File buildJavadocDirectory() {
        return Objects.requireNonNullElseGet(buildJavadocDirectory, () -> new File(buildDirectory(), "javadoc"));
    }

    /**
     * Returns the project main build directory.
     * Defaults to {@code "main"} relative to {@link #buildDirectory()}.
     *
     * @since 1.5
     */
    public File buildMainDirectory() {
        return Objects.requireNonNullElseGet(buildMainDirectory, () -> new File(buildDirectory(), "main"));
    }

    /**
     * Returns the project templates build directory.
     * Defaults to {@link #buildMainDirectory()}.
     *
     * @since 1.5
     */
    public File buildTemplatesDirectory() {
        return Objects.requireNonNullElseGet(buildTemplatesDirectory, this::buildMainDirectory);
    }

    /**
     * Returns the project test build directory.
     * Defaults to {@code "test"} relative to {@link #buildDirectory()}.
     *
     * @since 1.5
     */
    public File buildTestDirectory() {
        return Objects.requireNonNullElseGet(buildTestDirectory, () -> new File(buildDirectory(), "test"));
    }

    /**
     * Creates the project structure based on the directories that are specified in the other methods.
     *
     * @since 1.5
     */
    public void createProjectStructure() {
        srcDirectory().mkdirs();
        srcBldDirectory().mkdirs();
        srcBldJavaDirectory().mkdirs();
        srcBldResourcesDirectory().mkdirs();
        srcMainDirectory().mkdirs();
        srcMainJavaDirectory().mkdirs();
        srcMainResourcesDirectory().mkdirs();
        srcMainResourcesTemplatesDirectory().mkdirs();
        srcTestDirectory().mkdirs();
        srcTestJavaDirectory().mkdirs();
        srcTestResourcesDirectory().mkdirs();
        libDirectory().mkdirs();
        libBldDirectory().mkdirs();
        libCompileDirectory().mkdirs();
        libCompileModulesDirectory().mkdirs();
        libProvidedDirectory().mkdirs();
        libProvidedModulesDirectory().mkdirs();
        libRuntimeDirectory().mkdirs();
        libRuntimeModulesDirectory().mkdirs();
        if (libStandaloneDirectory() != null) {
            libStandaloneDirectory().mkdirs();
        }
        if (libStandaloneModulesDirectory() != null) {
            libStandaloneModulesDirectory().mkdirs();
        }
        libTestDirectory().mkdirs();
        libTestModulesDirectory().mkdirs();
    }

    /**
     * Creates the project build structure based on the directories that are specified in the other methods.
     *
     * @since 1.5
     */
    public void createBuildStructure() {
        buildDirectory().mkdirs();
        buildBldDirectory().mkdirs();
        buildDistDirectory().mkdirs();
        buildJavadocDirectory().mkdirs();
        buildMainDirectory().mkdirs();
        buildTemplatesDirectory().mkdirs();
        buildTestDirectory().mkdirs();
    }

    /*
     * Project options
     */

    /**
     * Returns the project's package.
     *
     * @since 1.5
     */
    public String pkg() {
        if (pkg == null) {
            throw new IllegalStateException("The pkg variable has to be set.");
        }
        return pkg;
    }

    /**
     * Returns whether this project's package was set.
     *
     * @return {@code true} if the package was set; or
     * {@code false} otherwise
     * @since 2.2.1
     */
    public boolean hasPkg() {
        return pkg != null;
    }

    /**
     * Returns the project's name.
     *
     * @since 1.5
     */
    public String name() {
        if (name == null) {
            throw new IllegalStateException("The name variable has to be set.");
        }
        return name;
    }

    /**
     * Returns whether this project's name was set.
     *
     * @return {@code true} if the name was set; or
     * {@code false} otherwise
     * @since 2.2.1
     */
    public boolean hasName() {
        return name != null;
    }

    /**
     * Returns the project's version.
     *
     * @since 1.5
     */
    public VersionNumber version() {
        if (version == null) {
            throw new IllegalStateException("The version variable has to be set.");
        }
        return version;
    }

    /**
     * Returns whether this project's version was set.
     *
     * @return {@code true} if the version was set; or
     * {@code false} otherwise
     * @since 2.2.1
     */
    public boolean hasVersion() {
        return version != null;
    }

    /**
     * Returns the project's main class to execute.
     *
     * @since 1.5
     */
    public String mainClass() {
        return mainClass;
    }

    /**
     * Returns the project's module to execute.
     *
     * @since 2.1
     */
    public String module() {
        return module;
    }

    /**
     * Returns the list of repositories for this project.
     * <p>
     * This list can be modified to change the repositories that the project uses.
     *
     * @since 1.5
     */
    public List<Repository> repositories() {
        if (repositories == null) {
            repositories = new ArrayList<>();
        }
        return repositories;
    }

    /**
     * Adds repositories to this project.
     *
     * @param repositories the repositories to add
     * @since 1.5.6
     */
    public void repositories(Repository... repositories) {
        for (var repository : repositories) {
            repositories().add(repository);
        }
    }

    /**
     * Returns the project's dependencies.
     * <p>
     * This collection can be modified to change the dependencies that the project uses.
     *
     * @since 1.5
     */
    public DependencyScopes dependencies() {
        if (dependencies == null) {
            dependencies = new DependencyScopes();
        }
        return dependencies;
    }

    private ExtensionClasspath extensionClasspath_ = null;

    /**
     * Creates the version resolution for a dependency scope, applying the
     * version overrides from the properties and the BOMs that are
     * effective for that scope.
     * <p>
     * This is the same resolution that the build uses for that scope, use
     * it when resolving dependencies yourself, for instance with
     * {@link DependencyResolver}, so that the versions agree with the
     * build.
     *
     * @param scope the scope to create the version resolution for
     * @return the version resolution for the scope
     * @since 3.0.0
     */
    public VersionResolution versionResolution(Scope scope) {
        return new VersionResolution(properties(), artifactRetriever(), repositories(), dependencies().effectiveBoms(scope));
    }

    /**
     * Returns the jar files of a single dependency in a scope, together
     * with its transitive compile and runtime dependencies.
     * <p>
     * Use this to build an isolated classpath for one dependency, for
     * instance to launch an external tool in its own process, without
     * including the other dependencies of the scope. The dependency is
     * looked up by group and artifact in the scope's declarations.
     * <p>
     * The declarations are those of this project instance, not the files
     * in the lib directory: a project that is merely pointed at an
     * existing project directory doesn't have any. This is different from
     * {@link #extensionClasspathJars(String, String)} which reads the
     * extension declarations from the wrapper properties on disk.
     * <p>
     * The files are the artifacts of the download of the scope, at the
     * versions that resolving the whole scope picked, which can be higher
     * than the version this dependency declares. The compile and runtime
     * scopes share one resolution over their two lib directories, so a
     * lookup in either of them returns files from both.
     * <p>
     * They are named by that resolution and aren't looked for on disk, so
     * a file doesn't have to be there: all of them are missing until the
     * dependencies of the scope are downloaded, and one stays missing when
     * no repository has a jar for its artifact.
     *
     * @param scope      the scope the dependency is declared in
     * @param groupId    the group of the dependency
     * @param artifactId the artifact of the dependency
     * @return the jar files of the dependency and its transitive
     * dependencies
     * @throws IllegalArgumentException when the dependency isn't declared
     *                                  in the scope, or when the scope has
     *                                  no lib directory
     * @since 3.0.0
     */
    public List<File> dependencyClasspathJars(Scope scope, String groupId, String artifactId) {
        return dependencyClasspathJars(scope, new Dependency(groupId, artifactId));
    }

    /**
     * Returns the jar files of a single dependency in a scope, together
     * with its transitive compile and runtime dependencies.
     * <p>
     * This variant carries the full dependency identity, use it when the
     * dependency is declared with a classifier or type, for instance
     * {@code dependencyClasspathJars(test, dependency("org.jacoco:org.jacoco.agent:0.8.15:runtime"))}.
     * The version can be different from the dependency passed in.
     *
     * @param scope      the scope the dependency is declared in
     * @param dependency the dependency to look for
     * @return the jar files of the dependency and its transitive
     * dependencies
     * @throws IllegalArgumentException when the dependency isn't declared
     *                                  in the scope, or when the scope has
     *                                  no lib directory
     * @since 3.0.0
     */
    public List<File> dependencyClasspathJars(Scope scope, Dependency dependency) {
        var coordinate = ClasspathJars.coordinate(dependency);

        // the transfer of a scope with nowhere to write into fails too, a
        // file of it could never be on disk, and the compile and runtime
        // lookups reach into both of their directories
        for (var classpath_scope : classpathScopes(scope)) {
            var classpath_target = classpathTarget(classpath_scope);
            // a scope that has only a modules directory transfers its
            // modules into it, and a module pulls in modules
            if (classpath_target.directory() == null && classpath_target.modulesDirectory() == null) {
                throw new IllegalArgumentException("The " + classpath_scope + " scope of this project has no lib directory, " +
                                                   "its dependencies are never transferred.");
            }
        }

        var declared = dependencies().scope(scope).get(dependency);
        if (declared == null) {
            throw new IllegalArgumentException("Dependency '" + coordinate + "' isn't declared in the " + scope + " scope. " +
                                               "The lookup uses the dependencies that are declared on this project instance, not the files in its lib directory.");
        }

        // the classpath cache has a hash of its own, writing it never makes
        // the automatic download and purge look done
        var cache = new BldCache(libBldDirectory(), new VersionResolution(properties()));
        cache.cacheDependencyClasspathHash(repositories(), dependencies());
        if (cache.isDependencyClasspathHashValid()) {
            var cached = cache.getCachedDependencyClasspath(scope, coordinate);
            if (cached != null && !cached.isEmpty()) {
                // an entry that this configuration can't place is one to
                // resolve again, offline that resolution reaches for
                // repositories that aren't there and the stored names are
                // all there is
                if (offline() || ClasspathJars.placesEveryEntry(classpathTargets(scope), cached)) {
                    return ClasspathJars.resolveCachedFiles(classpathTargets(scope), cached);
                }
            }
        }

        var transferred = classpathTransferred(scope, cache.dependencyClasspathHash());
        // the download transfers with a resolution of the properties alone,
        // the BOMs of the scope don't take part in the file names
        var transfer = new ClasspathJars.Transfer(properties(), new VersionResolution(properties()), artifactRetriever(), repositories());
        var jars = ClasspathJars.jars(declared, transferred, transfer, List.of());

        // an empty classpath isn't stored, a stored empty value can't be
        // told apart from one that another tool truncated
        if (!jars.isEmpty()) {
            cache.cacheDependencyClasspath(scope, coordinate, jars.stream().map(ClasspathJars.Jar::entry).toList());
            try {
                cache.writeCache();
            } catch (RuntimeException e) {
                // the classpath was resolved, a cache that can't be written
                // only makes the next lookup resolve it again
            }
        }
        return jars.stream().map(ClasspathJars.Jar::file).toList();
    }

    private String classpathResolutionsHash_ = null;
    private final Map<Scope, DependencySet> classpathResolutions_ = new EnumMap<>(Scope.class);

    private static List<Scope> classpathScopes(Scope scope) {
        // the compile and runtime downloads divide one resolution over
        // their two directories, the runtime one leaves out what the
        // compile scope holds, and a runtime dependency of a compile
        // artifact is only transferred by the runtime download
        return (scope == Scope.compile || scope == runtime) ? List.of(Scope.compile, runtime) : List.of(scope);
    }

    private ClasspathJars.Target classpathTarget(Scope scope) {
        return switch (scope) {
            case compile -> ClasspathJars.compileTarget(libCompileDirectory(), libCompileModulesDirectory());
            case provided -> ClasspathJars.scopeTarget(libProvidedDirectory(), libProvidedModulesDirectory());
            case runtime -> ClasspathJars.runtimeTarget(libRuntimeDirectory(), libRuntimeModulesDirectory());
            case standalone -> ClasspathJars.scopeTarget(libStandaloneDirectory(), libStandaloneModulesDirectory());
            case test -> ClasspathJars.scopeTarget(libTestDirectory(), libTestModulesDirectory());
        };
    }

    private List<ClasspathJars.Target> classpathTargets(Scope scope) {
        return classpathScopes(scope).stream().map(this::classpathTarget).toList();
    }

    private List<ClasspathJars.Transferred> classpathTransferred(Scope scope, String hash) {
        // the resolved sets are reused across the lookups of one build, the
        // hash covers the declarations they were resolved from so that a
        // project instance whose dependencies changed resolves them again
        if (!Objects.equals(hash, classpathResolutionsHash_)) {
            classpathResolutions_.clear();
            classpathResolutionsHash_ = hash;
        }
        return classpathScopes(scope).stream()
            .map(resolved -> new ClasspathJars.Transferred(resolvedScopeDependencies(resolved), classpathTarget(resolved)))
            .toList();
    }

    private DependencySet resolvedScopeDependencies(Scope scope) {
        return classpathResolutions_.computeIfAbsent(scope, key -> switch (key) {
            case compile -> dependencies().resolveCompileDependencies(properties(), artifactRetriever(), repositories());
            case provided -> dependencies().resolveProvidedDependencies(properties(), artifactRetriever(), repositories());
            case runtime -> dependencies().resolveRuntimeDependencies(properties(), artifactRetriever(), repositories());
            case standalone -> dependencies().resolveStandaloneDependencies(properties(), artifactRetriever(), repositories());
            case test -> dependencies().resolveTestDependencies(properties(), artifactRetriever(), repositories());
        });
    }

    /**
     * Returns the jar files of a single dependency of the bld extensions,
     * together with its transitive compile and runtime dependencies.
     * <p>
     * The extensions that are declared in the bld wrapper properties are
     * resolved the same way the wrapper does, the dependency is looked up
     * by group and artifact in that resolved set and its resolved version
     * is used. This works both for a dependency that is declared as an
     * extension itself and for one that an extension brought in
     * transitively.
     * <p>
     * The files are the artifacts that the wrapper transferred into the
     * bld lib directory. bld itself is left out, the wrapper doesn't
     * transfer it since it already runs the build.
     * <p>
     * They are named by the resolution of the extensions and aren't looked
     * for on disk, so a file doesn't have to be there: all of them are
     * missing until the wrapper transfers the extensions, and one stays
     * missing when no repository has a jar for its artifact.
     *
     * @param groupId    the group of the dependency
     * @param artifactId the artifact of the dependency
     * @return the jar files of the dependency and its transitive
     * dependencies
     * @throws IllegalArgumentException when the dependency isn't part of
     *                                  the extensions of this project
     * @since 3.0.0
     */
    public List<File> extensionClasspathJars(String groupId, String artifactId) {
        return extensionClasspathJars(new Dependency(groupId, artifactId));
    }

    /**
     * Returns the jar files of a single dependency of the bld extensions,
     * together with its transitive compile and runtime dependencies.
     * <p>
     * This variant carries the full dependency identity, use it when the
     * dependency has a classifier or type. The version can be different
     * from the dependency passed in.
     *
     * @param dependency the dependency to look for
     * @return the jar files of the dependency and its transitive
     * dependencies
     * @throws IllegalArgumentException when the dependency isn't part of
     *                                  the extensions of this project
     * @since 3.0.0
     */
    public List<File> extensionClasspathJars(Dependency dependency) {
        // the wrapper reading and resolution lives in its own class since
        // it works from the wrapper properties on disk, not from the
        // declarations of this project instance, reading them again for
        // every lookup picks up a changed wrapper properties file while
        // the previous helper is kept as long as they are the same, it
        // holds the resolved extensions of this build
        var fresh = new ExtensionClasspath(workDirectory(), libBldDirectory(), artifactRetriever());
        if (extensionClasspath_ == null || !extensionClasspath_.hasSameDeclarationsAs(fresh)) {
            extensionClasspath_ = fresh;
        }
        return extensionClasspath_.classpathJars(dependency, offline());
    }

    /**
     * Returns the java release targets for this project.
     *
     * @since 1.5.18
     */
    public Integer javaRelease() {
        return javaRelease;
    }

    /**
     * Returns the tool that is used for running the java main class.
     *
     * @since 1.5
     */
    public String javaTool() {
        return Objects.requireNonNullElse(javaTool, "java");
    }

    /**
     * Returns the base name that is used for creating archives.
     * By default, this returns the lower-cased project name.
     *
     * @since 1.5
     */
    public String archiveBaseName() {
        return Objects.requireNonNullElseGet(archiveBaseName, () -> name().toLowerCase(Locale.ENGLISH));
    }

    /**
     * Returns the filename to use for the main jar archive creation.
     * By default, appends the version and the {@code jar} extension to the {@link #archiveBaseName()}.
     *
     * @since 1.5
     */
    public String jarFileName() {
        return Objects.requireNonNullElseGet(jarFileName, () -> archiveBaseName() + "-" + version() + ".jar");
    }

    /**
     * Returns the filename to use for the sources jar archive creation.
     * By default, appends the version, {@code "sources"} and the {@code jar} extension to the {@link #archiveBaseName()}.
     *
     * @since 1.5.10
     */
    public String sourcesJarFileName() {
        return Objects.requireNonNullElseGet(sourcesJarFileName, () -> archiveBaseName() + "-" + version() + "-sources" + ".jar");
    }

    /**
     * Returns the filename to use for the javadoc jar archive creation.
     * By default, appends the version, {@code "javadoc"} and the {@code jar} extension to the {@link #archiveBaseName()}.
     *
     * @since 1.5.10
     */
    public String javadocJarFileName() {
        return Objects.requireNonNullElseGet(javadocJarFileName, () -> archiveBaseName() + "-" + version() + "-javadoc" + ".jar");
    }

    /**
     * Returns the filename to use for the uber jar archive creation.
     * By default, appends the version, the {@code "-uber"} suffix and the {@code jar} extension to the {@link #archiveBaseName()}.
     *
     * @since 1.5
     */
    public String uberJarFileName() {
        return Objects.requireNonNullElseGet(uberJarFileName, () -> archiveBaseName() + "-" + version() + "-uber.jar");
    }

    /**
     * Returns main class to run the UberJar with.
     * By default, returns the same as {@link #mainClass()}.
     *
     * @since 1.5
     */
    public String uberJarMainClass() {
        if (uberJarMainClass != null) {
            return uberJarMainClass;
        }
        if (mainClass() != null) {
            return mainClass();
        }

        throw new IllegalStateException("The mainClass variable has to be set.");
    }

    /**
     * Indicates whether dependencies should be automatically downloaded and purged when changes are detected.
     * By default, returns {@code false}.
     *
     * @since 1.5.6
     */
    public boolean autoDownloadPurge() {
        return Objects.requireNonNullElse(autoDownloadPurge, Boolean.FALSE);
    }

    /**
     * Returns whether sources should be downloaded for the dependencies.
     * By default, returns {@code false}.
     *
     * @since 1.5.6
     */
    public boolean downloadSources() {
        return Objects.requireNonNullElse(downloadSources, Boolean.FALSE);
    }

    /**
     * Returns whether javadocs should be downloaded for the dependencies.
     * By default, returns {@code false}.
     *
     * @since 1.5.6
     */
    public boolean downloadJavadoc() {
        return Objects.requireNonNullElse(downloadJavadoc, Boolean.FALSE);
    }

    /*
     * File collections
     */

    /**
     * Returns all a list with all the main Java source files.
     *
     * @since 1.5
     */
    public List<File> mainSourceFiles() {
        return FileUtils.getJavaFileList(srcMainJavaDirectory());
    }

    /**
     * Returns all a list with all the test Java source files.
     *
     * @since 1.5
     */
    public List<File> testSourceFiles() {
        return FileUtils.getJavaFileList(srcTestJavaDirectory());
    }

    /*
     * Project classpaths
     */

    private static final Pattern JAR_EXCLUDE_SOURCES_PATTERN = Pattern.compile("^.*-sources\\.jar$", Pattern.CASE_INSENSITIVE);
    private static final Pattern JAR_EXCLUDE_JAVADOC_PATTERN = Pattern.compile("^.*-javadoc\\.jar$", Pattern.CASE_INSENSITIVE);
    private static final Pattern[] INCLUDED_JARS = new Pattern[]{JAR_FILE_PATTERN};
    private static final Pattern[] EXCLUDED_JARS = new Pattern[]{JAR_EXCLUDE_SOURCES_PATTERN, JAR_EXCLUDE_JAVADOC_PATTERN};

    /**
     * Returns all the jar files that are in the compile scope classpath.
     * <p>
     * By default, this collects all the jar files in the {@link #libCompileDirectory()}
     * and adds all the jar files from the compile scope local dependencies.
     *
     * @since 1.5
     */
    public List<File> compileClasspathJars() {
        // detect the jar files in the compile lib directory
        var dir_abs = libCompileDirectory().getAbsoluteFile();
        var jar_files = FileUtils.getFileList(dir_abs, INCLUDED_JARS, EXCLUDED_JARS);

        // build the compilation classpath
        var classpath = new ArrayList<>(jar_files.stream().map(file -> new File(dir_abs, file)).toList());
        addLocalDependencies(classpath, Scope.compile);
        return classpath;
    }

    /**
     * Returns all the jar files that are in the compile scope module path.
     * <p>
     * By default, this collects all the jar files in the {@link #libCompileModulesDirectory()}
     * and adds all the jar files from the compile scope local modules.
     *
     * @since 2.1
     */
    public List<File> compileModulePathJars() {
        // detect the jar files in the modules compile lib directory
        var dir_abs = libCompileModulesDirectory().getAbsoluteFile();
        var jar_files = FileUtils.getFileList(dir_abs, INCLUDED_JARS, EXCLUDED_JARS);

        // build the compilation module path
        var module_path = new ArrayList<>(jar_files.stream().map(file -> new File(dir_abs, file)).toList());
        addLocalModules(module_path, Scope.compile);
        return module_path;
    }

    /**
     * Returns all the jar files that are in the provided scope classpath.
     * <p>
     * By default, this collects all the jar files in the {@link #libProvidedDirectory()}
     * and adds all the jar files from the provided scope local dependencies.
     *
     * @since 1.8
     */
    public List<File> providedClasspathJars() {
        // detect the jar files in the provided lib directory
        var dir_abs = libProvidedDirectory().getAbsoluteFile();
        var jar_files = FileUtils.getFileList(dir_abs, INCLUDED_JARS, EXCLUDED_JARS);

        // build the provided classpath
        var classpath = new ArrayList<>(jar_files.stream().map(file -> new File(dir_abs, file)).toList());
        addLocalDependencies(classpath, Scope.provided);
        return classpath;
    }

    /**
     * Returns all the jar files that are in the provided scope module path.
     * <p>
     * By default, this collects all the jar files in the {@link #libProvidedModulesDirectory()}
     * and adds all the jar files from the provided scope local modules.
     *
     * @since 2.1
     */
    public List<File> providedModulePathJars() {
        // detect the jar files in the modules provided lib directory
        var dir_abs = libProvidedModulesDirectory().getAbsoluteFile();
        var jar_files = FileUtils.getFileList(dir_abs, INCLUDED_JARS, EXCLUDED_JARS);

        // build the provided module path
        var module_path = new ArrayList<>(jar_files.stream().map(file -> new File(dir_abs, file)).toList());
        addLocalModules(module_path, Scope.provided);
        return module_path;
    }

    /**
     * Returns all the jar files that are in the runtime scope classpath.
     * <p>
     * By default, this collects all the jar files in the {@link #libRuntimeDirectory()}
     * and adds all the jar files from the runtime scope local dependencies.
     *
     * @since 1.5
     */
    public List<File> runtimeClasspathJars() {
        // detect the jar files in the runtime lib directory
        var dir_abs = libRuntimeDirectory().getAbsoluteFile();
        var jar_files = FileUtils.getFileList(dir_abs, INCLUDED_JARS, EXCLUDED_JARS);

        // build the runtime classpath
        var classpath = new ArrayList<>(jar_files.stream().map(file -> new File(dir_abs, file)).toList());
        addLocalDependencies(classpath, Scope.runtime);
        return classpath;
    }

    /**
     * Returns all the jar files that are in the runtime scope module path.
     * <p>
     * By default, this collects all the jar files in the {@link #libRuntimeModulesDirectory()}
     * and adds all the jar files from the runtime scope local modules.
     *
     * @since 2.1
     */
    public List<File> runtimeModulePathJars() {
        // detect the jar files in the modules runtime lib directory
        var dir_abs = libRuntimeModulesDirectory().getAbsoluteFile();
        var jar_files = FileUtils.getFileList(dir_abs, INCLUDED_JARS, EXCLUDED_JARS);

        // build the runtime module path
        var module_path = new ArrayList<>(jar_files.stream().map(file -> new File(dir_abs, file)).toList());
        addLocalModules(module_path, Scope.runtime);
        return module_path;
    }

    /**
     * Returns all the jar files that are in the standalone scope classpath.
     * <p>
     * By default, this collects all the jar files in the {@link #libStandaloneDirectory()}
     * and adds all the jar files from the standalone scope local dependencies.
     *
     * @since 1.5
     */
    public List<File> standaloneClasspathJars() {
        // build the standalone classpath
        List<File> classpath;
        if (libStandaloneDirectory() == null) {
            classpath = new ArrayList<>();
        } else {
            // detect the jar files in the standalone lib directory
            var dir_abs = libStandaloneDirectory().getAbsoluteFile();
            var jar_files = FileUtils.getFileList(dir_abs, INCLUDED_JARS, EXCLUDED_JARS);

            classpath = new ArrayList<>(jar_files.stream().map(file -> new File(dir_abs, file)).toList());
        }
        addLocalDependencies(classpath, Scope.standalone);
        return classpath;
    }

    /**
     * Returns all the jar files that are in the standalone scope module path.
     * <p>
     * By default, this collects all the jar files in the {@link #libStandaloneModulesDirectory()}
     * and adds all the jar files from the standalone scope local modules.
     *
     * @since 2.1
     */
    public List<File> standaloneModulePathJars() {
        // build the standalone classpath
        List<File> module_path;
        if (libStandaloneModulesDirectory() == null) {
            module_path = new ArrayList<>();
        } else {
            // detect the jar files in the modules standalone lib directory
            var dir_abs = libStandaloneModulesDirectory().getAbsoluteFile();
            var jar_files = FileUtils.getFileList(dir_abs, INCLUDED_JARS, EXCLUDED_JARS);

            module_path = new ArrayList<>(jar_files.stream().map(file -> new File(dir_abs, file)).toList());
        }
        addLocalModules(module_path, Scope.standalone);
        return module_path;
    }

    /**
     * Returns all the jar files that are in the test scope classpath.
     * <p>
     * By default, this collects all the jar files in the {@link #libTestDirectory()}
     * and adds all the jar files from the test scope local dependencies.
     *
     * @since 1.5
     */
    public List<File> testClasspathJars() {
        // detect the jar files in the test lib directory
        var dir_abs = libTestDirectory().getAbsoluteFile();
        var jar_files = FileUtils.getFileList(dir_abs, INCLUDED_JARS, EXCLUDED_JARS);

        // build the test classpath
        var classpath = new ArrayList<>(jar_files.stream().map(file -> new File(dir_abs, file)).toList());
        addLocalDependencies(classpath, Scope.test);
        return classpath;
    }

    /**
     * Returns all the jar files that are in the test scope module path.
     * <p>
     * By default, this collects all the jar files in the {@link #libTestModulesDirectory()}
     * and adds all the jar files from the test scope local modules.
     *
     * @since 2.1
     */
    public List<File> testModulePathJars() {
        // detect the jar files in the test lib directory
        var dir_abs = libTestModulesDirectory().getAbsoluteFile();
        var jar_files = FileUtils.getFileList(dir_abs, INCLUDED_JARS, EXCLUDED_JARS);

        // build the test module path
        var module_path = new ArrayList<>(jar_files.stream().map(file -> new File(dir_abs, file)).toList());
        addLocalModules(module_path, Scope.test);
        return module_path;
    }

    private void addLocalDependencies(List<File> classpath, Scope scope) {
        if (dependencies.get(scope) == null) {
            return;
        }
        for (var dependency : dependencies.get(scope).localDependencies()) {
            addLocalJars(classpath, dependency.path());
        }
    }

    private void addLocalModules(List<File> classpath, Scope scope) {
        if (dependencies.get(scope) == null) {
            return;
        }
        for (var module : dependencies.get(scope).localModules()) {
            addLocalJars(classpath, module.path());
        }
    }

    private void addLocalJars(List<File> jars, String path) {
        var local_path = Path.of(path);
        if (!local_path.isAbsolute()) {
            local_path = workDirectory().toPath().resolve(path);
        }

        if (!Files.exists(local_path)) {
            if (verbose()) {
                System.err.println("Invalid local dependency or module path, skipped: " + path);
            }
            return;
        }

        if (Files.isDirectory(local_path)) {
            var local_jar_files = FileUtils.getFileList(local_path.toFile(), INCLUDED_JARS, EXCLUDED_JARS);
            for (var jar : local_jar_files) {
                jars.add(local_path.resolve(jar).toFile());
            }
        } else {
            jars.add(local_path.toFile());
        }
    }

    /**
     * Returns all the classpath entries for compiling the main sources.
     * <p>
     * By default, this converts the files from {@link #compileClasspathJars()} and {@link #providedClasspathJars()} to absolute paths.
     *
     * @since 1.5
     */
    public List<String> compileMainClasspath() {
        return FileUtils.combineToAbsolutePaths(compileClasspathJars(), providedClasspathJars());
    }

    /**
     * Returns all the module path entries for compiling the main sources.
     * <p>
     * By default, this converts the files from {@link #compileModulePathJars()} and {@link #providedModulePathJars()} to absolute paths.
     *
     * @since 2.1
     */
    public List<String> compileMainModulePath() {
        return FileUtils.combineToAbsolutePaths(compileModulePathJars(), providedModulePathJars());
    }

    /**
     * Returns all the classpath entries for compiling the test sources.
     * <p>
     * By default, this converts the files from {@link #compileClasspathJars()}, {@link #providedClasspathJars()} and
     * {@link #testClasspathJars()} to absolute paths, as well as the {@link #buildMainDirectory()}
     *
     * @since 1.5
     */
    public List<String> compileTestClasspath() {
        var paths = new ArrayList<String>();
        paths.add(buildMainDirectory().getAbsolutePath());
        paths.addAll(FileUtils.combineToAbsolutePaths(compileClasspathJars(), providedClasspathJars(), testClasspathJars()));
        return paths;
    }

    /**
     * Returns all the module path entries for compiling the test sources.
     * <p>
     * By default, this converts the files from {@link #compileModulePathJars()}, {@link #providedModulePathJars()} and
     * {@link #testModulePathJars()} to absolute paths.
     *
     * @since 2.1
     */
    public List<String> compileTestModulePath() {
       return FileUtils.combineToAbsolutePaths(compileModulePathJars(), providedModulePathJars(), testModulePathJars());
    }

    /**
     * Returns all the classpath entries for running the application.
     * <p>
     * By default, this converts the files from {@link #compileClasspathJars()},
     * {@link #runtimeClasspathJars()} and {@link #standaloneClasspathJars()} to absolute paths,
     * as well as the {@link #srcMainResourcesDirectory()} and {@link #buildMainDirectory()}
     *
     * @since 1.5
     */
    public List<String> runClasspath() {
        var paths = new ArrayList<String>();
        paths.add(srcMainResourcesDirectory().getAbsolutePath());
        paths.add(buildMainDirectory().getAbsolutePath());
        paths.addAll(FileUtils.combineToAbsolutePaths(compileClasspathJars(), runtimeClasspathJars(), standaloneClasspathJars()));
        return paths;
    }

    /**
     * Returns all the module path entries for running the application.
     * <p>
     * By default, this converts the files from {@link #compileModulePathJars()},
     * {@link #runtimeModulePathJars()} and {@link #standaloneModulePathJars()} to absolute paths.
     *
     * @since 2.1
     */
    public List<String> runModulePath() {
       return FileUtils.combineToAbsolutePaths(compileModulePathJars(), runtimeModulePathJars(), standaloneModulePathJars());
    }

    /**
     * Returns all the classpath entries for testing the application.
     * <p>
     * By default, this converts the files from {@link #compileClasspathJars()}, {@link #providedClasspathJars()},
     * {@link #runtimeClasspathJars()}  and {@link #testClasspathJars()}
     * to absolute paths, as well as the {@link #srcMainResourcesDirectory()},
     * {@link #buildMainDirectory()} and {@link #buildTestDirectory()}
     *
     * @since 1.5
     */
    public List<String> testClasspath() {
        var paths = new ArrayList<String>();
        paths.add(srcMainResourcesDirectory().getAbsolutePath());
        paths.add(srcTestResourcesDirectory().getAbsolutePath());
        paths.add(buildMainDirectory().getAbsolutePath());
        paths.add(buildTestDirectory().getAbsolutePath());
        paths.addAll(FileUtils.combineToAbsolutePaths(compileClasspathJars(), providedClasspathJars(), runtimeClasspathJars(), standaloneClasspathJars(), testClasspathJars()));
        return paths;
    }

    /**
     * Returns all the module path entries for testing the application.
     * <p>
     * By default, this converts the files from {@link #compileModulePathJars()}, {@link #providedModulePathJars()},
     * {@link #runtimeModulePathJars()}  and {@link #testModulePathJars()}
     * to absolute paths.
     *
     * @since 2.1
     */
    public List<String> testModulePath() {
        return FileUtils.combineToAbsolutePaths(compileModulePathJars(), providedModulePathJars(), runtimeModulePathJars(), standaloneModulePathJars(), testModulePathJars());
    }

    /**
     * Executes download and purge commands automatically when the
     * {@code autoDownloadPurge} flag is set and changes have been detected.
     *
     * @throws Exception when an exception occurs during the auto download purge operation
     * @since 1.6.0
     */
    public void executeAutoDownloadPurge()
    throws Exception {
        download();
        purge();
    }

    /**
     * Performs the automatic download and purge of the project
     * dependencies when it's enabled through {@link #autoDownloadPurge()}
     * and the project isn't offline.
     * <p>
     * The dependencies are only refreshed when the dependency cache is
     * stale, so that repeated invocations are cheap.
     *
     * @since 3.0.0
     */
    public void performAutoDownloadPurgeIfEnabled() {
        if (!offline() && autoDownloadPurge()) {
            performAutoDownloadPurge();
        }
    }

    private void clearCachedDependencyClasspaths(boolean completed) {
        // an offline command transfers and deletes nothing, the stored names
        // still point at the artifacts that are on disk
        if (offline() || !new File(libBldDirectory(), BldCache.BLD_CACHE).exists()) {
            return;
        }

        try {
            var cache = new BldCache(libBldDirectory(), new VersionResolution(properties()));
            // writing the cache for nothing changes its timestamp, which is
            // what a build cache of a CI run keys on
            if (!cache.hasCachedDependencyClasspaths()) {
                return;
            }

            cache.clearCachedDependencyClasspaths();
            cache.writeCache();
        } catch (RuntimeException e) {
            // a command that already failed is the one to report, this may
            // not replace its exception with one about the cache
            if (completed) {
                throw e;
            }
        }
    }

    private void performAutoDownloadPurge() {
        var resolution = new VersionResolution(properties());
        var cache = new BldCache(libBldDirectory(), resolution);
        cache.cacheDependenciesHash(repositories(), dependencies());
        cache.cacheDependenciesDownloads(downloadSources(), downloadJavadoc());
        if (cache.isDependenciesCacheValid()) {
            return;
        }

        try {
            executeAutoDownloadPurge();

            cache.writeCache();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public int execute(String[] arguments) {
        var remainingArguments = new ArrayList<>(List.of(arguments));
        var auto = remainingArguments.remove(AUTO_DOWNLOAD_PURGE_OPTION);

        if (remainingArguments.contains(BuildExecutor.ARG_USE_STDERR)) {
            // the build output is sent to standard error so that standard
            // output stays free for the MCP protocol, done before the
            // automatic download and purge produces any output
            System.setOut(System.err);
        }
        if (!offline() &&
            (autoDownloadPurge() || auto)) {
            performAutoDownloadPurge();
        }

        return super.execute(remainingArguments.toArray(new String[0]));
    }
}
