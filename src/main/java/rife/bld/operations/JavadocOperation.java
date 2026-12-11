/*
 * Copyright 2001-2023 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import rife.bld.BaseProject;
import rife.bld.operations.exceptions.ExitStatusException;
import rife.tools.FileUtils;
import rife.tools.StringUtils;

import javax.tools.*;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Generates javadocs for the main project sources.
 * <p>
 * A class path or module path among the javadoc options is added to the one
 * that this operation generates with, instead of replacing it.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 1.5.10
 */
public class JavadocOperation extends AbstractOperation<JavadocOperation> {
    private File buildDirectory_;
    private final List<String> classpath_ = new ArrayList<>();
    private final List<String> modulePath_ = new ArrayList<>();
    private final List<File> sourceFiles_ = new ArrayList<>();
    private final List<File> sourceDirectories_ = new ArrayList<>();
    /**
     * The doclint checks that are used when the operation has no doclint
     * option of its own, everything except the ones about members without
     * documentation.
     *
     * @since 3.1.0
     */
    public static final String DEFAULT_DOCLINT = "all,-missing";

    private final JavadocOptions javadocOptions_ = new JavadocOptions();
    private final List<Diagnostic<? extends JavaFileObject>> diagnostics_ = new ArrayList<>();
    private final List<Pattern> included_ = new ArrayList<>();
    private final List<Pattern> excluded_ = new ArrayList<>();

    /**
     * Performs the javadoc operation.
     *
     * @since 1.5.10
     */
    public void execute()
    throws IOException, ExitStatusException {
        executeCreateBuildDirectories();
        executeBuildSources();
        if (!diagnostics().isEmpty()) {
            throw new ExitStatusException(ExitStatusException.EXIT_FAILURE);
        }
        if (!silent()) {
            System.out.println("Javadoc generated successfully.");
        }
    }

    /**
     * Part of the {@link #execute} operation, creates the build directories.
     *
     * @since 1.5.10
     */
    protected void executeCreateBuildDirectories() {
        if (buildDirectory() != null) {
            buildDirectory().mkdirs();
        }
    }

    /**
     * Part of the {@link #execute} operation, builds the main sources.
     *
     * @since 1.5.10
     */
    protected void executeBuildSources()
    throws IOException {
        var sources = new ArrayList<>(sourceFiles());
        for (var directory : sourceDirectories()) {
            sources.addAll(FileUtils.getJavaFileList(directory));
        }
        executeBuildSources(
            classpath(),
            modulePath(),
            sources,
            buildDirectory());
    }

    /**
     * Part of the {@link #execute} operation, build sources to a destination.
     *
     * @param classpath   the classpath list used for the javadoc generation
     * @param modulePath  the module path list used for the javadoc generation
     * @param sources     the source files to compile
     * @param destination the destination directory
     * @since 2.1
     */
    protected void executeBuildSources(List<String> classpath, List<String> modulePath, List<File> sources, File destination)
    throws IOException {
        if (sources.isEmpty() || destination == null) {
            return;
        }

        var filtered_sources = new ArrayList<File>();
        for (var source : sources) {
            if (StringUtils.filter(source.getAbsolutePath(), included(), excluded(), false)) {
                filtered_sources.add(source);
            }
        }

        if (verbose()) {
            for (var source : filtered_sources) {
                System.out.println("Documenting source '" + source.getAbsolutePath() + "' into '" + destination.getAbsolutePath() + "'");
            }
        }

        var documentation = ToolProvider.getSystemDocumentationTool();
        try (var file_manager = documentation.getStandardFileManager(null, null, null)) {
            var compilation_units = file_manager.getJavaFileObjectsFromFiles(filtered_sources);
            var diagnostics = new DiagnosticCollector<JavaFileObject>();
            var options = new ArrayList<>(List.of("-d", destination.getAbsolutePath()));
            // the paths are taken out of a copy, so that a generation
            // leaves the javadoc options of the operation as they are
            var javadoc_options = new ArrayList<>(javadocOptions());

            var class_path = ToolOptionPaths.collectClassPath(javadoc_options, classpath);
            if (!class_path.isEmpty()) {
                options.addAll(List.of(ToolOptionPaths.OPTION_CP, class_path));
            }

            var module_path = ToolOptionPaths.collectModulePath(javadoc_options, modulePath);
            if (!module_path.isEmpty()) {
                options.addAll(List.of(ToolOptionPaths.OPTION_P, module_path));
            }

            // doclint warns about every member without documentation, which
            // is noise for most projects, a project that wants those sets a
            // doclint option itself. The other checks stay on, they report
            // errors that are meant to fail the build
            if (javadoc_options.stream().noneMatch(o -> o.startsWith("-Xdoclint"))) {
                options.add("-Xdoclint:" + DEFAULT_DOCLINT);
            }
            options.addAll(javadoc_options);
            var documentation_task = documentation.getTask(null, file_manager, diagnostics, null, options, compilation_units);
            var success = documentation_task.call();
            if (!success) {
                diagnostics_.addAll(diagnostics.getDiagnostics());
            }
            if (!success || !silent()) {
                executeProcessDiagnostics(diagnostics);
            }
        }
    }

