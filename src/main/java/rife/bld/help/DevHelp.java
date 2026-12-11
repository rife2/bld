/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.help;

import rife.bld.CommandHelp;
import rife.bld.operations.DevOperation;

/**
 * Provides help for the dev command.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 3.1.0
 */
public class DevHelp implements CommandHelp {
    public String getSummary() {
        return "Runs the project and reloads it while developing (takes options)";
    }

    public String getDescription(String topic) {
        return String.format("""
                Runs the project through the reloader of RIFE2 1.11.0 or later
                and recompiles the main sources when they change. The
                application restarts after every compilation that succeeds, and
                the browser reloads by itself after that, as well as after
                changes to templates, resource bundles and static files. When
                the sources don't compile, the errors are printed and the
                application isn't restarted until they do, while a compilation
                that fails at the start stops the command. Press Ctrl-C to
                stop.

                Only the Java sources in src/main/java are watched, and
                they're compiled with the project's compile configuration. A
                project that compiles its sources another way isn't recompiled
                at all while it runs.

                Precompiled templates are removed before every compilation.
                A precompiled template is only compiled again when the file
                it was made from is newer, so one that was made in another
                copy or location of the project hides every edit to that
                template. The jar, uberjar and war commands precompile them
                again, a custom packaging command has to do that itself.

                With %s the application can be debugged on port 5005, or on
                the port that is provided after an = sign. When a debugger
                already listens there, the application connects to it at every
                restart, otherwise it opens the port and runs, and a debugger
                has to be attached again after every restart.

                The arguments for the application go after %s and reach the
                main method of the application, quote them when there are
                several, for instance %s"--demo --locale=fr".

                Usage : %s [%s[=PORT]] [%sARG...]""",
            DevOperation.DEBUG_OPTION, DevOperation.ARGS_OPTION, DevOperation.ARGS_OPTION,
            topic, DevOperation.DEBUG_OPTION, DevOperation.ARGS_OPTION);
    }
}
