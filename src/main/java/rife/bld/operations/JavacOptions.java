/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import rife.tools.Convert;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;

import static rife.bld.operations.ToolOptionPaths.OPTION_MODULE_PATH;

/**
 * Options for the standard javac tool.
 * <p>
 * Methods that take several values leave out the ones that are {@code null},
 * and don't add the option when there are no values left.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 1.5.18
 */
@SuppressWarnings("UnusedReturnValue")
public class JavacOptions extends ArrayList<String> {
    public enum DebuggingInfo {
        ALL, NONE, LINES, VAR, SOURCE
    }

    public enum Implicit {
        NONE, CLASS
    }

    public enum Processing {
        FULL, NONE, ONLY
    }

    public enum XLintKey {
        ALL,
        AUXILIARYCLASS,
        CAST,
        CLASSFILE,
        DANGLING_DOC_COMMENTS,
        DEP_ANN,
        DEPRECATION,
        DIVZERO,
        EMPTY,
        EXPORTS,
        FALLTHROUGH,
        FINALLY,
        IDENTITY,
        INCUBATING,
        LOSSY_CONVERSIONS,
        MISSING_EXPLICIT_CTOR,
        MODULE,
        NONE,
        OPENS,
        OPTIONS,
        OUTPUT_FILE_CLASH,
        OVERLOADS,
        OVERRIDES,
        PATH,
        PREVIEW,
        PROCESSING,
        RAWTYPES,
        REMOVAL,
        REQUIRES_AUTOMATIC,
        REQUIRES_TRANSITIVE_AUTOMATIC,
        RESTRICTED,
        SERIAL,
        STATIC,
        STRICTFP,
        SYNCHRONIZATION,
        TEXT_BLOCKS,
        THIS_ESCAPE,
        TRY,
        UNCHECKED,
        VARARGS
    }

    /**
     * Helper method to add an option for each {@code name=value}, a value
     * without a name is added to the one before it
     */
    private JavacOptions addRepeatedOption(String option, Collection<String> values) {
        var assignments = new ArrayList<String>();
        for (var value : OptionValues.of(values)) {
            if (value.isEmpty()) {
                continue;
            }
            if (assignments.isEmpty() || value.contains("=")) {
                assignments.add(value);
            } else {
                var last = assignments.size() - 1;
                assignments.set(last, assignments.get(last) + "," + value);
            }
        }
        for (var assignment : assignments) {
            add(option);
            add(assignment);
        }
        return this;
    }

