/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import rife.bld.BaseProject;
import rife.bld.BldVersion;
import rife.bld.BuildExecutor;
import rife.bld.operations.exceptions.OperationOptionException;
import rife.bld.wrapper.Wrapper;
import rife.json.Json;
import rife.json.JsonArray;
import rife.json.JsonObject;
import rife.json.JsonParseException;
import rife.mcp.McpCall;
import rife.mcp.McpException;
import rife.mcp.McpLogLevel;
import rife.mcp.McpResource;
import rife.mcp.McpResourceReader;
import rife.mcp.McpResult;
import rife.mcp.McpServer;
import rife.mcp.McpStdio;
import rife.mcp.McpTool;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Serves the build commands of a project as tools over the Model Context
 * Protocol (MCP), so that AI agents can drive the build.
 * <p>
 * The server communicates over standard input and output, through
 * {@link McpStdio}.
 * The build commands are exposed as MCP tools, apart from the {@code mcp}
 * command itself and any others a build excludes. Invoking a tool executes
 * the corresponding command as a separate build process and returns its
 * console output, captured separately so that a call can never disturb the
 * protocol streams. The project layout, the declared dependencies and the
 * transitive dependency tree are exposed as MCP resources. The server runs
 * until its input stream ends.
 * <p>
 * MCP support is experimental and its behavior may still change.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 3.0.0
 */
public class McpOperation extends AbstractOperation<McpOperation> {
    /**
     * The URI of the resource that describes the project identification and layout.
     *
     * @since 3.0.0
     */
    public static final String RESOURCE_PROJECT = "bld://project";

    /**
     * The URI of the resource that describes the declared dependencies and BOMs.
     *
     * @since 3.0.0
     */
    public static final String RESOURCE_DEPENDENCIES = "bld://dependencies";

    /**
     * The URI of the resource that describes the transitive dependency tree.
     *
     * @since 3.0.0
     */
    public static final String RESOURCE_DEPENDENCY_TREE = "bld://dependency-tree";

    /**
     * The command argument that registers the MCP server with a client
     * instead of starting it.
     * @since 3.0.0
     */
    public static final String ARGUMENT_INSTALL = "install";

    private static final String ARGUMENT_INSTALL_PRINT = "--print";
    private static final String INSTALL_TARGET_CLAUDE = "claude";
    private static final String INSTALL_TARGET_CURSOR = "cursor";
    private static final String INSTALL_TARGET_VSCODE = "vscode";
    private static final List<String> INSTALL_TARGETS = List.of(INSTALL_TARGET_CLAUDE, INSTALL_TARGET_CURSOR, INSTALL_TARGET_VSCODE);

    private BuildExecutor executor_;
    private BaseProject project_ = null;
    private String serverTitle_ = null;
    private String instructions_ = null;
    private String installTarget_ = null;
    private boolean installPrint_ = false;
    private int toolCallTimeout_ = 0;
    private int outputLimit_ = 1_000_000;
    private final Set<String> excludedCommands_ = new LinkedHashSet<>(List.of("mcp"));
    private final Set<String> confirmationCommands_ = new LinkedHashSet<>(List.of("publish"));
    private final Set<Process> activeProcesses_ = ConcurrentHashMap.newKeySet();

    private static final long PROGRESS_INTERVAL = 250;
    private static final int PROGRESS_LENGTH = 200;

    /**
     * Performs the MCP operation, serving requests from standard input
     * until it ends.
     * <p>
     * While the server runs, the console output of the executed build
     * commands is captured into the tool results so that it never
     * corrupts the protocol stream.
     *
     * @throws IOException when an error occurred while reading or writing
     * @since 3.0.0
     */
    public void execute()
    throws IOException {
        // the install argument registers the server with an MCP client
        // instead of starting it
        if (installTarget_ != null) {
            executeInstall();
            return;
        }

        var previous_output = System.out;
        // a terminated server never leaves tool call processes behind
        var cleanup = new Thread(() -> {
            for (var process : activeProcesses_) {
                destroyProcessTree(process);
            }
        });
        Runtime.getRuntime().addShutdownHook(cleanup);
        // stray output outside of tool calls is thrown away so that
        // standard output only carries the protocol messages
        System.setOut(new PrintStream(OutputStream.nullOutputStream(), false, StandardCharsets.UTF_8));
        try {
            // the protocol messages are written to the real standard output
            // descriptor, even when System.out was redirected during startup
            new McpStdio(createServer()).serve(System.in, new FileOutputStream(FileDescriptor.out));
        } finally {
            for (var process : activeProcesses_) {
                destroyProcessTree(process);
            }
            try {
                Runtime.getRuntime().removeShutdownHook(cleanup);
            } catch (IllegalStateException e) {
                // the shutdown is already in progress
            }
            System.setOut(previous_output);
        }
    }

