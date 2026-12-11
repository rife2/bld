/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.help;

import org.junit.jupiter.api.Test;
import rife.bld.operations.DevOperation;

import static org.junit.jupiter.api.Assertions.*;

public class TestDevHelp {
    @Test
    void testTheDescriptionRendersWithTheCommandAndTheOptions() {
        // the description is a format string, so an argument that goes missing
        // or out of order only shows up when somebody asks for the help
        var description = new DevHelp().getDescription("dev");

        assertTrue(description.contains("Usage : dev [" + DevOperation.DEBUG_OPTION + "[=PORT]] ["
            + DevOperation.ARGS_OPTION + "ARG...]"), description);
        assertTrue(description.contains("With " + DevOperation.DEBUG_OPTION + " the application can be debugged"), description);
        assertTrue(description.contains("Precompiled templates are removed before every compilation."), description);
        assertFalse(new DevHelp().getSummary().isBlank());
    }
}
