/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.dependencies;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import rife.ioc.HierarchicalProperties;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static rife.bld.dependencies.Scope.*;
import static rife.bld.dependencies.TestRepositoryFallthrough.*;

/**
 * A pom or a maven-metadata.xml that starts with a UTF-8 byte order mark
 * is read like any other, as Maven does. Maven Central has such poms, for
 * instance dk.brics.automaton:automaton:1.11-8.
 */
public class TestPomByteOrderMark {
    private static final String BYTE_ORDER_MARK = "﻿";

    private DependencyResolver resolver(HttpServer server, Dependency dependency) {
        return new DependencyResolver(new VersionResolution(new HierarchicalProperties()), ArtifactRetriever.instance(),
            List.of(serverRepository(server)), dependency);
    }

    @Test
    void testPomWithByteOrderMark() throws Exception {
        var server = createArtifactServer(Map.of(
            "tool:1.0.0", pom("tool", "1.0.0", dependency("liba", "1.1.0")),
            "liba:1.1.0", BYTE_ORDER_MARK + pom("liba", "1.1.0", dependency("libb", "1.2.0")),
            "libb:1.2.0", pom("libb", "1.2.0", "")), Map.of());
        server.start();
        try {
            var dependencies = resolver(server, new Dependency("com.example", "tool", new VersionNumber(1, 0, 0)))
                .getAllDependencies(compile);
            assertEquals("""
                com.example:tool:1.0.0
                com.example:liba:1.1.0
                com.example:libb:1.2.0""", String.join("\n", dependencies.stream().map(Dependency::toString).toList()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void testMetadataWithByteOrderMark() throws Exception {
        var server = createArtifactServer(Map.of("tool:1.0.0", pom("tool", "1.0.0", "")),
            Map.of("tool", BYTE_ORDER_MARK + metadata("tool", "1.0.0")));
        server.start();
        try {
            assertEquals(Version.parse("1.0.0"), resolver(server, new Dependency("com.example", "tool")).latestVersion());
        } finally {
            server.stop(0);
        }
    }
}