    /**
     * Part of the {@link #execute} operation, creates the server with the
     * build commands as tools and the project resources.
     *
     * @return the server
     * @since 3.1.0
     */
    protected McpServer createServer() {
        var server = new McpServer("bld", BldVersion.getVersion())
            .title(serverTitle_)
            .instructions(instructions_ == null ? defaultInstructions() : instructions_)
            // the build process is the authority on the commands that exist,
            // the ones that were added to the build sources are callable
            // even before the listing refreshes
            .unlistedTools(name -> isExcluded(name) ? null : createTool(name));
        for (var command : executor_.buildCommands().entrySet()) {
            if (excludedCommands_.contains(command.getKey())) {
                continue;
            }
            McpTool tool;
            try {
                tool = createTool(command.getKey());
            } catch (IllegalArgumentException e) {
                // the name has characters that a tool can't have
                continue;
            }
            var help = command.getValue().getHelp();
            var summary = help.getSummary();
            var details = help.getDescription(command.getKey());
            var description = summary;
            if (details != null && !details.isBlank()) {
                description = summary == null || summary.isBlank() ? details : summary + "\n\n" + details;
            }
            if (confirmationCommands_.contains(command.getKey())) {
                description = description + "\n\nThis command has significant external effects, " +
                              "obtain explicit human confirmation before calling it.";
                tool.destructive(true).openWorld(true);
            }
            if (serverTitle_ != null) {
                // the title distinguishes the same commands of multiple
                // projects in human-facing tool listings
                tool.title(command.getKey() + " (" + serverTitle_ + ")");
            }
            server.tool(tool.description(description));
        }
        if (project_ != null) {
            server
                .resource(createResource(RESOURCE_PROJECT, "project", "application/json",
                    "The identification and directory layout of the project, values that aren't configured are omitted",
                    call -> readProjectResource()))
                .resource(createResource(RESOURCE_DEPENDENCIES, "dependencies", "application/json",
                    "The declared dependencies and BOMs of the project, per scope",
                    call -> readDependenciesResource()))
                .resource(createResource(RESOURCE_DEPENDENCY_TREE, "dependency-tree", "text/plain",
                    "The transitive dependency tree of the project",
                    this::readDependencyTreeResource));
        }
        return server;
    }

    private McpTool createTool(String command) {
        return new McpTool(command)
            .input(new JsonObject()
                .set("type", "object")
                .set("additionalProperties", false)
                .object("properties", p -> p
                    .object("arguments", a -> a
                        .set("type", "array")
                        .object("items", i -> i.set("type", "string"))
                        .set("description", "The command line arguments to pass to the build command"))))
            .output(toolOutputSchema())
            .handler(call -> {
                var arguments = new ArrayList<String>();
                if (call.arguments().get("arguments") instanceof JsonArray list) {
                    list.forEach(argument -> arguments.add((String) argument));
                }
                return executeToolCall(call, command, arguments);
            });
    }

    private static McpResource createResource(String uri, String name, String mimeType, String description, McpResourceReader reader) {
        return new McpResource(uri, name)
            .mimeType(mimeType)
            .description(description)
            .reader(reader);
    }

    // the exclusions are checked against the command that the name would
    // actually resolve to, so that aliases, prefixes and fuzzy matches can't
    // reach excluded commands either
    private boolean isExcluded(String name) {
        var resolved = executor_.resolveCommand(name);
        return excludedCommands_.contains(name) ||
               (resolved != null && excludedCommands_.contains(resolved));
    }

    /**
     * Part of the {@link #execute} operation, sends a part of the console
     * output of a running tool call to the client, as an MCP log message at
     * the {@code info} level with the command name as the logger.
     * <p>
     * Nothing is sent when the client didn't ask for these messages.
     *
     * @param call   the running tool call
     * @param output the part of the console output to send
     * @since 3.1.0
     */
    protected void sendToolCallOutput(McpCall call, String output) {
        call.log(McpLogLevel.INFO, call.name(), output);
    }

    // Sends the last line of the output now and then as the progress of a
    // call, which more clients show than its log messages. The count of the
    // lines is the progress, since a build doesn't know how much is left.
    private static class OutputProgress {
        private final McpCall call_;
        private final StringBuilder line_ = new StringBuilder();
        private String last_ = null;
        private long count_ = 0;
        private long sent_ = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(PROGRESS_INTERVAL);

        OutputProgress(McpCall call) {
            call_ = call;
        }

        void append(char[] buffer, int length) {
            for (var i = 0; i < length; ++i) {
                var c = buffer[i];
                if (c == '\n' || c == '\r') {
                    if (!line_.toString().isBlank()) {
                        last_ = line_.toString();
                        count_ += 1;
                    }
                    line_.setLength(0);
                } else if (line_.length() < PROGRESS_LENGTH) {
                    line_.append(c);
                }
            }
            var now = System.nanoTime();
            if (last_ != null && now - sent_ >= TimeUnit.MILLISECONDS.toNanos(PROGRESS_INTERVAL)) {
                call_.progress(count_, last_.strip());
                last_ = null;
                sent_ = now;
            }
        }
    }