    /**
     * Option to pass to annotation processors
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions annotationOption(String key, String value) {
        add("-A" + key + "=" + value);
        return this;
    }

    /**
     * Specifies a package to be considered as exported from its defining
     * module to additional modules or to all unnamed modules when the value
     * of other-module is ALL-UNNAMED
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions addExports(String... modules) {
        return addExports(OptionValues.of(modules));
    }

    /**
     * Specifies a package to be considered as exported from its defining
     * module to additional modules or to all unnamed modules when the value
     * of other-module is ALL-UNNAMED
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions addExports(Collection<String> modules) {
        return addRepeatedOption("--add-exports", modules);
    }

    /**
     * Specifies additional modules to be considered as required by a given module
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions addReads(String... modules) {
        return addReads(OptionValues.of(modules));
    }

    /**
     * Specifies additional modules to be considered as required by a given module
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions addReads(Collection<String> modules) {
        return addRepeatedOption("--add-reads", modules);
    }

    /**
     * Root modules to resolve in addition to the initial modules,
     * or all modules on the module path if a module is ALL-MODULE-PATH
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions addModules(String... modules) {
        return addModules(OptionValues.of(modules));
    }

    /**
     * Root modules to resolve in addition to the initial modules,
     * or all modules on the module path if a module is ALL-MODULE-PATH
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions addModules(Collection<String> modules) {
        OptionValues.add(this, "--add-modules", modules, ",");
        return this;
    }

    /**
     * Specify character encoding used by source files
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions encoding(String name) {
        add("-encoding");
        add(name);
        return this;
    }

    /**
     * Fallback target module for files created by annotation processors,
     * if none specified or inferred
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions defaultModuleForCreatedFiles(String module) {
        add("--default-module-for-created-files");
        add(module);
        return this;
    }

    /**
     * Output source locations where deprecated APIs are used
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions deprecation() {
        add("-deprecation");
        return this;
    }

    /**
     * Enable preview language features. To be used in conjunction with {@link #release}
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions enablePreview() {
        add("--enable-preview");
        return this;
    }

    /**
     * Override location of endorsed standards path
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions endorsedDirs(File... dirs) {
        return endorsedDirs(OptionValues.of(dirs));
    }

    /**
     * Override location of endorsed standards path
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions endorsedDirs(Collection<File> dirs) {
        return endorsedDirsStrings(OptionValues.map(dirs, File::getAbsolutePath));
    }

    /**
     * Override location of endorsed standards path
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions endorsedDirs(Path... dirs) {
        return endorsedDirsPaths(OptionValues.of(dirs));
    }

    /**
     * Override location of endorsed standards path
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions endorsedDirsPaths(Collection<Path> dirs) {
        return endorsedDirs(OptionValues.map(dirs, Path::toFile));
    }

    /**
     * Override location of endorsed standards path
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions endorsedDirs(String... dirs) {
        return endorsedDirsStrings(OptionValues.of(dirs));
    }

    /**
     * Override location of endorsed standards path
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions endorsedDirsStrings(Collection<String> dirs) {
        OptionValues.add(this, "-endorseddirs", dirs, File.pathSeparator);
        return this;
    }

    /**
     * Override location of installed extensions
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions extDirs(File... dirs) {
        return extDirs(OptionValues.of(dirs));
    }

    /**
     * Override location of installed extensions
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions extDirs(Collection<File> dirs) {
        return extDirsStrings(OptionValues.map(dirs, File::getAbsolutePath));
    }

    /**
     * Override location of installed extensions
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions extDirs(Path... dirs) {
        return extDirsPaths(OptionValues.of(dirs));
    }

    /**
     * Override location of installed extensions
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions extDirsPaths(Collection<Path> dirs) {
        return extDirs(OptionValues.map(dirs, Path::toFile));
    }

    /**
     * Override location of installed extensions
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions extDirs(String... dirs) {
        return extDirsStrings(OptionValues.of(dirs));
    }

    /**
     * Override location of installed extensions
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions extDirsStrings(Collection<String> dirs) {
        OptionValues.add(this, "-extdirs", dirs, File.pathSeparator);
        return this;
    }

    /**
     * Indicates whether the Java SE release was set
     *
     * @return {@code true} if the release was set; or
     * {@code false} otherwise
     * @since 1.5.18
     */
    public boolean containsRelease() {
        return contains("--release");
    }

    /**
     * Overrides or augments a module with classes and resources in JAR files or directories
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions patchModule(String module) {
        add("--patch-module");
        add(module);
        return this;
    }

    /**
     * Compile for the specified Java SE release
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions release(int version) {
        add("--release");
        add(Convert.toString(version));
        return this;
    }

    /**
     * Provide source compatibility with the specified Java SE release
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions source(int version) {
        add("--source");
        add(Convert.toString(version));
        return this;
    }

    /**
     * Generate class files suitable for the specified Java SE release
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions target(int version) {
        add("--target");
        add(Convert.toString(version));
        return this;
    }

    /**
     * Generate debugging info
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions debuggingInfo(DebuggingInfo option) {
        if (option.equals(DebuggingInfo.ALL)) {
            add("-g");
        } else {
            add("-g:" + option.name().toLowerCase());
        }
        return this;
    }

    /**
     * Specify where to place generated native header files
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions nativeHeaders(File path) {
        return nativeHeaders(path.getAbsolutePath());
    }

    /**
     * Specify where to place generated native header files
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions nativeHeaders(Path path) {
        return nativeHeaders(path.toFile());
    }

    /**
     * Specify where to place generated native header files
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions nativeHeaders(String path) {
        add("-h");
        add(path);
        return this;
    }

    /**
     * Specify whether or not to generate class files for implicitly referenced files
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions implicit(Implicit option) {
        add("-implicit:" + option.name().toLowerCase());
        return this;
    }

    /**
     * Limit the universe of observable modules
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions limitModules(String... modules) {
        return limitModules(OptionValues.of(modules));
    }

    /**
     * Limit the universe of observable modules
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions limitModules(Collection<String> modules) {
        OptionValues.add(this, "--limit-modules", modules, ",");
        return this;
    }

    /**
     * Compile only the specified module(s), check timestamps
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions module(String... modules) {
        return module(OptionValues.of(modules));
    }

    /**
     * Compile only the specified module(s), check timestamps
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions module(Collection<String> modules) {
        OptionValues.add(this, "--module", modules, ",");
        return this;
    }

    /**
     * /**
     * Specify where to find application modules
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions modulePath(File... paths) {
        return modulePath(OptionValues.of(paths));
    }

    /**
     * Specify where to find application modules
     *
     * @return this list of options
     * @since 1.6.2
     */
    public JavacOptions modulePath(Collection<File> paths) {
        return modulePathStrings(OptionValues.map(paths, File::getAbsolutePath));
    }

