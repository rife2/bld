/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Collects the class path and the module path that the options of a tool set
 * into a single option.
 * <p>
 * The java launcher, javac and javadoc all take the last of the options that
 * set the same path, so passing a configured path and the one that an
 * operation provides as two options loses whichever of them comes first.
 * Collecting them puts both on a single option, in the order in which they
 * occur.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 3.1.0
 */
// this class is listed in Wrapper.createWrapperJar, so it can only use the
// JDK. Anything else it imports is absent from the wrapper jar and makes the
// wrapper fail with a NoClassDefFoundError while it builds, which no test
// catches
public final class ToolOptionPaths {
    /**
     * The option that passes a collected class path to a tool.
     *
     * @since 3.1.0
     */
    public static final String OPTION_CP = "-cp";

    /**
     * The option that passes a collected module path to a tool.
     *
     * @since 3.1.0
     */
    public static final String OPTION_P = "-p";

    /**
     * The long option that sets a module path.
     *
     * @since 3.1.0
     */
    public static final String OPTION_MODULE_PATH = "--module-path";

    static final List<String> CLASS_PATH_OPTIONS = List.of(OPTION_CP, "-classpath", "--class-path");
    static final List<String> MODULE_PATH_OPTIONS = List.of(OPTION_P, OPTION_MODULE_PATH);

    private ToolOptionPaths() {
    }

    /**
     * Collects the class path that the options set into the provided class
     * path, taking the options that set it out of the list.
     *
     * @param options   the options to collect the class path out of, which
     *                  loses the ones that set it
     * @param classPath the class path to collect into, which stays as it is
     * @return the collected class path, empty when there is none
     * @since 3.1.0
     */
    public static String collectClassPath(List<String> options, List<String> classPath) {
        return collect(options, classPath, CLASS_PATH_OPTIONS);
    }

    /**
     * Collects the module path that the options set into the provided module
     * path, taking the options that set it out of the list.
     *
     * @param options    the options to collect the module path out of, which
     *                   loses the ones that set it
     * @param modulePath the module path to collect into, which stays as it is
     * @return the collected module path, empty when there is none
     * @since 3.1.0
     */
    public static String collectModulePath(List<String> options, List<String> modulePath) {
        return collect(options, modulePath, MODULE_PATH_OPTIONS);
    }

    private static String collect(List<String> options, List<String> path, List<String> pathOptions) {
        var collected = new ArrayList<String>();
        for (var entry : path) {
            if (entry != null && !entry.isEmpty()) {
                collected.add(entry);
            }
        }

        var index = 0;
        while (index < options.size()) {
            var removed = removePath(options, index, pathOptions);
            if (removed == null) {
                index++;
            } else if (!removed.isEmpty()) {
                collected.add(removed);
            }
        }

        return String.join(File.pathSeparator, collected);
    }

    // a tool reads its options from the first to the last, so every spelling
    // is looked for at each option rather than one spelling at a time, which
    // would collect the paths in another order than they occur. Only the long
    // options carry their path behind an equals sign. An option that a tool
    // doesn't take, or one without a path behind it, is left in place rather
    // than dropped, so that the tool decides what to do with it, and one that
    // sets an empty path is taken out and adds nothing
    private static String removePath(List<String> options, int index, List<String> pathOptions) {
        var current = options.get(index);
        if (current == null) {
            return null;
        }

        for (var option : pathOptions) {
            if (option.equals(current)) {
                if (index + 1 >= options.size()) {
                    return null;
                }
                options.remove(index);
                var path = options.remove(index);
                return path == null ? "" : path;
            }

            if (option.startsWith("--") && current.startsWith(option + "=")) {
                options.remove(index);
                return current.substring(option.length() + 1);
            }
        }

        return null;
    }
}
