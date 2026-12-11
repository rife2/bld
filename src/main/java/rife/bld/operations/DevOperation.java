/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import rife.bld.BaseProject;
import rife.bld.operations.exceptions.ExitStatusException;
import rife.tools.FileUtils;
import rife.tools.exceptions.FileUtilsErrorException;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.jar.JarFile;

/**
 * Runs a RIFE2 web application through its reloader and recompiles the main
 * sources whenever they change, so that the application restarts and the
 * browser reloads while developing.
 * <p>
 * A class path or module path among the java options is added to the one that
 * this operation starts the application with, instead of replacing it.
 * <p>
 * The precompiled templates are removed before every compilation. A
 * precompiled template is only compiled again when the file it was made from
 * is newer, so one that was made in another copy or location of the project
 * hides every edit to that template. The jar, uberjar and war commands
 * precompile them again, a custom packaging command has to do that itself.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 3.1.0
 */
public class DevOperation extends AbstractProcessOperation<DevOperation> {
    public static final String ARGS_OPTION = RunOperation.ARGS_OPTION;
    public static final String DEBUG_OPTION = "--debug";
    public static final String RELOADER_CLASS = "rife.engine.Reloader";
    public static final String RELOAD_DEBUG_PROPERTY = "rife.reload.debug";
    public static final String RELOAD_TRIGGER_PROPERTY = "rife.reload.trigger";

    static final String TRIGGER_FILE_NAME = "reload-trigger";

    private static final String RELOADER_RESOURCE = RELOADER_CLASS.replace('.', '/') + ".class";
    private static final long POLL_INTERVAL_MS = 500;
    // longer than the reloader takes to end its application
    private static final long STOP_TIMEOUT_MS = 15000;

    record SourceStamp(long modified, long length) {
    }

    protected final List<String> runOptions_ = new ArrayList<>();
    protected final List<File> sourceDirectories_ = new ArrayList<>();
    protected Supplier<CompileOperation> compileOperation_ = null;
    protected String debugPort_ = null;
    protected File triggerFile_ = null;
    protected File templatesDirectory_ = null;

    /**
     * Part of the {@link #execute} operation, constructs the command list
     * to use for building the process.
     *
     * @since 3.1.0
     */
    protected List<String> executeConstructProcessCommandList() {
        var args = new ArrayList<String>();
        args.add(javaTool());
        var java_options = new ArrayList<>(javaOptions());
        var class_path = ToolOptionPaths.collectClassPath(java_options, classpath());
        var module_path = ToolOptionPaths.collectModulePath(java_options, modulePath());
        args.addAll(java_options);

        if (!class_path.isEmpty()) {
            args.add(ToolOptionPaths.OPTION_CP);
            args.add(class_path);
        }

        if (!module_path.isEmpty()) {
            args.add(ToolOptionPaths.OPTION_P);
            args.add(module_path);
        }

        // these come after the java options, so that they win over a
        // property of the same name that those options set
        if (debugPort_ != null) {
            args.add("-D" + RELOAD_DEBUG_PROPERTY + (debugPort_.isEmpty() ? "" : "=" + debugPort_));
        }

        if (usesTriggerFile()) {
            args.add("-D" + RELOAD_TRIGGER_PROPERTY + "=" + triggerFile_.getAbsolutePath());
        }

        args.add(RELOADER_CLASS);
        args.add(mainClass());
        args.addAll(runOptions());

        return args;
    }

