/*
 * Copyright 2001-2023 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Options for the standard java tool.
 * <p>
 * Methods that take several values leave out the ones that are {@code null},
 * and don't add the option when there are no values left. An agent is still
 * added when it has no options left.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 1.5.18
 */
public class JavaOptions extends ArrayList<String> {
    public enum Verbose {
        CLASS, MODULE, GC, JNI
    }

    /**
     * Select the "truffle" VM.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions truffle() {
        add("-truffle");
        return this;
    }

    /**
     * A list of directories, each directory is a directory of modules.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions modulePath(File... paths) {
        return modulePath(OptionValues.of(paths));
    }

    /**
     * A list of directories, each directory is a directory of modules.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions modulePath(List<File> paths) {
        return modulePathStrings(OptionValues.map(paths, File::getAbsolutePath));
    }

    /**
     * A list of directories, each directory is a directory of modules.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions modulePath(Path... paths) {
        return modulePathPaths(OptionValues.of(paths));
    }

    /**
     * A list of directories, each directory is a directory of modules.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions modulePathPaths(List<Path> paths) {
        return modulePath(OptionValues.map(paths, Path::toFile));
    }

    /**
     * A list of directories, each directory is a directory of modules.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions modulePath(String... paths) {
        return modulePathStrings(OptionValues.of(paths));
    }

    /**
     * A list of directories, each directory is a directory of modules.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions modulePathStrings(List<String> paths) {
        OptionValues.add(this, ToolOptionPaths.OPTION_MODULE_PATH, paths, File.pathSeparator);
        return this;
    }

    /**
     * List of directories, each directory is a directory of modules
     * that replace upgradeable modules in the runtime image
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions upgradeModulePath(File... paths) {
        return upgradeModulePath(OptionValues.of(paths));
    }

    /**
     * List of directories, each directory is a directory of modules
     * that replace upgradeable modules in the runtime image
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions upgradeModulePath(List<File> paths) {
        return upgradeModulePathStrings(OptionValues.map(paths, File::getAbsolutePath));
    }

    /**
     * List of directories, each directory is a directory of modules
     * that replace upgradeable modules in the runtime image
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions upgradeModulePath(Path... paths) {
        return upgradeModulePathPaths(OptionValues.of(paths));
    }

    /**
     * List of directories, each directory is a directory of modules
     * that replace upgradeable modules in the runtime image
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions upgradeModulePathPaths(List<Path> paths) {
        return upgradeModulePath(OptionValues.map(paths, Path::toFile));
    }

    /**
     * List of directories, each directory is a directory of modules
     * that replace upgradeable modules in the runtime image
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions upgradeModulePath(String... paths) {
        return upgradeModulePathStrings(OptionValues.of(paths));
    }

    /**
     * List of directories, each directory is a directory of modules
     * that replace upgradeable modules in the runtime image
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions upgradeModulePathStrings(List<String> paths) {
        OptionValues.add(this, "--upgrade-module-path", paths, File.pathSeparator);
        return this;
    }

    /**
     * Root modules to resolve in addition to the initial module.
     * The module name can also be ALL-DEFAULT, ALL-SYSTEM,
     * ALL-MODULE-PATH.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions addModules(String... modules) {
        return addModules(OptionValues.of(modules));
    }

    /**
     * Root modules to resolve in addition to the initial module.
     * The module name can also be ALL-DEFAULT, ALL-SYSTEM,
     * ALL-MODULE-PATH.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions addModules(List<String> modules) {
        OptionValues.add(this, "--add-modules", modules, ",");
        return this;
    }

    /**
     * Modules that are permitted to perform restricted native operations.
     * The module name can also be ALL-UNNAMED.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions enableNativeAccess(String... modules) {
        return enableNativeAccess(OptionValues.of(modules));
    }

    /**
     * Modules that are permitted to perform restricted native operations.
     * The module name can also be ALL-UNNAMED.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions enableNativeAccess(List<String> modules) {
        OptionValues.add(this, "--enable-native-access", modules, ",");
        return this;
    }

    /**
     * Set a system property.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions property(String key, String value) {
        add("-D" + key + "=" + value);
        return this;
    }

    /**
     * Enable verbose output for the given subsystem
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions verbose(Verbose verbose) {
        add("-verbose:" + verbose.name().toLowerCase());
        return this;
    }

    /**
     * Show module resolution output during startup.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions showModuleResolution() {
        add("--show-module-resolution");
        return this;
    }

    /**
     * Enable assertions with specified granularity, either
     * package name or class name.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions enableAssertions(String name) {
        add("-enableassertions:"+name);
        return this;
    }

    /**
     * Disable assertions with specified granularity, either
     * package name or class name.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions disableAssertions(String name) {
        add("-disableassertions:"+name);
        return this;
    }

    /**
     * Enable system assertions.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions enableSystemAssertions() {
        add("-enablesystemassertions");
        return this;
    }

    /**
     * Disable system assertions.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions disableSystemAssertions() {
        add("-disablesystemassertions");
        return this;
    }

    /**
     * Load native agent library.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions agentLib(String libName) {
        return agentLib(libName, (String)null);
    }

    /**
     * Load native agent library.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions agentLib(String libName, String options) {
        add("-agentlib:" + libName + (options == null ? "" : "=" + options));
        return this;
    }

    /**
     * Load native agent library.
     *
     * @return this list of options
     * @since 1.7.1
     */
    public JavaOptions agentLib(String libName, String... options) {
        return agentLib(libName, OptionValues.of(options));
    }