    /**
     * Part of the {@link #execute} operation, registers the MCP server
     * with an MCP client by writing the standard configuration file
     * inside the project directory.
     * <p>
     * The registered command launches the wrapper jar directly through
     * {@code java}, the wrapper scripts are platform specific while the
     * same committed configuration file is shared by every platform.
     * An existing configuration file is merged with: other servers are
     * preserved and repeated installs update the same entry. A file that
     * can't be parsed is never modified.
     *
     * @throws IOException when the configuration couldn't be read or written
     * @since 3.0.0
     */
    protected void executeInstall()
    throws IOException {
        if (project_ == null) {
            throw new OperationOptionException("ERROR: The MCP install requires a project.");
        }

        var name = project_.name() == null ? "bld" : project_.name();
        var wrapper_jar = "lib/bld/" + Wrapper.WRAPPER_PREFIX + ".jar";
        var entry = new JsonObject();
        if (INSTALL_TARGET_VSCODE.equals(installTarget_)) {
            entry.set("type", "stdio");
        }
        // the entry replicates the wrapper script invocation: the wrapper
        // jar is launched in build mode with the project's build class,
        // the leading script path lets the wrapper derive the project
        // directory, the client launches the server with the project
        // directory as the working directory so the relative paths resolve
        entry.set("command", "java")
            .array("args", a -> a
                .append("-jar")
                .append(wrapper_jar)
                .append("./bld")
                .append(Wrapper.BUILD_ARGUMENT)
                .append(project_.getClass().getName())
                .append(Wrapper.USE_STDERR_ARGUMENT)
                .append("mcp"));

        var root_key = INSTALL_TARGET_VSCODE.equals(installTarget_) ? "servers" : "mcpServers";
        var relative_path = switch (installTarget_) {
            case INSTALL_TARGET_CURSOR -> ".cursor/mcp.json";
            case INSTALL_TARGET_VSCODE -> ".vscode/mcp.json";
            default -> ".mcp.json";
        };

        if (installPrint_) {
            System.out.println(new JsonObject().object(root_key, r -> r.set(name, entry)).toPrettyString());
            return;
        }

        var file = new File(project_.workDirectory(), relative_path);
        JsonObject config;
        if (file.exists()) {
            try {
                config = Json.parseObject(Files.readString(file.toPath()));
            } catch (JsonParseException e) {
                throw new OperationOptionException("ERROR: Unable to parse the existing '" + relative_path + "', not modifying it.");
            }
        } else {
            config = new JsonObject();
        }
        var existing_root = config.get(root_key);
        JsonObject servers;
        if (existing_root == null) {
            servers = new JsonObject();
            config.set(root_key, servers);
        } else if (existing_root instanceof JsonObject existing_servers) {
            servers = existing_servers;
        } else {
            throw new OperationOptionException("ERROR: '" + root_key + "' in '" + relative_path + "' isn't an object, not modifying it.");
        }
        servers.set(name, entry);

        file.getParentFile().mkdirs();
        Files.writeString(file.toPath(), config.toPrettyString() + "\n");

        if (!silent()) {
            System.out.println("The MCP server '" + name + "' was registered in '" + relative_path + "'.");
            System.out.println("The registered command launches the wrapper through 'java', which has to be on the PATH of the MCP client.");
            if (!new File(project_.workDirectory(), wrapper_jar).isFile()) {
                System.out.println("Warning: '" + wrapper_jar + "' wasn't found, the registered command expects the project wrapper.");
            }
        }
    }

    /**
     * Part of the {@link #execute} operation, generates the default
     * instructions that the server reports during initialization when
     * none were provided.
     *
     * @return the default server instructions
     * @since 3.0.0
     */
    protected String defaultInstructions() {
        var target = serverTitle_ == null ? "a bld build" : "the bld project '" + serverTitle_ + "'";
        var instructions = new StringBuilder();
        instructions.append("This server exposes the build commands of ").append(target).append(" as tools. ")
            .append("bld is a build tool for Java projects whose build logic is written in plain Java: ")
            .append("the build is defined by a Java class in the src/bld/java directory, and every build ")
            .append("command is a method of that class that executes immediately, without a daemon. ")
            .append("Dependencies and build behavior are changed by editing the build class, not by ")
            .append("editing XML or build scripts. ")
            .append("Calling a tool executes the corresponding build command and returns its console output, ")
            .append("optional command line arguments are passed through the 'arguments' array of the tool input.");
        if (project_ != null) {
            instructions.append(" The bld://project and bld://dependencies resources describe the project ")
                .append("without executing anything, the bld://dependency-tree resource resolves the ")
                .append("transitive dependency tree on demand.");
        }
        instructions.append(" Every tool call runs as a separate build process and picks up changes to ")
            .append("the build sources, the tool listing and the project resources reflect the state ")
            .append("at server start though: commands that were added to the build sources are callable ")
            .append("by name even before they appear in the listing.");
        if (!confirmationCommands_.isEmpty()) {
            instructions.append(" Tools whose description requires explicit human confirmation must not ")
                .append("be called without the human approving that specific call first.");
        }
        return instructions.toString();
    }