    /**
     * Performs the dev operation.
     *
     * @throws InterruptedException    when the operation was interrupted
     * @throws IOException             when an exception occurred during the execution of the process
     * @throws FileUtilsErrorException when an exception occurred during the retrieval of the operation output
     * @throws ExitStatusException     when the sources don't compile at the start, the reloader can't
     *                                 be found or the application exited with a failure
     * @since 3.1.0
     */
    @Override
    public void execute()
    throws IOException, FileUtilsErrorException, InterruptedException, ExitStatusException {
        if (mainClass() == null || mainClass().isEmpty()) {
            if (!silent()) {
                System.err.println("No main class specified.");
            }
            throw new ExitStatusException(ExitStatusException.EXIT_FAILURE);
        }

        if (!reloaderAvailable()) {
            if (!silent()) {
                System.err.println("The dev command needs the reloader of RIFE2 1.11.0 or later, which isn't on the classpath.");
            }
            throw new ExitStatusException(ExitStatusException.EXIT_FAILURE);
        }

        // sources that change during the first compilation are compiled again
        var sources = snapshot();
        compile(true);

        successful_ = true;
        outputProcessorThread_ = null;
        errorProcessorThread_ = null;
        process_ = executeStartProcess();

        var process = process_;
        var hook = new Thread(() -> stop(process));
        Runtime.getRuntime().addShutdownHook(hook);
        try {
            var changed = false;
            while (process.isAlive()) {
                Thread.sleep(POLL_INTERVAL_MS);

                var current = snapshot();
                if (!current.equals(sources)) {
                    // an editor saves several files in a row, compile once they're done
                    sources = current;
                    changed = true;
                } else if (changed) {
                    changed = false;
                    compile(false);
                }
            }

            if (outputProcessorThread_ != null) {
                outputProcessorThread_.join();
            }
            if (errorProcessorThread_ != null) {
                errorProcessorThread_.join();
            }

            ExitStatusException.throwOnFailure(successful_ ? process.exitValue() : ExitStatusException.EXIT_FAILURE);
        } finally {
            try {
                Runtime.getRuntime().removeShutdownHook(hook);
            } catch (IllegalStateException ignore) {
                // the JVM is already shutting down
            }
            stop(process);
        }
    }

    // the errors of a failed compilation are already printed
    void compile(boolean required)
    throws IOException, ExitStatusException {
        // ahead of the return below, so that a project that compiles its
        // sources another way has its precompiled templates removed too
        cleanPrecompiledTemplates();

        if (null == compileOperation_) {
            return;
        }

        try {
            compileOperation_.get().execute();
            if (usesTriggerFile()) {
                touchTriggerFile();
            }
        } catch (ExitStatusException e) {
            if (required) {
                throw e;
            }
            if (!silent()) {
                System.err.println("The compilation failed, the application isn't restarted until the sources compile again.");
            }
        }
    }

    // a precompiled template class records the file it was made from and is
    // only compiled again when that file is newer, so one made in another copy
    // or location of the project hides every edit here: the file it records is
    // another one or is gone, and nothing done here is newer than what it
    // recorded. Every type that is there is removed rather than the ones this
    // build precompiles, since a copied directory brings the types of the
    // project it came from, and a type can be dropped from the build file
    // while its classes stay
    void cleanPrecompiledTemplates() {
        if (templatesDirectory_ == null) {
            return;
        }

        var types = new File(new File(templatesDirectory_, "rife"), "template").listFiles(File::isDirectory);
        if (types == null) {
            return;
        }

        for (var type : types) {
            try {
                FileUtils.deleteDirectory(type);
            } catch (FileUtilsErrorException ignore) {
                // the folder was listed a moment ago
            }

            // a removal reports nothing at all, and a folder that can't be
            // written to keeps the classes that hide the edits
            if (type.exists()) {
                if (!silent()) {
                    System.err.println("Couldn't remove the precompiled templates in '" + type.getAbsolutePath() + "'.");
                }
            } else if (verbose()) {
                System.out.println("Removed the precompiled templates in '" + type.getAbsolutePath() + "'");
            }
        }
    }

    // without a compilation nothing ever touches the trigger file, and the
    // reloader has to keep watching the class files to notice any change
    boolean usesTriggerFile() {
        return triggerFile_ != null && compileOperation_ != null;
    }

    // a clean removes the trigger file while the application runs, so it's
    // created again rather than only touched
    void touchTriggerFile()
    throws IOException {
        var directory = triggerFile_.getParentFile();
        if (directory != null) {
            directory.mkdirs();
        }
        if (!triggerFile_.createNewFile() && !triggerFile_.setLastModified(System.currentTimeMillis())) {
            throw new IOException("Couldn't touch the reload trigger file '" + triggerFile_.getAbsolutePath() + "'.");
        }
    }

    // the reloader ends its application when it's asked to stop, except on
    // Windows where it's killed outright, so the application is found first,
    // and found again before a forced kill since a restart replaces it
    private static void stop(Process process) {
        stop(process, STOP_TIMEOUT_MS);
    }