    /**
     * Load native agent library.
     *
     * @return this list of options
     * @since 1.7.1
     */
    public JavaOptions agentLib(String libName, List<String> options) {
        add("-agentlib:" + libName + agentOptions(options));
        return this;
    }

    /**
     * Load native agent library by full pathname.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions agentPath(File pathName) {
        return agentPath(pathName.getAbsolutePath(), (String)null);
    }

    /**
     * Load native agent library by full pathname.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions agentPath(File pathName, String options) {
        return agentPath(pathName.getAbsolutePath(), options);
    }

    /**
     * Load native agent library by full pathname.
     *
     * @return this list of options
     * @since 1.7.1
     */
    public JavaOptions agentPath(File pathName, String... options) {
        return agentPath(pathName.getAbsolutePath(), OptionValues.of(options));
    }

    /**
     * Load native agent library by full pathname.
     *
     * @return this list of options
     * @since 1.7.1
     */
    public JavaOptions agentPath(File pathName, List<String> options) {
        return agentPath(pathName.getAbsolutePath(), options);
    }

    /**
     * Load native agent library by full pathname.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions agentPath(Path pathName) {
        return agentPath(pathName.toFile(), (String)null);
    }

    /**
     * Load native agent library by full pathname.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions agentPath(Path pathName, String options) {
        return agentPath(pathName.toFile(), options);
    }

    /**
     * Load native agent library by full pathname.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions agentPath(Path pathName, String... options) {
        return agentPath(pathName.toFile(), OptionValues.of(options));
    }

    /**
     * Load native agent library by full pathname.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions agentPath(Path pathName, List<String> options) {
        return agentPath(pathName.toFile(), options);
    }

    /**
     * Load native agent library by full pathname.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions agentPath(String pathName) {
        return agentPath(pathName, (String)null);
    }

    /**
     * Load native agent library by full pathname.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions agentPath(String pathName, String options) {
        add("-agentpath:" + pathName + (options == null ? "" : "=" + options));
        return this;
    }

    /**
     * Load native agent library by full pathname.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions agentPath(String pathName, String... options) {
        return agentPath(pathName, OptionValues.of(options));
    }

    /**
     * Load native agent library by full pathname.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions agentPath(String pathName, List<String> options) {
        add("-agentpath:" + pathName + agentOptions(options));
        return this;
    }

    /**
     * Load Java programming language agent.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions javaAgent(File jarPath) {
        return javaAgent(jarPath.getAbsolutePath(), (String)null);
    }

    /**
     * Load Java programming language agent.
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions javaAgent(File jarPath, String options) {
        return javaAgent(jarPath.getAbsolutePath(), options);
    }

    /**
     * Load Java programming language agent.
     *
     * @return this list of options
     * @since 1.7.1
     */
    public JavaOptions javaAgent(File jarPath, String... options) {
        return javaAgent(jarPath.getAbsolutePath(), OptionValues.of(options));
    }

    /**
     * Load Java programming language agent.
     *
     * @return this list of options
     * @since 1.7.1
     */
    public JavaOptions javaAgent(File jarPath, List<String> options) {
        return javaAgent(jarPath.getAbsolutePath(), options);
    }

    /**
     * Load Java programming language agent.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions javaAgent(Path jarPath) {
        return javaAgent(jarPath.toFile(), (String)null);
    }

    /**
     * Load Java programming language agent.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions javaAgent(Path jarPath, String options) {
        return javaAgent(jarPath.toFile(), options);
    }

    /**
     * Load Java programming language agent.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions javaAgent(Path jarPath, String... options) {
        return javaAgent(jarPath.toFile(), OptionValues.of(options));
    }

    /**
     * Load Java programming language agent.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions javaAgent(Path jarPath, List<String> options) {
        return javaAgent(jarPath.toFile(), options);
    }

    /**
     * Load Java programming language agent.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions javaAgent(String jarPath) {
        return javaAgent(jarPath, (String)null);
    }

    /**
     * Load Java programming language agent.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions javaAgent(String jarPath, String options) {
        add("-javaagent:" + jarPath + (options == null ? "" : "=" + options));
        return this;
    }

    /**
     * Load Java programming language agent.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions javaAgent(String jarPath, String... options) {
        return javaAgent(jarPath, OptionValues.of(options));
    }

    /**
     * Load Java programming language agent.
     *
     * @return this list of options
     * @since 2.1
     */
    public JavaOptions javaAgent(String jarPath, List<String> options) {
        add("-javaagent:" + jarPath + agentOptions(options));
        return this;
    }

    /**
     * Allow classes to depend on preview features of this release
     *
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions enablePreview() {
        add("--enable-preview");
        return this;
    }

    /**
     * Set the initial Java heap size in megabytes.
     *
     * @param megabytes the size
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions initialHeapSize(int megabytes) {
        add("-Xms" + megabytes + "m");
        return this;
    }

    /**
     * Set the maximum Java heap size in megabytes.
     *
     * @param megabytes the size
     * @return this list of options
     * @since 1.5.18
     */
    public JavaOptions maximumHeapSize(int megabytes) {
        add("-Xmx" + megabytes + "m");
        return this;
    }

    private static String agentOptions(List<String> options) {
        var joined = OptionValues.join(options, ",");
        return joined.isEmpty() ? "" : "=" + joined;
    }
}