    /**
     * Part of the {@link #execute} operation, builds the output schema
     * that describes the structured content of the tool call results.
     * <p>
     * The structure captures the execution metadata that is reliably
     * known for every command: the command name, the exit status of the
     * build process, whether the call timed out or its output was
     * truncated, and the execution duration. The console output itself
     * stays in the text content.
     *
     * @return the output schema of the tool call results
     * @since 3.0.0
     */
    protected JsonObject toolOutputSchema() {
        return new JsonObject()
            .set("type", "object")
            .object("properties", p -> p
                .object("command", c -> c
                    .set("type", "string")
                    .set("description", "The build command that was executed"))
                .object("exitStatus", e -> e
                    .set("type", "integer")
                    .set("description", "The exit status of the build process, 0 for success, -1 when it couldn't be determined"))
                .object("timedOut", t -> t
                    .set("type", "boolean")
                    .set("description", "Whether the command was terminated after the tool call timeout"))
                .object("truncated", t -> t
                    .set("type", "boolean")
                    .set("description", "Whether the console output was truncated at the output limit"))
                .object("durationMs", d -> d
                    .set("type", "integer")
                    .set("description", "The wall clock duration of the whole tool call process in milliseconds, including the JVM and wrapper startup")))
            .array("required", r -> r
                .append("command")
                .append("exitStatus")
                .append("timedOut")
                .append("truncated")
                .append("durationMs"));
    }

    /**
     * Part of the {@link #execute} operation, executes a single build
     * command with the provided arguments as a separate build process,
     * capturing its console output.
     * <p>
     * Running every tool call as a separate process is what gives it a
     * build of its own: one-shot operations always execute, changes to the
     * build classes are picked up, and the process can never disturb the
     * protocol streams of the server. Its standard input is closed, so a
     * command that would prompt reads end of input instead of leaving the
     * server waiting on an answer that can't arrive. The process is
     * terminated when the thread is interrupted, which is how a call is
     * cancelled.
     *
     * @param call      the tool call, which receives the console output while
     *                  the command runs
     * @param command   the name of the build command to execute
     * @param arguments the arguments to pass to the build command
     * @return the tool call result with the captured console output
     * @throws InterruptedException when the call was cancelled
     * @since 3.1.0
     */
    protected McpResult executeToolCall(McpCall call, String command, List<String> arguments)
    throws InterruptedException {
        var result = executeBuildProcess(call, command, arguments, true);
        // besides the console output, the result carries the execution
        // metadata as structured content, matching the output schema of
        // the tool listing
        return McpResult.json(new JsonObject()
                .set("command", command)
                .set("exitStatus", result.exitStatus())
                .set("timedOut", result.timedOut())
                .set("truncated", result.truncated())
                .set("durationMs", result.duration()), result.output())
            .failed(result.failed());
    }

    private record BuildResult(String output, int exitStatus, boolean timedOut, boolean truncated, long duration) {
        boolean failed() {
            return exitStatus != 0 || timedOut;
        }
    }