    static void stop(Process process, long timeoutMs) {
        var descendants = new HashSet<>(process.descendants().toList());
        process.destroy();
        try {
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                descendants.addAll(process.descendants().toList());
                process.destroyForcibly().waitFor();
            }
        } catch (InterruptedException e) {
            // the reloader outlives the interrupt otherwise, and so does the
            // application it restarted since it was found
            descendants.addAll(process.descendants().toList());
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
        descendants.forEach(ProcessHandle::destroyForcibly);
    }

    private Map<String, SourceStamp> snapshot() {
        var result = new HashMap<String, SourceStamp>();
        for (var directory : sourceDirectories_) {
            if (!directory.isDirectory()) {
                continue;
            }
            for (var file : FileUtils.getJavaFileList(directory)) {
                result.put(file.getAbsolutePath(), new SourceStamp(file.lastModified(), file.length()));
            }
        }
        return result;
    }

    // the reloader is launched as a classpath main class, so one that is only
    // on the module path can't be found at all. The class path is the one that
    // the java options add to, the same as the application is launched with
    boolean reloaderAvailable() {
        var class_path = ToolOptionPaths.collectClassPath(new ArrayList<>(javaOptions()), classpath());
        return reloaderAvailable(Arrays.asList(class_path.split(File.pathSeparator)));
    }

    static boolean reloaderAvailable(List<String> paths) {
        for (var entry : paths) {
            var file = new File(entry);
            if (file.isDirectory()) {
                if (new File(file, RELOADER_RESOURCE).exists()) {
                    return true;
                }
            } else if (file.isFile()) {
                try (var jar = new JarFile(file)) {
                    if (jar.getEntry(RELOADER_RESOURCE) != null) {
                        return true;
                    }
                } catch (IOException ignore) {
                    // not an archive
                }
            }
        }
        return false;
    }

    /**
     * Configures a dev operation from a {@link BaseProject}.
     * <p>
     * A compile operation, a trigger file and a templates directory that were
     * already provided are kept, so that a build file can configure them
     * before the command runs.
     *
     * @param project the project to configure the dev operation from
     * @since 3.1.0
     */
    public DevOperation fromProject(BaseProject project) {
        var operation = verbose(project.verbose())
            .workDirectory(project.workDirectory())
            .javaTool(project.javaTool())
            .classpath(project.runClasspath())
            .modulePath(project.runModulePath())
            .mainClass(project.mainClass())
            .sourceDirectories(List.of(project.srcMainJavaDirectory()));
        if (triggerFile_ == null) {
            operation.triggerFile(new File(project.buildDirectory(), TRIGGER_FILE_NAME));
        }
        if (templatesDirectory_ == null) {
            operation.templatesDirectory(project.buildTemplatesDirectory());
        }
        if (compileOperation_ == null) {
            operation.compileOperation(() -> new CompileOperation() {
                // the project enumerated its sources before this command started,
                // so a source that was deleted since is still on that list and
                // javac fails on a file that isn't there
                protected void executeBuildMainSources()
                throws IOException {
                    mainSourceFiles().removeIf(file -> {
                        if (file.isFile()) {
                            return false;
                        }
                        if (verbose()) {
                            System.out.println("Skipped main source file '" + file.getAbsolutePath() + "' that isn't there");
                        }
                        return true;
                    });
                    super.executeBuildMainSources();
                }

                // the tests don't run while developing, only the main sources matter
                protected void executeBuildTestSources() {
                }
            }.fromOperation(project.compileOperation()).fromProject(project).silent(silent()));
        }
        if (project.usesRife2Agent()) {
            operation.javaOptions().javaAgent(project.getRife2AgentFile());
        }

        // parse the leading dev arguments if any
        var args = project.arguments();
        var parsed_options = new ArrayList<String>();
        while (!args.isEmpty()) {
            var arg = args.get(0);
            if (arg.equals(DEBUG_OPTION)) {
                args.remove(0);
                debugPort("");
            } else if (arg.startsWith(DEBUG_OPTION + "=")) {
                args.remove(0);
                debugPort(arg.substring(DEBUG_OPTION.length() + 1));
            } else if (arg.startsWith(ARGS_OPTION)) {
                args.remove(0);
                var runArgs = arg.substring(ARGS_OPTION.length());
                if (!runArgs.isBlank()) {
                    parsed_options.addAll(Arrays.asList(runArgs.split(" ")));
                }
            } else {
                break;
            }
        }
        // the arguments from the command line come before the ones the build
        // file provides, in the order they were given
        runOptions_.addAll(0, parsed_options);

        return operation;
    }