    /**
     * Specify where to find application modules
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions modulePath(Path... paths) {
        return modulePathPaths(OptionValues.of(paths));
    }

    /**
     * Specify where to find application modules
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions modulePathPaths(Collection<Path> paths) {
        return modulePathStrings(OptionValues.map(paths, Path::toString));
    }

    /**
     * Specify where to find application modules
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions modulePath(String... paths) {
        return modulePathStrings(OptionValues.of(paths));
    }

    /**
     * Specify where to find application modules
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions modulePathStrings(Collection<String> paths) {
        OptionValues.add(this, OPTION_MODULE_PATH, paths, File.pathSeparator);
        return this;
    }

    /**
     * Specify where to find input source files for multiple modules
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions moduleSourcePathStrings(Collection<String> paths) {
        OptionValues.add(this, "--module-source-path", paths, File.pathSeparator);
        return this;
    }

    /**
     * Specify where to find input source files for multiple modules
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions moduleSourcePathPaths(Collection<Path> paths) {
        return moduleSourcePathStrings(OptionValues.map(paths, Path::toString));
    }

    /**
     * Specify where to find input source files for multiple modules
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions moduleSourcePath(Collection<File> paths) {
        return moduleSourcePathStrings(OptionValues.map(paths, File::getPath));
    }

    /**
     * Specify where to find input source files for multiple modules
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions moduleSourcePath(File... paths) {
        return moduleSourcePath(OptionValues.of(paths));
    }

    /**
     * Specify where to find input source files for multiple modules
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions moduleSourcePath(String... paths) {
        return moduleSourcePathStrings(OptionValues.of(paths));
    }

    /**
     * Specify where to find input source files for multiple modules
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions moduleSourcePath(Path... paths) {
        return moduleSourcePathPaths(OptionValues.of(paths));
    }

    /**
     * Specify version of modules that are being compiled
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions moduleVersion(String version) {
        add("--module-version");
        add(version);
        return this;
    }

    /**
     * Generate no warnings
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions noWarn() {
        add("-nowarn");
        return this;
    }

    /**
     * Generate metadata for reflection on method parameters
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions parameters() {
        add("-parameters");
        return this;
    }

    /**
     * Control whether annotation processing and/or compilation is done
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions process(Processing option) {
        add("-proc:" + option.name().toLowerCase());
        return this;
    }

    /**
     * Names of the annotation processors to run; bypasses default discovery process
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions processors(String... classnames) {
        return processors(OptionValues.of(classnames));
    }

    /**
     * Names of the annotation processors to run; bypasses default discovery process
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions processors(Collection<String> classnames) {
        OptionValues.add(this, "-processor", classnames, ",");
        return this;
    }

    /**
     * Specify a module path where to find annotation processors
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions processorModulePath(File... paths) {
        return processorModulePath(OptionValues.of(paths));
    }

    /**
     * Specify a module path where to find annotation processors
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions processorModulePath(Path... paths) {
        return processorModulePathPaths(OptionValues.of(paths));
    }

    /**
     * Specify a module path where to find annotation processors
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions processorModulePath(String... paths) {
        return processorModulePathStrings(OptionValues.of(paths));
    }

    /**
     * Specify a module path where to find annotation processors
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions processorModulePathPaths(Collection<Path> paths) {
        return processorModulePathStrings(OptionValues.map(paths, Path::toString));
    }

    /**
     * Specify a module path where to find annotation processors
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions processorModulePathStrings(Collection<String> paths) {
        OptionValues.add(this, "--processor-module-path", paths, File.pathSeparator);
        return this;
    }

    /**
     * Specify a module path where to find annotation processors
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions processorModulePath(Collection<File> paths) {
        return processorModulePathStrings(OptionValues.map(paths, File::getAbsolutePath));
    }

    /**
     * Specify where to find annotation processors
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions processorPath(String... paths) {
        return processorPathStrings(OptionValues.of(paths));
    }

    /**
     * Specify where to find annotation processors
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions processorPath(File... paths) {
        return processorPath(OptionValues.of(paths));
    }

    /**
     * Specify where to find annotation processors
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions processorPath(Path... paths) {
        return processorPathPaths(OptionValues.of(paths));
    }

    /**
     * Specify where to find annotation processors
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions processorPathStrings(Collection<String> paths) {
        OptionValues.add(this, "--processor-path", paths, File.pathSeparator);
        return this;
    }

    /**
     * Specify where to find annotation processors
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions processorPath(Collection<File> paths) {
        return processorPathStrings(OptionValues.map(paths, File::getAbsolutePath));
    }

    /**
     * Specify where to find annotation processors
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions processorPathPaths(Collection<Path> paths) {
        return processorPathStrings(OptionValues.map(paths, Path::toString));
    }

    /**
     * Check that the API used is available in the specified profile
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions profile(String profile) {
        add("-profile");
        add(profile);
        return this;
    }

    /**
     * Specify the directory used to place the generated source files.
     *
     * @param path the source output directory path
     * @return the list of options
     * @since 2.1.1
     */
    public JavacOptions sourceOutput(String path) {
        add("-s");
        add(path);
        return this;
    }