    // The command name and the excluded commands are passed to the build
    // through the control file, so that they can never get mixed up with the
    // command's own arguments. The build reports an unknown or excluded
    // command through a status file, so that it can never be confused with a
    // regular exit status of a build command. A build for the server itself
    // isn't a tool, it doesn't enforce the exclusions and sends no output.
    private BuildResult executeBuildProcess(McpCall call, String command, List<String> arguments, boolean tool)
    throws InterruptedException {
        // waiting for the process ends when the call is cancelled
        call.onCancelled(Thread.currentThread()::interrupt);

        var output = new StringBuilder();
        var truncated = new boolean[]{false};
        // the descendants are collected while the process is alive, so that
        // background children that were reparented before the process
        // ended are still terminated
        var descendants = ConcurrentHashMap.<ProcessHandle>newKeySet();
        Process process;
        File control_file = null;
        File status_file = null;
        try {
            // the command, the flags and the excluded commands go through a
            // control file that the build deletes as soon as it's read, so
            // that they never get mixed up with the command's arguments and
            // never leak into nested processes
            // the temporary files are created with owner-only permissions,
            // the control file can carry sensitive command arguments
            control_file = Files.createTempFile("bld-mcp-control", ".txt").toFile();
            status_file = Files.createTempFile("bld-mcp-status", ".txt").toFile();
            // the command, its arguments, the flags and the exclusions all
            // travel through the control file, nothing user-controlled is on
            // the command line
            McpControl.write(control_file, command, arguments,
                executor_.offline(), executor_.verbose(), executor_.showStacktrace(),
                tool ? excludedCommands_ : List.of());
            var builder = new ProcessBuilder(toolCallCommand(command, arguments));
            if (project_ != null) {
                builder.directory(project_.workDirectory());
            }
            builder.redirectErrorStream(true);
            builder.environment().put(McpToolRunner.ENV_CONTROL_FILE, control_file.getAbsolutePath());
            builder.environment().put(McpToolRunner.ENV_STATUS_FILE, status_file.getAbsolutePath());
            process = builder.start();
        } catch (IOException e) {
            // failing to set up or start the tool call process is a server
            // failure, not a failure of the tool itself, the temporary
            // files are always cleaned up
            deleteQuietly(control_file);
            deleteQuietly(status_file);
            throw new McpException(McpException.INTERNAL_ERROR, "Unable to start the tool call process: " + e.getMessage());
        }

        var final_status_file = status_file;
        var final_control_file = control_file;
        try {
            return runBuildProcess(call, command, process, descendants, output, truncated, final_status_file, tool);
        } finally {
            deleteQuietly(final_control_file);
            deleteQuietly(final_status_file);
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null) {
            file.delete();
        }
    }