    /**
     * Part of the {@link #execute} operation, processes the generation diagnostics.
     * <p>
     * This happens after a successful generation too, unless the operation
     * is silent, so the collector can be empty when there is nothing to
     * report.
     *
     * @param diagnostics the diagnostics to process
     * @since 1.5.10
     */
    protected void executeProcessDiagnostics(DiagnosticCollector<JavaFileObject> diagnostics) {
        for (var diagnostic : diagnostics.getDiagnostics()) {
            System.err.print(executeFormatDiagnostic(diagnostic));
        }
    }

    /**
     * Part of the {@link #execute} operation, format a single diagnostic.
     *
     * @param diagnostic the diagnostic to format
     * @return a string representation of the diagnostic
     * @since 1.5.10
     */
    protected String executeFormatDiagnostic(Diagnostic<? extends JavaFileObject> diagnostic) {
        return diagnostic.toString() + System.lineSeparator();
    }

    /**
     * Configures a javadoc operation from a {@link BaseProject}.
     *
     * @param project the project to configure the javadoc operation from
     * @since 1.5.10
     */
    public JavadocOperation fromProject(BaseProject project) {
        var operation = verbose(project.verbose())
            .buildDirectory(project.buildJavadocDirectory())
            .classpath(project.compileMainClasspath())
            .classpath(project.buildMainDirectory().getAbsolutePath())
            .modulePath(project.compileMainModulePath())
            .sourceFiles(project.mainSourceFiles());
        if (project.javaRelease() != null && !javadocOptions().containsRelease()) {
            javadocOptions().release(project.javaRelease());
        }
        return operation;
    }

    /**
     * Provides the javadoc build destination directory.
     *
     * @param directory the directory to use for the javadoc build destination
     * @return this operation instance
     * @since 1.5.10
     */
    public JavadocOperation buildDirectory(File directory) {
        buildDirectory_ = directory;
        return this;
    }

    /**
     * Provides entries for the javadoc classpath.
     *
     * @param classpath classpath entries
     * @return this operation instance
     * @since 1.5.18
     */
    public JavadocOperation classpath(String... classpath) {
        classpath_.addAll(Arrays.asList(classpath));
        return this;
    }

    /**
     * Provides a list of entries for the javadoc classpath.
     * <p>
     * A copy will be created to allow this list to be independently modifiable.
     *
     * @param classpath a list of classpath entries
     * @return this operation instance
     * @since 1.5.10
     */
    public JavadocOperation classpath(List<String> classpath) {
        classpath_.addAll(classpath);
        return this;
    }

    /**
     * Provides entries for the javadoc module path.
     *
     * @param modulePath module path entries
     * @return this operation instance
     * @since 2.1
     */
    public JavadocOperation modulePath(String... modulePath) {
        modulePath_.addAll(Arrays.asList(modulePath));
        return this;
    }

    /**
     * Provides a list of entries for the javadoc moduel path.
     * <p>
     * A copy will be created to allow this list to be independently modifiable.
     *
     * @param modulePath a list of module path entries
     * @return this operation instance
     * @since 2.1
     */
    public JavadocOperation modulePath(List<String> modulePath) {
        modulePath_.addAll(modulePath);
        return this;
    }

    /**
     * Provides files for which documentation should be generated.
     *
     * @param files source files
     * @return this operation instance
     * @since 1.5.18
     */
    public JavadocOperation sourceFiles(File... files) {
        sourceFiles_.addAll(Arrays.asList(files));
        return this;
    }

    /**
     * Provides a list of files for which documentation should be generated.
     * <p>
     * A copy will be created to allow this list to be independently modifiable.
     *
     * @param files a list of source files
     * @return this operation instance
     * @since 1.5.10
     */
    public JavadocOperation sourceFiles(List<File> files) {
        sourceFiles_.addAll(files);
        return this;
    }

    /**
     * Provides directories for which documentation should be generated.
     *
     * @param directories source directories
     * @return this operation instance
     * @since 1.5.18
     */
    public JavadocOperation sourceDirectories(File... directories) {
        sourceDirectories_.addAll(Arrays.asList(directories));
        return this;
    }

    /**
     * Provides a list of directories for which documentation should be generated.
     * <p>
     * A copy will be created to allow this list to be independently modifiable.
     *
     * @param directories a list of source directories
     * @return this operation instance
     * @since 1.5.18
     */
    public JavadocOperation sourceDirectories(List<File> directories) {
        sourceDirectories_.addAll(directories);
        return this;
    }

    /**
     * Provides a list of options to provide to the javadoc tool.
     * <p>
     * A copy will be created to allow this list to be independently modifiable.
     *
     * @param options the list of javadoc options
     * @return this operation instance
     * @since 1.5.10
     */
    public JavadocOperation javadocOptions(List<String> options) {
        javadocOptions_.addAll(options);
        return this;
    }