    /**
     * Specify the directory used to place the generated source files.
     *
     * @param path the source output directory path
     * @return the list of options
     * @since 2.1.1
     */
    public JavacOptions sourceOutput(File path) {
        return sourceOutput(path.getAbsolutePath());
    }

    /**
     * Specify the directory used to place the generated source files.
     *
     * @param path the source output directory path
     * @return the list of options
     * @since 2.1.1
     */
    public JavacOptions sourceOutput(Path path) {
        return sourceOutput(path.toFile());
    }

    /**
     * Override location of system modules. Option is &lt;jdk&gt; or none.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions system(String option) {
        add("--system");
        add(option);
        return this;
    }

    /**
     * Override location of upgradeable modules
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions upgradeModulePath(File... paths) {
        return upgradeModulePath(OptionValues.of(paths));
    }

    /**
     * Override location of upgradeable modules
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions upgradeModulePath(Path... paths) {
        return upgradeModulePathPaths(OptionValues.of(paths));
    }

    /**
     * Override location of upgradeable modules
     *
     * @return this list of options
     * @since 2.1
     */
    public JavacOptions upgradeModulePath(String... paths) {
        return upgradeModulePathStrings(OptionValues.of(paths));
    }

    /**
     * Override location of upgradeable modules
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions upgradeModulePathStrings(Collection<String> paths) {
        OptionValues.add(this, "--upgrade-module-path", paths, File.pathSeparator);
        return this;
    }

    /**
     * Override location of upgradeable modules
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions upgradeModulePath(Collection<File> paths) {
        return upgradeModulePathStrings(OptionValues.map(paths, File::getAbsolutePath));
    }

    /**
     * Override location of upgradeable modules
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions upgradeModulePathPaths(Collection<Path> paths) {
        return upgradeModulePathStrings(OptionValues.map(paths, Path::toString));
    }

    /**
     * Terminate compilation if warnings occur
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavacOptions warningError() {
        add("-Werror");
        return this;
    }

    /**
     * Enable recommended warning categories
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions xLint() {
        add("-Xlint");
        return this;
    }

    /**
     * Warning categories to enable
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions xLint(XLintKey... keys) {
        return xLint(OptionValues.of(keys));
    }

    /**
     * Warning categories to enable
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions xLint(Collection<XLintKey> keys) {
        return addXLintOption(keys, "");
    }

    /**
     * Warning categories to disable
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions xLintDisable(XLintKey... keys) {
        return xLintDisable(OptionValues.of(keys));
    }

    /**
     * Warning categories to disable
     *
     * @return this list of options
     * @since 3.0.0
     */
    public JavacOptions xLintDisable(Collection<XLintKey> keys) {
        return addXLintOption(keys, "-");
    }

    private JavacOptions addXLintOption(Collection<XLintKey> keys, String prefix) {
        var names = OptionValues.map(keys, key -> prefix + key.name().replace('_', '-').toLowerCase());
        if (!names.isEmpty()) {
            add("-Xlint:" + String.join(",", names));
        }
        return this;
    }
}