    private BuildResult runBuildProcess(McpCall call, String command, Process process, Set<ProcessHandle> descendants,
                                        StringBuilder output, boolean[] truncated, File status_file, boolean stream_output)
    throws InterruptedException {
        var timed_out = false;
        // -1 signals that the exit status couldn't be determined
        var exit_status = -1;
        var start_time = System.currentTimeMillis();
        try {
            // the process is tracked so that it's terminated when the
            // server shuts down
            activeProcesses_.add(process);
            // the tool call never reads from the protocol stream
            process.getOutputStream().close();

            var alive = process;
            var sampler = new Thread(() -> {
                while (alive.isAlive()) {
                    alive.descendants().forEach(descendants::add);
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            });
            sampler.setDaemon(true);
            sampler.start();

            // the output is collected on a separate thread so that the
            // process can be timed out while it's still producing output,
            // and it's capped so that it can never exhaust the memory of
            // the server
            var process_output = process.getInputStream();
            var reader = new Thread(() -> {
                var progress = new OutputProgress(call);
                try (var stream = new InputStreamReader(process_output, StandardCharsets.UTF_8)) {
                    var buffer = new char[8192];
                    int read;
                    while ((read = stream.read(buffer)) != -1) {
                        String streamed = null;
                        synchronized (output) {
                            var remaining = outputLimit_ - output.length();
                            if (remaining > 0) {
                                var appended = Math.min(read, remaining);
                                output.append(buffer, 0, appended);
                                if (stream_output) {
                                    streamed = new String(buffer, 0, appended);
                                }
                            }
                            if (read > remaining) {
                                truncated[0] = true;
                            }
                        }
                        // the captured chunk is also sent while the command
                        // runs, outside of the output lock
                        if (streamed != null) {
                            sendToolCallOutput(call, streamed);
                        }
                        if (stream_output) {
                            progress.append(buffer, read);
                        }
                    }
                } catch (IOException e) {
                    // the stream ended, the process is gone
                }
            });
            reader.setDaemon(true);
            reader.start();

            if (toolCallTimeout_ > 0) {
                timed_out = !process.waitFor(toolCallTimeout_, TimeUnit.SECONDS);
                if (timed_out) {
                    destroyProcessTree(process, descendants);
                }
            }
            exit_status = process.waitFor();
            // a background child can keep the output pipe open, the join
            // is bounded so that it can never block the server
            reader.join(10_000);

            if (timed_out) {
                synchronized (output) {
                    output.append("\nThe command timed out after ").append(toolCallTimeout_).append(" seconds and was terminated.");
                }
            }
        } catch (IOException e) {
            synchronized (output) {
                output.append(e.getMessage() != null ? e.getMessage() : e.getClass().getName()).append('\n');
            }
        } finally {
            // the process and the descendants it spawned are terminated
            destroyProcessTree(process, descendants);
            activeProcesses_.remove(process);
        }

        // an unknown or excluded command comes back through the status file
        // and is a protocol error, the build is the authority on the commands
        // that exist and are available
        String status;
        try {
            status = Files.readString(status_file.toPath()).trim();
        } catch (IOException e) {
            status = "";
        }
        if (!timed_out) {
            // an unknown or excluded command is a client error, a runner
            // setup failure is a server error, both are reported out of
            // band so that they're never confused with a regular exit
            // status of a build command
            if (McpToolRunner.STATUS_UNKNOWN_COMMAND.equals(status) || McpToolRunner.STATUS_EXCLUDED_COMMAND.equals(status)) {
                throw new McpException(McpException.INVALID_PARAMS, "Unknown tool: " + command);
            }
            if (McpToolRunner.STATUS_RUNNER_ERROR.equals(status)) {
                throw new McpException(McpException.INTERNAL_ERROR, "The tool call process couldn't be set up");
            }
        }

        synchronized (output) {
            if (truncated[0]) {
                output.append("\nThe output was truncated after ").append(outputLimit_).append(" characters.");
            }
            return new BuildResult(output.toString(), exit_status, timed_out, truncated[0], System.currentTimeMillis() - start_time);
        }
    }

    private static void destroyProcessTree(Process process) {
        destroyProcessTree(process, Set.of());
    }

    private static void destroyProcessTree(Process process, Set<ProcessHandle> descendants) {
        // the descendants that were sampled while the process was alive
        // are terminated too, the wrapper launches the actual build as a
        // child and commands can spawn their own children
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        descendants.forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }

    /**
     * Part of the {@link #execute} operation, composes the command line
     * that executes a single tool call as a separate build process.
     * <p>
     * The project's wrapper is launched directly through {@code java}
     * when it's available, avoiding the platform specific wrapper
     * scripts, so that changes to the build sources are compiled and
     * picked up. Otherwise the build executor's class is launched with
     * the class path of the server, it then has to provide a standard
     * {@code main} method. The command name, the offline, verbose and
     * stacktrace state, and the excluded commands are passed through the
     * control file, only the command's own arguments are on the command
     * line.
     *
     * @param command   the name of the build command to execute
     * @param arguments the arguments to pass to the build command
     * @return the command line for the tool call process
     * @since 3.0.0
     */
    protected List<String> toolCallCommand(String command, List<String> arguments) {
        // the JVM properties of the original invocation carry over into
        // the tool call processes, when the platform exposes the process
        // arguments
        var inherited_properties = new ArrayList<String>();
        ProcessHandle.current().info().arguments().ifPresent(process_arguments -> {
            for (var argument : process_arguments) {
                if (argument.startsWith("-D")) {
                    inherited_properties.add(argument);
                }
            }
        });
        // the output is forced to UTF-8 so that it's decoded reliably
        // regardless of the platform default encoding, these come after the
        // inherited properties so that they always win
        var forced_properties = List.of(
            "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8");

        var command_line = new ArrayList<String>();
        command_line.add(new File(new File(System.getProperty("java.home"), "bin"), "java").getAbsolutePath());
        var wrapper_jar = wrapperJar();
        if (wrapper_jar != null) {
            // the outer wrapper JVM is forced to UTF-8 too so that its
            // diagnostics are decoded reliably
            command_line.addAll(forced_properties);
            command_line.add("-jar");
            command_line.add(wrapper_jar.getAbsolutePath());
            // the wrapper derives the project directory from the parent
            // of the first argument, just like the wrapper scripts do
            command_line.add(new File(project_.workDirectory(), "bld").getAbsolutePath());
            command_line.add(Wrapper.BUILD_ARGUMENT);
            // the wrapper launches the MCP tool runner, which drives a
            // single command of the build executor class
            command_line.add(McpToolRunner.class.getName());
            if (executor_.offline()) {
                // the wrapper recognizes the offline option right after the
                // launched class, so that it doesn't check or download the
                // distribution and extensions, the build takes its offline
                // state from the control file
                command_line.add("--offline");
            }
            command_line.add(executor_.getClass().getName());
        } else {
            // without a wrapper the build runs on the server's own class
            // path, this is the fallback for setups that have no wrapper,
            // the wrapper path is used for real projects
            command_line.addAll(inherited_properties);
            command_line.addAll(forced_properties);
            command_line.add("-cp");
            // relative class path entries are resolved against the server's
            // own working directory, the process may run in another one
            var class_path = new StringBuilder();
            for (var entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
                if (!class_path.isEmpty()) {
                    class_path.append(File.pathSeparator);
                }
                class_path.append(new File(entry).getAbsolutePath());
            }
            command_line.add(class_path.toString());
            // the MCP tool runner drives a single command of the build
            // executor class, passed as its last argument
            command_line.add(McpToolRunner.class.getName());
            command_line.add(executor_.getClass().getName());
        }
        if (wrapper_jar != null) {
            // the wrapper moves the JVM property arguments into the java
            // command that launches the build, the forced encoding comes
            // last so that it wins over an inherited file encoding
            command_line.addAll(inherited_properties);
            command_line.addAll(forced_properties);
        }
        // the command name, its arguments, the flags and the excluded
        // commands all go through the control file, nothing that is
        // user-controlled is on the command line, so that it can never be
        // interpreted as a command, a global flag or a JVM property
        return command_line;
    }

    /**
     * Part of the {@link #execute} operation, locates the wrapper jar
     * of the project.
     *
     * @return the wrapper jar; or {@code null} when there is no project
     * or the jar couldn't be found
     * @since 3.0.0
     */
    protected File wrapperJar() {
        if (project_ == null) {
            return null;
        }
        var jar = new File(project_.libBldDirectory(), Wrapper.WRAPPER_PREFIX + ".jar");
        if (jar.isFile()) {
            return jar;
        }
        return null;
    }

    /**
     * Part of the {@link #execute} operation, describes the project
     * identification and directory layout as JSON.
     * <p>
     * Values that aren't configured are omitted, so that their absence
     * can't be mistaken for missing data.
     *
     * @return the JSON description of the project
     * @since 3.0.0
     */
    protected String readProjectResource() {
        var json = new JsonObject();
        setIfPresent(json, "name", project_.name());
        setIfPresent(json, "version", project_.version() == null ? null : project_.version().toString());
        setIfPresent(json, "package", project_.pkg());
        setIfPresent(json, "mainClass", project_.mainClass());
        setIfPresent(json, "javaRelease", project_.javaRelease());
        var directories = new JsonObject();
        setIfPresent(directories, "work", directoryPath(project_.workDirectory()));
        setIfPresent(directories, "srcMainJava", directoryPath(project_.srcMainJavaDirectory()));
        setIfPresent(directories, "srcTestJava", directoryPath(project_.srcTestJavaDirectory()));
        setIfPresent(directories, "buildMain", directoryPath(project_.buildMainDirectory()));
        setIfPresent(directories, "buildTest", directoryPath(project_.buildTestDirectory()));
        json.set("directories", directories);
        return json.toPrettyString();
    }

    private static void setIfPresent(JsonObject json, String name, Object value) {
        if (value != null) {
            json.set(name, value);
        }
    }

    private static String directoryPath(File directory) {
        return directory == null ? null : directory.getAbsolutePath();
    }

    /**
     * Part of the {@link #execute} operation, describes the declared
     * dependencies and BOMs of the project as JSON, per scope.
     *
     * @return the JSON description of the dependencies
     * @since 3.0.0
     */
    protected String readDependenciesResource() {
        var json = new JsonObject();
        for (var entry : project_.dependencies().entrySet()) {
            json.object(entry.getKey().toString(), s -> {
                var boms = new JsonArray();
                for (var bom : entry.getValue().boms()) {
                    boms.append(bom.toString());
                }
                if (!boms.isEmpty()) {
                    s.set("boms", boms);
                }
                var declared = new JsonArray();
                for (var dependency : entry.getValue()) {
                    declared.append(dependency.toString());
                }
                s.set("dependencies", declared);
            });
        }
        return json.toPrettyString();
    }

    /**
     * Part of the {@link #execute} operation, generates the transitive
     * dependency tree of the project.
     *
     * @param call the request for the resource
     * @return the dependency tree description
     * @throws InterruptedException when the request was cancelled
     * @since 3.1.0
     */
    protected String readDependencyTreeResource(McpCall call)
    throws InterruptedException {
        // excluding the tool doesn't break the still advertised resource
        var result = executeBuildProcess(call, "dependency-tree", List.of(), false);
        if (result.failed()) {
            throw new McpException(McpException.INTERNAL_ERROR, "Unable to generate the dependency tree:\n" + result.output());
        }
        return result.output();
    }

    /**
     * Configures the MCP operation from a project.
     *
     * @param project the project to configure the MCP operation from
     * @return this operation instance
     * @since 3.0.0
     */
    public McpOperation fromProject(BaseProject project) {
        project_ = project;
        var operation = executor(project);
        if (project.name() != null) {
            operation = operation.serverTitle(project.name());
        }
        // the install argument and its options are consumed from the
        // command arguments
        var arguments = project.arguments();
        if (!arguments.isEmpty() && arguments.get(0).equals(ARGUMENT_INSTALL)) {
            arguments.remove(0);
            installTarget_ = INSTALL_TARGET_CLAUDE;
            if (!arguments.isEmpty() && !arguments.get(0).startsWith("-")) {
                var target = arguments.remove(0);
                if (!INSTALL_TARGETS.contains(target)) {
                    throw new OperationOptionException("ERROR: Unknown MCP install target '" + target + "', " +
                                                       "expecting " + String.join(", ", INSTALL_TARGETS) + ".");
                }
                installTarget_ = target;
            }
            if (!arguments.isEmpty() && arguments.get(0).equals(ARGUMENT_INSTALL_PRINT)) {
                arguments.remove(0);
                installPrint_ = true;
            }
        }
        return operation;
    }

    /**
     * Provides the build executor whose commands are served as tools.
     * <p>
     * A tool call runs a fresh build process that instantiates the
     * executor's class through an accessible no-arg constructor and runs
     * the single command through its public API, the class's {@code main}
     * method is not invoked. The {@code --auto-download-purge} option that
     * the MCP server itself was launched with isn't carried over to the
     * tool call processes, an automatic download and purge only happens
     * when it's configured on the project.
     *
     * @param executor the build executor to serve
     * @return this operation instance
     * @since 3.0.0
     */
    public McpOperation executor(BuildExecutor executor) {
        executor_ = executor;
        return this;
    }

    /**
     * Provides the title that the server reports during initialization.
     *
     * @param title the server title
     * @return this operation instance
     * @since 3.0.0
     */
    public McpOperation serverTitle(String title) {
        serverTitle_ = title;
        return this;
    }

    /**
     * Provides the instructions that the server reports during
     * initialization, replacing the generated default.
     *
     * @param instructions the server instructions
     * @return this operation instance
     * @since 3.0.0
     */
    public McpOperation instructions(String instructions) {
        instructions_ = instructions;
        return this;
    }

    /**
     * Retrieves the instructions that the server reports during
     * initialization.
     *
     * @return the server instructions; or {@code null} when the generated
     * default is used
     * @since 3.0.0
     */
    public String instructions() {
        return instructions_;
    }

    /**
     * Excludes a build command from being served as a tool.
     * <p>
     * The {@code mcp} command itself is always excluded.
     *
     * @param command the name of the build command to exclude
     * @return this operation instance
     * @since 3.0.0
     */
    public McpOperation excludeCommand(String command) {
        excludedCommands_.add(command);
        return this;
    }

    /**
     * Requires explicit human confirmation before a build command is
     * called as a tool.
     * <p>
     * The tool description instructs agents to obtain the confirmation
     * and the tool annotations flag the command as destructive. The
     * {@code publish} command requires confirmation by default.
     * <p>
     * This is advisory metadata for agents and clients, the server itself
     * doesn't block the call: MCP clients are responsible for enforcing
     * their tool approval flows. Use {@link #excludeCommand} to make a
     * command unavailable altogether.
     *
     * @param command the name of the build command that requires confirmation
     * @return this operation instance
     * @since 3.0.0
     */
    public McpOperation requireConfirmation(String command) {
        confirmationCommands_.add(command);
        return this;
    }

    /**
     * Provides the maximum number of seconds that a tool call process is
     * allowed to run before it's terminated.
     * <p>
     * By default no timeout applies. Commands that don't terminate on
     * their own, like {@code run} for server applications, block the
     * server until their process ends, provide a timeout or exclude such
     * commands when that's a concern.
     *
     * @param seconds the tool call timeout in seconds, {@code 0} disables it
     * @return this operation instance
     * @since 3.0.0
     */
    public McpOperation toolCallTimeout(int seconds) {
        toolCallTimeout_ = seconds;
        return this;
    }

    /**
     * Retrieves the maximum number of seconds that a tool call process is
     * allowed to run before it's terminated.
     *
     * @return the tool call timeout in seconds; or {@code 0} when no
     * timeout applies
     * @since 3.0.0
     */
    public int toolCallTimeout() {
        return toolCallTimeout_;
    }

    /**
     * Provides the maximum number of characters of console output that a
     * tool call collects, the remainder is truncated with a marker.
     * <p>
     * The default limit is one million characters.
     *
     * @param characters the output limit in characters
     * @return this operation instance
     * @since 3.0.0
     */
    public McpOperation outputLimit(int characters) {
        outputLimit_ = characters;
        return this;
    }

    /**
     * Retrieves the maximum number of characters of console output that a
     * tool call collects.
     *
     * @return the output limit in characters
     * @since 3.0.0
     */
    public int outputLimit() {
        return outputLimit_;
    }

    /**
     * Retrieves the names of the build commands that require explicit
     * human confirmation before they're called as tools.
     *
     * @return the command names that require confirmation
     * @since 3.0.0
     */
    public Set<String> confirmationCommands() {
        // the backing set isn't exposed, use requireConfirmation to add
        return Set.copyOf(confirmationCommands_);
    }

    /**
     * Retrieves the build executor whose commands are served as tools.
     *
     * @return the build executor
     * @since 3.0.0
     */
    public BuildExecutor executor() {
        return executor_;
    }

    /**
     * Retrieves the title that the server reports during initialization.
     *
     * @return the server title; or {@code null} when none was provided
     * @since 3.0.0
     */
    public String serverTitle() {
        return serverTitle_;
    }

    /**
     * Retrieves the names of the build commands that are excluded from
     * being served as tools.
     *
     * @return the excluded command names
     * @since 3.0.0
     */
    public Set<String> excludedCommands() {
        // the mcp command is always excluded, the backing set isn't exposed
        return Set.copyOf(excludedCommands_);
    }
}