    /**
     * Configures the javadoc options using a lambda configurator.
     *
     * @param configurer the configurer for the javadoc options
     * @return this operation instance
     * @since 3.1.0
     */
    public JavadocOperation javadocOptions(Consumer<JavadocOptions> configurer) {
        configurer.accept(javadocOptions_);
        return this;
    }

    /**
     * Provides regex patterns that will be found to determine which files
     * will be included in the javadoc generation.
     *
     * @param included inclusion patterns
     * @return this operation instance
     * @since 1.5.18
     */
    public JavadocOperation included(String... included) {
        included_.addAll(Arrays.stream(included).map(Pattern::compile).toList());
        return this;
    }

    /**
     * Provides patterns that will be found to determine which files
     * will be included in the javadoc generation.
     *
     * @param included inclusion patterns
     * @return this operation instance
     * @since 1.5.18
     */
    public JavadocOperation included(Pattern... included) {
        included_.addAll(Arrays.asList(included));
        return this;
    }

    /**
     * Provides a list of patterns that will be found to determine which files
     * will be included in the javadoc generation.
     * <p>
     * A copy will be created to allow this list to be independently modifiable.
     *
     * @param included the list of inclusion patterns
     * @return this operation instance
     * @since 1.5.10
     */
    public JavadocOperation included(List<Pattern> included) {
        included_.addAll(included);
        return this;
    }

    /**
     * Provides regex patterns that will be found to determine which files
     * will be excluded from the javadoc generation.
     *
     * @param excluded exclusion patterns
     * @return this operation instance
     * @since 1.5.18
     */
    public JavadocOperation excluded(String... excluded) {
        excluded_.addAll(Arrays.stream(excluded).map(Pattern::compile).toList());
        return this;
    }

    /**
     * Provides patterns that will be found to determine which files
     * will be excluded from the javadoc generation.
     *
     * @param excluded exclusion patterns
     * @return this operation instance
     * @since 1.5.18
     */
    public JavadocOperation excluded(Pattern... excluded) {
        excluded_.addAll(Arrays.asList(excluded));
        return this;
    }

    /**
     * Provides a list of patterns that will be found to determine which files
     * will be excluded from the javadoc generation.
     * <p>
     * A copy will be created to allow this list to be independently modifiable.
     *
     * @param excluded the list of exclusion patterns
     * @return this operation instance
     * @since 1.5.10
     */
    public JavadocOperation excluded(List<Pattern> excluded) {
        excluded_.addAll(excluded);
        return this;
    }

    /**
     * Retrieves the build destination directory.
     *
     * @return the javadoc build destination
     * @since 1.5.10
     */
    public File buildDirectory() {
        return buildDirectory_;
    }

    /**
     * Retrieves the list of entries for the javadoc classpath.
     * <p>
     * This is a modifiable list that can be retrieved and changed.
     *
     * @return the javadoc classpath list
     * @since 1.5.10
     */
    public List<String> classpath() {
        return classpath_;
    }

    /**
     * Retrieves the list of entries for the javadoc module path.
     * <p>
     * This is a modifiable list that can be retrieved and changed.
     *
     * @return the javadoc module path list
     * @since 2.1
     */
    public List<String> modulePath() {
        return modulePath_;
    }

    /**
     * Retrieves the list of files for which documentation should be generation.
     * <p>
     * This is a modifiable list that can be retrieved and changed.
     *
     * @return the list of files documentation is generated for
     * @since 1.5.10
     */
    public List<File> sourceFiles() {
        return sourceFiles_;
    }

    /**
     * Retrieves the list of directories for which documentation should be generated.
     * <p>
     * This is a modifiable list that can be retrieved and changed.
     *
     * @return the list of source directories documentation is generated for
     * @since 1.5.18
     */
    public List<File> sourceDirectories() {
        return sourceDirectories_;
    }

    /**
     * Retrieves the list of options for the javadoc tool.
     * <p>
     * This is a modifiable list that can be retrieved and changed.
     *
     * @return the list of javadoc options
     * @since 1.5.10
     */
    public JavadocOptions javadocOptions() {
        return javadocOptions_;
    }

    /**
     * Retrieves the list of diagnostics resulting from a failed generation.
     * <p>
     * A successful generation reports its diagnostics without collecting
     * them here, since {@link #execute} fails the operation when this list
     * isn't empty, which would turn every warning into a build failure.
     *
     * @return the list of generation diagnostics
     * @since 1.5.10
     */
    public List<Diagnostic<? extends JavaFileObject>> diagnostics() {
        return diagnostics_;
    }

    /**
     * Retrieves the list of patterns that will be evaluated to determine which files
     * will be included in the javadoc generation.
     * <p>
     * This is a modifiable list that can be retrieved and changed.
     *
     * @return the javadoc inclusion patterns
     * @since 1.5.10
     */
    public List<Pattern> included() {
        return included_;
    }

    /**
     * Retrieves the list of patterns that will be evaluated to determine which files
     * will be excluded the javadoc generation.
     * <p>
     * This is a modifiable list that can be retrieved and changed.
     *
     * @return the javadoc exclusion patterns
     * @since 1.5.10
     */
    public List<Pattern> excluded() {
        return excluded_;
    }
}