    /**
     * Provides options for the application that's being run.
     *
     * @param options run options
     * @return this operation instance
     * @since 3.1.0
     */
    public DevOperation runOptions(String... options) {
        runOptions_.addAll(List.of(options));
        return this;
    }

    /**
     * Provides options for the application that's being run.
     * <p>
     * A copy will be created to allow this list to be independently modifiable.
     *
     * @param options run options
     * @return this operation instance
     * @since 3.1.0
     */
    public DevOperation runOptions(List<String> options) {
        runOptions_.addAll(options);
        return this;
    }

    /**
     * Retrieves the options for the application that's being run.
     *
     * @return the run options
     * @since 3.1.0
     */
    public List<String> runOptions() {
        return runOptions_;
    }

    /**
     * Provides the source directories that are watched for changes.
     * <p>
     * A copy will be created to allow this list to be independently modifiable.
     *
     * @param directories the source directories to watch
     * @return this operation instance
     * @since 3.1.0
     */
    public DevOperation sourceDirectories(List<File> directories) {
        sourceDirectories_.addAll(directories);
        return this;
    }

    /**
     * Retrieves the source directories that are watched for changes.
     *
     * @return the watched source directories
     * @since 3.1.0
     */
    public List<File> sourceDirectories() {
        return sourceDirectories_;
    }

    /**
     * Provides the compile operation that's created for each compilation of
     * the changed sources.
     *
     * @param operation the supplier of compile operations; {@code null}
     *                  leaves it unprovided, and {@link #fromProject} then
     *                  provides the default
     * @return this operation instance
     * @since 3.1.0
     */
    public DevOperation compileOperation(Supplier<CompileOperation> operation) {
        compileOperation_ = operation;
        return this;
    }

    /**
     * Retrieves the supplier of the compile operations.
     *
     * @return the supplier of compile operations; or
     * {@code null} if the sources aren't compiled
     * @since 3.1.0
     */
    public Supplier<CompileOperation> compileOperation() {
        return compileOperation_;
    }

    /**
     * Provides the file that is touched after every successful compilation,
     * so that the reloader restarts the application when the compilation
     * finished instead of while its classes are still being written.
     * <p>
     * The file is created when it doesn't exist yet and its contents are
     * never changed, only its modification time.
     *
     * @param file the trigger file; {@code null} leaves it unprovided, and
     *             {@link #fromProject} then provides the default
     * @return this operation instance
     * @since 3.1.0
     */
    public DevOperation triggerFile(File file) {
        triggerFile_ = file;
        return this;
    }

    /**
     * Retrieves the file that is touched after every successful compilation.
     * <p>
     * The reloader is only told about it when the sources are compiled too,
     * and watches the class files otherwise.
     *
     * @return the trigger file; or {@code null} when none is provided
     * @since 3.1.0
     */
    public File triggerFile() {
        return triggerFile_;
    }

    /**
     * Provides the directory that the templates of the project are precompiled
     * into, whose precompiled templates are removed before every compilation.
     *
     * @param directory the build directory of the templates; {@code null}
     *                  leaves it unprovided, and {@link #fromProject} then
     *                  provides the default
     * @return this operation instance
     * @since 3.1.0
     */
    public DevOperation templatesDirectory(File directory) {
        templatesDirectory_ = directory;
        return this;
    }

    /**
     * Retrieves the directory that the templates of the project are
     * precompiled into.
     *
     * @return the build directory of the templates; or {@code null} when none
     * is provided
     * @since 3.1.0
     */
    public File templatesDirectory() {
        return templatesDirectory_;
    }

    /**
     * Makes the application debuggable on a port, an empty string stands for
     * the default port of the reloader.
     *
     * @param port the debug port; or {@code null} to not debug
     * @return this operation instance
     * @since 3.1.0
     */
    public DevOperation debugPort(String port) {
        debugPort_ = port;
        return this;
    }

    /**
     * Retrieves the debug port.
     *
     * @return the debug port; an empty string for the default port; or
     * {@code null} when the application isn't debuggable
     * @since 3.1.0
     */
    public String debugPort() {
        return debugPort_;
    }
}
