/*
 * Copyright 2001-2023 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.dependencies;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import rife.bld.dependencies.exceptions.DependencyXmlParsingErrorException;
import rife.bld.testing.RetryTest;
import rife.ioc.HierarchicalProperties;
import rife.tools.FileUtils;
import rife.tools.StringUtils;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static rife.bld.dependencies.Dependency.CLASSIFIER_JAVADOC;
import static rife.bld.dependencies.Dependency.CLASSIFIER_SOURCES;
import static rife.bld.dependencies.RepositoryTestHelper.*;
import static rife.bld.dependencies.VersionResolution.PROPERTY_OVERRIDE_PREFIX;
import static rife.bld.dependencies.Repository.*;
import static rife.bld.dependencies.Scope.compile;
import static rife.bld.dependencies.Scope.runtime;

public class TestDependencyResolver {
    @Test
    void testInstantiationSkipsUnresolvedRepositories() {
        // a build file can put an unresolved name straight into its own list,
        // so the resolvers are where it has to be left out
        var repos = List.of(MAVEN_CENTRAL, Repository.UNRESOLVED, RIFE2_RELEASES);
        var dependency = new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 4, 0));

        var resolver = new DependencyResolver(new VersionResolution(new HierarchicalProperties()),
            ArtifactRetriever.instance(), repos, dependency);
        assertEquals(List.of(MAVEN_CENTRAL, RIFE2_RELEASES), resolver.repositories());

        var parallel = new ParallelDependencyResolver(new VersionResolution(new HierarchicalProperties()),
            ArtifactRetriever.instance(), repos);
        assertEquals(List.of(MAVEN_CENTRAL, RIFE2_RELEASES), parallel.repositories());
    }

    @Test
    void testInstantiation() {
        var repos = new ArrayList<>(MAVEN_CENTRAL_REPOSITORIES);
        Collections.addAll(repos, GOOGLE, CENTRAL_RELEASES, CENTRAL_SNAPSHOTS, RIFE2_RELEASES, RIFE2_SNAPSHOTS);
        var resolver = new DependencyResolver(new VersionResolution(new HierarchicalProperties().put(PROPERTY_OVERRIDE_PREFIX, "com.uwyn.rife2:rife2:1.8.0")),
            ArtifactRetriever.instance(), repos, new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 4, 0)));
        assertNotNull(resolver);
        assertEquals(new VersionNumber(1,8,0), resolver.resolution().overrideVersion(new Dependency("com.uwyn.rife2", "rife2")));
        repos.forEach(repo -> assertTrue(resolver.repositories().contains(repo), repo.toString() + "not found."));
        assertEquals(new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 4, 0)), resolver.dependency());
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testNotFound() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.org.unknown", "voidthing"));
        assertFalse(resolver.exists());
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testCheckExistence() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.uwyn.rife2", "rife2"));
        assertTrue(resolver.exists());
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testCheckExistenceVersion() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 4, 0)));
        assertTrue(resolver.exists());
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testCheckExistenceMissingVersion() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 3, 9)));
        assertFalse(resolver.exists());
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testManagedDependencyPrecedence() {
        // jetty-security declares the junit artifacts without a scope and imports
        // a BOM that scopes them to test, while a BOM an ancestor imported leaves
        // the scope open. slf4j-api is the other way round: an ancestor declares
        // it directly at 2.0.17, which outranks the 1.7.36 of this pom's own BOM
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(),
            new Dependency("org.eclipse.jetty", "jetty-security", new VersionNumber(12, 1, 13)));
        var dependencies = resolver.getAllDependencies(compile, runtime);
        assertEquals("""
            org.eclipse.jetty:jetty-security:12.1.13
            org.eclipse.jetty:jetty-server:12.1.13
            org.slf4j:slf4j-api:2.0.17
            org.eclipse.jetty:jetty-http:12.1.13
            org.eclipse.jetty:jetty-io:12.1.13
            org.eclipse.jetty:jetty-util:12.1.13""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testCheckVersionOverride() {
        var resolver = new DependencyResolver(new VersionResolution(new HierarchicalProperties().put(PROPERTY_OVERRIDE_PREFIX, "com.uwyn.rife2:rife2:1.8.0")),
            ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 3, 9)));
        assertEquals(new VersionNumber(1, 8, 0), resolver.resolveVersion());
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testListVersions() {
        var resolver1 = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.uwyn.rife2", "rife2"));
        var versions1 = resolver1.listVersions();
        assertNotNull(versions1);
        assertFalse(versions1.isEmpty());
        assertFalse(versions1.contains(VersionNumber.UNKNOWN));
        assertTrue(versions1.contains(new VersionNumber(1, 0, 0)));
        assertTrue(versions1.contains(new VersionNumber(1, 2, 1)));

        var resolver2 = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.eclipse.jetty", "jetty-server"));
        var versions2 = resolver2.listVersions();
        assertNotNull(versions2);
        assertFalse(versions2.isEmpty());
        assertFalse(versions2.contains(VersionNumber.UNKNOWN));
        assertTrue(versions2.contains(new VersionNumber(9, 4, 51, "v20230217")));
        assertTrue(versions2.contains(new VersionNumber(11, 0, 14)));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetLatestVersion() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(3), new Dependency("com.uwyn.rife2", "rife2"));
        var version = resolver.latestVersion();
        assertNotNull(version);
        assertTrue(version.compareTo(new VersionNumber(1, 4)) >= 0);
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetReleaseVersion() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(4), new Dependency("com.uwyn.rife2", "rife2"));
        var version = resolver.releaseVersion();
        assertNotNull(version);
        assertTrue(version.compareTo(new VersionNumber(1, 4)) >= 0);
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testMetadata() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(5), new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 4, 0)));
        var metadata = resolver.getMavenMetadata();
        assertNotNull(metadata);
        assertTrue(metadata.getLatest().compareTo(resolver.dependency().version()) > 0);
        assertNull(resolver.getSnapshotMavenMetadata());
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testSnapshotMetadata() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), List.of(getNextRepository(), RIFE2_SNAPSHOTS), new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 9, 1, "SNAPSHOT")));
        var metadata = resolver.getSnapshotMavenMetadata();
        assertNotNull(metadata);
        assertEquals("20241227.175755", metadata.getSnapshotTimestamp());
        assertEquals(4, metadata.getSnapshotBuildNumber());
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileDependenciesRIFE2() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.uwyn.rife2", "rife2"));
        var dependencies = resolver.getDirectDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(0, dependencies.size());
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileDependenciesRIFE2Snapshot() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), List.of(getNextRepository(), RIFE2_SNAPSHOTS), new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 9, 1, "SNAPSHOT")));
        var dependencies = resolver.getDirectDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(0, dependencies.size());
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileDependenciesGoogleApi() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.google.apis", "google-api-services-youtube", new VersionGeneric("v3-rev20240514-2.0.0")));
        var dependencies = resolver.getDirectDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(1, dependencies.size());
        assertEquals("""
            com.google.api-client:google-api-client:2.5.0""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileDependenciesJetty() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var dependencies = resolver.getDirectDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(4, dependencies.size());
        assertEquals("""
            org.eclipse.jetty.toolchain:jetty-jakarta-servlet-api:5.0.2
            org.eclipse.jetty:jetty-http:11.0.14
            org.eclipse.jetty:jetty-io:11.0.14
            org.slf4j:slf4j-api:2.0.5""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileDependenciesAssertJ() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.assertj", "assertj-joda-time", new VersionNumber(2, 2, 0)));
        var dependencies = resolver.getDirectDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(1, dependencies.size());
        assertEquals("""
            org.assertj:assertj-core""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileDependenciesSwagger() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("io.swagger.core.v3", "swagger-core", new VersionNumber(2,2,27)));
        var dependencies = resolver.getDirectDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(11, dependencies.size());
        assertEquals("""
            jakarta.xml.bind:jakarta.xml.bind-api:2.3.3
            org.apache.commons:commons-lang3:3.17.0
            org.slf4j:slf4j-api:2.0.9
            com.fasterxml.jackson.core:jackson-annotations:2.16.2
            com.fasterxml.jackson.core:jackson-databind:2.16.2
            com.fasterxml.jackson.dataformat:jackson-dataformat-yaml:2.16.2
            com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.16.2
            io.swagger.core.v3:swagger-annotations:2.2.27
            org.yaml:snakeyaml:2.3
            io.swagger.core.v3:swagger-models:2.2.27
            jakarta.validation:jakarta.validation-api:2.0.2""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileDependenciesJettyOverride1() {
        var resolver = new DependencyResolver(new VersionResolution(new HierarchicalProperties().put(PROPERTY_OVERRIDE_PREFIX, "org.slf4j:slf4j-api:2.0.16")),
            ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var dependencies = resolver.getDirectDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(4, dependencies.size());
        assertEquals("""
            org.eclipse.jetty.toolchain:jetty-jakarta-servlet-api:5.0.2
            org.eclipse.jetty:jetty-http:11.0.14
            org.eclipse.jetty:jetty-io:11.0.14
            org.slf4j:slf4j-api:2.0.16""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileDependenciesJettyOverride2() {
        var resolver = new DependencyResolver(new VersionResolution(new HierarchicalProperties().put(PROPERTY_OVERRIDE_PREFIX, "org.slf4j:slf4j-api:2.0.11,org.eclipse.jetty:jetty-io:11.0.13,org.eclipse.jetty:jetty-server:11.0.15")),
            ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var dependencies = resolver.getDirectDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(4, dependencies.size());
        assertEquals("""
            org.eclipse.jetty.toolchain:jetty-jakarta-servlet-api:5.0.2
            org.eclipse.jetty:jetty-http:11.0.15
            org.eclipse.jetty:jetty-io:11.0.13
            org.slf4j:slf4j-api:2.0.11""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileRuntimeDependenciesJunit() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.junit.jupiter", "junit-jupiter", new VersionNumber(5, 9, 2)));
        var dependencies_compile = resolver.getDirectDependencies(compile, runtime);
        assertNotNull(dependencies_compile);
        assertEquals(3, dependencies_compile.size());
        assertEquals("""
            org.junit.jupiter:junit-jupiter-api:5.9.2
            org.junit.jupiter:junit-jupiter-params:5.9.2
            org.junit.jupiter:junit-jupiter-engine:5.9.2""", StringUtils.join(dependencies_compile, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileDependenciesSpringBoot() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.springframework.boot", "spring-boot-starter", new VersionNumber(3, 0, 4)));
        var dependencies = resolver.getDirectDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(6, dependencies.size());
        assertEquals("""
            org.springframework.boot:spring-boot:3.0.4
            org.springframework.boot:spring-boot-autoconfigure:3.0.4
            org.springframework.boot:spring-boot-starter-logging:3.0.4
            jakarta.annotation:jakarta.annotation-api:2.1.1
            org.springframework:spring-core:6.0.6
            org.yaml:snakeyaml:1.33""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileDependenciesMaven() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.apache.maven", "maven-core", new VersionNumber(3, 9, 0)));
        var dependencies = resolver.getDirectDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(26, dependencies.size());
        assertEquals("""
            org.apache.maven:maven-model:3.9.0
            org.apache.maven:maven-settings:3.9.0
            org.apache.maven:maven-settings-builder:3.9.0
            org.apache.maven:maven-builder-support:3.9.0
            org.apache.maven:maven-repository-metadata:3.9.0
            org.apache.maven:maven-artifact:3.9.0
            org.apache.maven:maven-plugin-api:3.9.0
            org.apache.maven:maven-model-builder:3.9.0
            org.apache.maven:maven-resolver-provider:3.9.0
            org.apache.maven.resolver:maven-resolver-impl:1.9.4
            org.apache.maven.resolver:maven-resolver-api:1.9.4
            org.apache.maven.resolver:maven-resolver-spi:1.9.4
            org.apache.maven.resolver:maven-resolver-util:1.9.4
            org.apache.maven.shared:maven-shared-utils:3.3.4
            org.eclipse.sisu:org.eclipse.sisu.plexus:0.3.5
            org.eclipse.sisu:org.eclipse.sisu.inject:0.3.5
            com.google.inject:guice:5.1.0
            com.google.guava:guava:30.1-jre
            com.google.guava:failureaccess:1.0.1
            javax.inject:javax.inject:1
            org.codehaus.plexus:plexus-utils:3.4.2
            org.codehaus.plexus:plexus-classworlds:2.6.0
            org.codehaus.plexus:plexus-interpolation:1.26
            org.codehaus.plexus:plexus-component-annotations:2.1.0
            org.apache.commons:commons-lang3:3.8.1
            org.slf4j:slf4j-api:1.7.36""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileDependenciesPlay() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.typesafe.play", "play_2.13", new VersionNumber(2, 8, 19)));
        var dependencies = resolver.getDirectDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(25, dependencies.size());
        assertEquals("""
            org.scala-lang:scala-library:2.13.10
            com.typesafe.play:build-link:2.8.19
            com.typesafe.play:play-streams_2.13:2.8.19
            com.typesafe.play:twirl-api_2.13:1.5.1
            org.slf4j:slf4j-api:1.7.36
            org.slf4j:jul-to-slf4j:1.7.36
            org.slf4j:jcl-over-slf4j:1.7.36
            com.typesafe.akka:akka-actor_2.13:2.6.20
            com.typesafe.akka:akka-actor-typed_2.13:2.6.20
            com.typesafe.akka:akka-slf4j_2.13:2.6.20
            com.typesafe.akka:akka-serialization-jackson_2.13:2.6.20
            com.fasterxml.jackson.core:jackson-core:2.11.4
            com.fasterxml.jackson.core:jackson-annotations:2.11.4
            com.fasterxml.jackson.datatype:jackson-datatype-jdk8:2.11.4
            com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.11.4
            com.fasterxml.jackson.core:jackson-databind:2.11.4
            com.typesafe.play:play-json_2.13:2.8.2
            com.google.guava:guava:30.1.1-jre
            io.jsonwebtoken:jjwt:0.9.1
            jakarta.xml.bind:jakarta.xml.bind-api:2.3.3
            jakarta.transaction:jakarta.transaction-api:1.3.3
            javax.inject:javax.inject:1
            org.scala-lang.modules:scala-java8-compat_2.13:1.0.2
            com.typesafe:ssl-config-core_2.13:0.4.3
            org.scala-lang.modules:scala-parser-combinators_2.13:1.1.2""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileDependenciesVaadin() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.vaadin", "vaadin", new VersionNumber(23, 3, 7)));
        var dependencies = resolver.getDirectDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(9, dependencies.size());
        assertEquals("""
            com.vaadin:vaadin-core:23.3.7
            com.vaadin:vaadin-board-flow:23.3.7
            com.vaadin:vaadin-charts-flow:23.3.7
            com.vaadin:vaadin-cookie-consent-flow:23.3.7
            com.vaadin:vaadin-crud-flow:23.3.7
            com.vaadin:vaadin-grid-pro-flow:23.3.7
            com.vaadin:vaadin-map-flow:23.3.7
            com.vaadin:vaadin-rich-text-editor-flow:23.3.7
            com.vaadin:collaboration-engine:5.3.0""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileRuntimeDependenciesBitly() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("net.thauvin.erik", "bitly-shorten", new VersionNumber(2, 0, 0)));
        var dependencies = resolver.getDirectDependencies(compile, runtime);
        assertNotNull(dependencies);
        assertEquals(6, dependencies.size());
        assertEquals("""
            org.jetbrains.kotlin:kotlin-stdlib:2.1.10
            org.jetbrains.kotlin:kotlin-stdlib-common:2.1.10
            org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.1.10
            com.squareup.okhttp3:okhttp:4.12.0
            com.squareup.okhttp3:logging-interceptor:4.12.0
            org.json:json:20250107""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileTransitiveDependenciesRIFE2() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.uwyn.rife2", "rife2"));
        var dependencies = resolver.getAllDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(1, dependencies.size());
        assertEquals("""
            com.uwyn.rife2:rife2""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileTransitiveDependenciesRIFE2Snapshot() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), List.of(getNextRepository(), RIFE2_SNAPSHOTS), new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 9, 1, "SNAPSHOT")));
        var dependencies = resolver.getAllDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(1, dependencies.size());
        assertEquals("""
            com.uwyn.rife2:rife2:1.9.1-SNAPSHOT""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileTransitiveDependenciesJetty() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var dependencies = resolver.getAllDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(6, dependencies.size());
        assertEquals("""
            org.eclipse.jetty:jetty-server:11.0.14
            org.eclipse.jetty.toolchain:jetty-jakarta-servlet-api:5.0.2
            org.eclipse.jetty:jetty-http:11.0.14
            org.eclipse.jetty:jetty-io:11.0.14
            org.slf4j:slf4j-api:2.0.5
            org.eclipse.jetty:jetty-util:11.0.14""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileTransitiveDependenciesJettyExclusion() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(),
            new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14))
                .exclude("org.slf4j", "slf4j-api"));
        var dependencies = resolver.getAllDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(5, dependencies.size());
        assertEquals("""
            org.eclipse.jetty:jetty-server:11.0.14
            org.eclipse.jetty.toolchain:jetty-jakarta-servlet-api:5.0.2
            org.eclipse.jetty:jetty-http:11.0.14
            org.eclipse.jetty:jetty-io:11.0.14
            org.eclipse.jetty:jetty-util:11.0.14""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileTransitiveDependenciesJettyFullGroupExclusion() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(),
            new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14))
                .exclude("org.eclipse.jetty", "*"));
        var dependencies = resolver.getAllDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(3, dependencies.size());
        assertEquals("""
            org.eclipse.jetty:jetty-server:11.0.14
            org.eclipse.jetty.toolchain:jetty-jakarta-servlet-api:5.0.2
            org.slf4j:slf4j-api:2.0.5""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileTransitiveDependenciesJettyFullArtifactExclusion() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(),
            new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14))
                .exclude("*", "jetty-http")
                .exclude("*", "slf4j-api"));
        var dependencies = resolver.getAllDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(4, dependencies.size());
        assertEquals("""
            org.eclipse.jetty:jetty-server:11.0.14
            org.eclipse.jetty.toolchain:jetty-jakarta-servlet-api:5.0.2
            org.eclipse.jetty:jetty-io:11.0.14
            org.eclipse.jetty:jetty-util:11.0.14""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileTransitiveDependenciesJettyFullExclusion() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(),
            new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14))
                .exclude("*", "*"));
        var dependencies = resolver.getAllDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(1, dependencies.size());
        assertEquals("""
            org.eclipse.jetty:jetty-server:11.0.14""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileTransitiveDependenciesJettyAndSlfj() {
        var dependencies = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14))).getAllDependencies(compile);
        var dependencies2 = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.slf4j", "slf4j-simple", new VersionNumber(2, 0, 6))).getAllDependencies(compile, runtime);
        assertNotNull(dependencies);
        assertNotNull(dependencies2);
        assertEquals(6, dependencies.size());
        assertEquals(2, dependencies2.size());
        dependencies.addAll(dependencies2);
        assertEquals(7, dependencies.size());
        assertEquals("""
            org.eclipse.jetty:jetty-server:11.0.14
            org.eclipse.jetty.toolchain:jetty-jakarta-servlet-api:5.0.2
            org.eclipse.jetty:jetty-http:11.0.14
            org.eclipse.jetty:jetty-io:11.0.14
            org.eclipse.jetty:jetty-util:11.0.14
            org.slf4j:slf4j-simple:2.0.6
            org.slf4j:slf4j-api:2.0.6""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileRuntimeTransitiveDependenciesJunit() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.junit.jupiter", "junit-jupiter", new VersionNumber(5, 9, 2)));
        var dependencies_compile = resolver.getAllDependencies(compile, runtime);
        assertNotNull(dependencies_compile);
        assertEquals(8, dependencies_compile.size());
        assertEquals("""
            org.junit.jupiter:junit-jupiter:5.9.2
            org.junit.jupiter:junit-jupiter-api:5.9.2
            org.junit.jupiter:junit-jupiter-params:5.9.2
            org.junit.jupiter:junit-jupiter-engine:5.9.2
            org.opentest4j:opentest4j:1.2.0
            org.junit.platform:junit-platform-commons:1.9.2
            org.apiguardian:apiguardian-api:1.1.2
            org.junit.platform:junit-platform-engine:1.9.2""", StringUtils.join(dependencies_compile, "\n"));
        var dependencies_runtime = resolver.getAllDependencies(runtime);
        assertNotNull(dependencies_runtime);
        assertEquals(2, dependencies_runtime.size());
        assertEquals("""
            org.junit.jupiter:junit-jupiter:5.9.2
            org.junit.jupiter:junit-jupiter-engine:5.9.2""", StringUtils.join(dependencies_runtime, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileTransitiveDependenciesSpringBoot() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.springframework.boot", "spring-boot-starter", new VersionNumber(3, 0, 4)));
        var dependencies = resolver.getAllDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(18, dependencies.size());
        assertEquals("""
            org.springframework.boot:spring-boot-starter:3.0.4
            org.springframework.boot:spring-boot:3.0.4
            org.springframework.boot:spring-boot-autoconfigure:3.0.4
            org.springframework.boot:spring-boot-starter-logging:3.0.4
            jakarta.annotation:jakarta.annotation-api:2.1.1
            org.springframework:spring-core:6.0.6
            org.yaml:snakeyaml:1.33
            org.springframework:spring-context:6.0.6
            ch.qos.logback:logback-classic:1.4.5
            org.apache.logging.log4j:log4j-to-slf4j:2.19.0
            org.slf4j:jul-to-slf4j:2.0.6
            org.springframework:spring-jcl:6.0.6
            org.springframework:spring-aop:6.0.6
            org.springframework:spring-beans:6.0.6
            org.springframework:spring-expression:6.0.6
            ch.qos.logback:logback-core:1.4.5
            org.slf4j:slf4j-api:2.0.4
            org.apache.logging.log4j:log4j-api:2.19.0""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileTransitiveDependenciesMaven() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.apache.maven", "maven-core", new VersionNumber(3, 9, 0)));
        var dependencies = resolver.getAllDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(32, dependencies.size());
        assertEquals("""
            org.apache.maven:maven-core:3.9.0
            org.apache.maven:maven-model:3.9.0
            org.apache.maven:maven-settings:3.9.0
            org.apache.maven:maven-settings-builder:3.9.0
            org.apache.maven:maven-builder-support:3.9.0
            org.apache.maven:maven-repository-metadata:3.9.0
            org.apache.maven:maven-artifact:3.9.0
            org.apache.maven:maven-plugin-api:3.9.0
            org.apache.maven:maven-model-builder:3.9.0
            org.apache.maven:maven-resolver-provider:3.9.0
            org.apache.maven.resolver:maven-resolver-impl:1.9.4
            org.apache.maven.resolver:maven-resolver-api:1.9.4
            org.apache.maven.resolver:maven-resolver-spi:1.9.4
            org.apache.maven.resolver:maven-resolver-util:1.9.4
            org.apache.maven.shared:maven-shared-utils:3.3.4
            org.eclipse.sisu:org.eclipse.sisu.plexus:0.3.5
            org.eclipse.sisu:org.eclipse.sisu.inject:0.3.5
            com.google.inject:guice:5.1.0
            com.google.guava:guava:30.1-jre
            com.google.guava:failureaccess:1.0.1
            javax.inject:javax.inject:1
            org.codehaus.plexus:plexus-utils:3.4.2
            org.codehaus.plexus:plexus-classworlds:2.6.0
            org.codehaus.plexus:plexus-interpolation:1.26
            org.codehaus.plexus:plexus-component-annotations:2.1.0
            org.apache.commons:commons-lang3:3.8.1
            org.slf4j:slf4j-api:1.7.36
            org.codehaus.plexus:plexus-sec-dispatcher:2.0
            org.apache.maven.resolver:maven-resolver-named-locks:1.9.4
            javax.annotation:javax.annotation-api:1.2
            aopalliance:aopalliance:1.0
            org.codehaus.plexus:plexus-cipher:2.0""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileTransitiveDependenciesPlay() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.typesafe.play", "play_2.13", new VersionNumber(2, 8, 19)));
        var dependencies = resolver.getAllDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(48, dependencies.size());
        assertEquals("""
            com.typesafe.play:play_2.13:2.8.19
            org.scala-lang:scala-library:2.13.10
            com.typesafe.play:build-link:2.8.19
            com.typesafe.play:play-streams_2.13:2.8.19
            com.typesafe.play:twirl-api_2.13:1.5.1
            org.slf4j:slf4j-api:1.7.36
            org.slf4j:jul-to-slf4j:1.7.36
            org.slf4j:jcl-over-slf4j:1.7.36
            com.typesafe.akka:akka-actor_2.13:2.6.20
            com.typesafe.akka:akka-actor-typed_2.13:2.6.20
            com.typesafe.akka:akka-slf4j_2.13:2.6.20
            com.typesafe.akka:akka-serialization-jackson_2.13:2.6.20
            com.fasterxml.jackson.core:jackson-core:2.11.4
            com.fasterxml.jackson.core:jackson-annotations:2.11.4
            com.fasterxml.jackson.datatype:jackson-datatype-jdk8:2.11.4
            com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.11.4
            com.fasterxml.jackson.core:jackson-databind:2.11.4
            com.typesafe.play:play-json_2.13:2.8.2
            com.google.guava:guava:30.1.1-jre
            io.jsonwebtoken:jjwt:0.9.1
            jakarta.xml.bind:jakarta.xml.bind-api:2.3.3
            jakarta.transaction:jakarta.transaction-api:1.3.3
            javax.inject:javax.inject:1
            org.scala-lang.modules:scala-java8-compat_2.13:1.0.2
            com.typesafe:ssl-config-core_2.13:0.4.3
            org.scala-lang.modules:scala-parser-combinators_2.13:1.1.2
            com.typesafe.play:play-exceptions:2.8.19
            org.reactivestreams:reactive-streams:1.0.3
            com.typesafe.akka:akka-stream_2.13:2.6.20
            org.scala-lang.modules:scala-xml_2.13:1.2.0
            com.typesafe:config:1.4.2
            com.fasterxml.jackson.module:jackson-module-parameter-names:2.11.4
            com.fasterxml.jackson.dataformat:jackson-dataformat-cbor:2.11.4
            com.fasterxml.jackson.module:jackson-module-scala_2.13:2.11.4
            org.lz4:lz4-java:1.8.0
            com.typesafe.play:play-functional_2.13:2.8.2
            org.scala-lang:scala-reflect:2.13.1
            joda-time:joda-time:2.10.5
            com.google.guava:failureaccess:1.0.1
            com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava
            com.google.code.findbugs:jsr305:3.0.2
            org.checkerframework:checker-qual:3.8.0
            com.google.errorprone:error_prone_annotations:2.5.1
            com.google.j2objc:j2objc-annotations:1.3
            jakarta.activation:jakarta.activation-api:1.2.2
            com.typesafe.akka:akka-protobuf-v3_2.13:2.6.20
            com.fasterxml.jackson.module:jackson-module-paranamer:2.11.4
            com.thoughtworks.paranamer:paranamer:2.8""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileTransitiveDependenciesVaadin() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("com.vaadin", "vaadin", new VersionNumber(23, 3, 7)));
        var dependencies = resolver.getAllDependencies(compile);
        assertNotNull(dependencies);
        assertEquals(88, dependencies.size());
        assertEquals("""
            com.vaadin:vaadin:23.3.7
            com.vaadin:vaadin-core:23.3.7
            com.vaadin:vaadin-board-flow:23.3.7
            com.vaadin:vaadin-charts-flow:23.3.7
            com.vaadin:vaadin-cookie-consent-flow:23.3.7
            com.vaadin:vaadin-crud-flow:23.3.7
            com.vaadin:vaadin-grid-pro-flow:23.3.7
            com.vaadin:vaadin-map-flow:23.3.7
            com.vaadin:vaadin-rich-text-editor-flow:23.3.7
            com.vaadin:collaboration-engine:5.3.0
            com.vaadin:flow-server:23.3.4
            com.vaadin:vaadin-dev-server:23.3.4
            com.vaadin:flow-lit-template:23.3.4
            com.vaadin:flow-polymer-template:23.3.4
            com.vaadin:flow-push:23.3.4
            com.vaadin:flow-client:23.3.4
            com.vaadin:flow-html-components:23.3.4
            com.vaadin:flow-data:23.3.4
            com.vaadin:flow-dnd:23.3.4
            com.vaadin:vaadin-lumo-theme:23.3.7
            com.vaadin:vaadin-material-theme:23.3.7
            com.vaadin:vaadin-accordion-flow:23.3.7
            com.vaadin:vaadin-avatar-flow:23.3.7
            com.vaadin:vaadin-button-flow:23.3.7
            com.vaadin:vaadin-checkbox-flow:23.3.7
            com.vaadin:vaadin-combo-box-flow:23.3.7
            com.vaadin:vaadin-confirm-dialog-flow:23.3.7
            com.vaadin:vaadin-custom-field-flow:23.3.7
            com.vaadin:vaadin-date-picker-flow:23.3.7
            com.vaadin:vaadin-date-time-picker-flow:23.3.7
            com.vaadin:vaadin-details-flow:23.3.7
            com.vaadin:vaadin-time-picker-flow:23.3.7
            com.vaadin:vaadin-select-flow:23.3.7
            com.vaadin:vaadin-dialog-flow:23.3.7
            com.vaadin:vaadin-form-layout-flow:23.3.7
            com.vaadin:vaadin-field-highlighter-flow:23.3.7
            com.vaadin:vaadin-grid-flow:23.3.7
            com.vaadin:vaadin-icons-flow:23.3.7
            com.vaadin:vaadin-iron-list-flow:23.3.7
            com.vaadin:vaadin-virtual-list-flow:23.3.7
            com.vaadin:vaadin-list-box-flow:23.3.7
            com.vaadin:vaadin-login-flow:23.3.7
            com.vaadin:vaadin-messages-flow:23.3.7
            com.vaadin:vaadin-ordered-layout-flow:23.3.7
            com.vaadin:vaadin-progress-bar-flow:23.3.7
            com.vaadin:vaadin-radio-button-flow:23.3.7
            com.vaadin:vaadin-renderer-flow:23.3.7
            com.vaadin:vaadin-split-layout-flow:23.3.7
            com.vaadin:vaadin-tabs-flow:23.3.7
            com.vaadin:vaadin-text-field-flow:23.3.7
            com.vaadin:vaadin-upload-flow:23.3.7
            com.vaadin:vaadin-notification-flow:23.3.7
            com.vaadin:vaadin-app-layout-flow:23.3.7
            com.vaadin:vaadin-context-menu-flow:23.3.7
            com.vaadin:vaadin-menu-bar-flow:23.3.7
            com.fasterxml.jackson.core:jackson-databind:2.14.1
            com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.14.1
            com.vaadin:license-checker:1.5.1
            com.vaadin.servletdetector:throw-if-servlet5:1.0.2
            org.slf4j:slf4j-api:1.7.36
            javax.annotation:javax.annotation-api:1.3.2
            com.vaadin.external.gwt:gwt-elemental:2.8.2.vaadin2
            commons-fileupload:commons-fileupload:1.4
            commons-io:commons-io:2.11.0
            com.fasterxml.jackson.core:jackson-core:2.14.1
            org.jsoup:jsoup:1.15.3
            com.helger:ph-css:6.5.0
            net.bytebuddy:byte-buddy:1.12.20
            com.vaadin.external:gentyref:1.2.0.vaadin1
            org.apache.commons:commons-compress:1.22
            org.apache.httpcomponents:httpclient:4.5.13
            commons-codec:commons-codec:1.15
            com.vaadin:open:8.5.0
            com.vaadin.external.atmosphere:atmosphere-runtime:2.7.3.slf4jvaadin4
            javax.validation:validation-api:2.0.1.Final
            org.webjars.npm:vaadin__vaadin-mobile-drag-drop:1.0.1
            org.webjars.npm:mobile-drag-drop:2.3.0-rc.2
            com.vaadin:vaadin-flow-components-base:23.3.7
            org.apache.commons:commons-lang3:3.12.0
            com.fasterxml.jackson.core:jackson-annotations:2.14.1
            com.github.oshi:oshi-core:6.1.6
            com.auth0:java-jwt:3.19.2
            com.helger.commons:ph-commons:10.1.6
            org.apache.httpcomponents:httpcore:4.4.13
            commons-logging:commons-logging:1.2
            net.java.dev.jna:jna:5.11.0
            net.java.dev.jna:jna-platform:5.11.0
            com.google.code.findbugs:jsr305:3.0.2""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileRuntimeTransitiveDependenciesBitly() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("net.thauvin.erik", "bitly-shorten", new VersionNumber(2, 0, 0)));
        var dependencies = resolver.getAllDependencies(compile, runtime);
        assertNotNull(dependencies);
        assertEquals(11, dependencies.size());
        assertEquals("""
            net.thauvin.erik:bitly-shorten:2.0.0
            org.jetbrains.kotlin:kotlin-stdlib:2.1.10
            org.jetbrains.kotlin:kotlin-stdlib-common:2.1.10
            org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.1.10
            com.squareup.okhttp3:okhttp:4.12.0
            com.squareup.okhttp3:logging-interceptor:4.12.0
            org.json:json:20250107
            org.jetbrains:annotations:13.0
            org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.1.10
            com.squareup.okio:okio:3.6.0
            com.squareup.okio:okio-jvm:3.6.0""", StringUtils.join(dependencies, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetCompileRuntimeTransitiveDependenciesMariaDb() {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.mariadb.jdbc", "mariadb-java-client", new VersionNumber(3, 1, 3)));
        var dependencies_compile = resolver.getAllDependencies(compile, runtime);
        assertNotNull(dependencies_compile);
        assertEquals(9, dependencies_compile.size());
        assertEquals("""
            org.mariadb.jdbc:mariadb-java-client:3.1.3
            com.github.waffle:waffle-jna:3.2.0
            net.java.dev.jna:jna:5.12.1
            net.java.dev.jna:jna-platform:5.12.1
            org.slf4j:jcl-over-slf4j:1.7.36
            org.slf4j:slf4j-api:1.7.36
            com.github.ben-manes.caffeine:caffeine:2.9.3
            org.checkerframework:checker-qual:3.23.0
            com.google.errorprone:error_prone_annotations:2.10.0""", StringUtils.join(dependencies_compile, "\n"));
        var dependencies_runtime = resolver.getAllDependencies(runtime);
        assertNotNull(dependencies_runtime);
        assertEquals(1, dependencies_runtime.size());
        assertEquals("""
            org.mariadb.jdbc:mariadb-java-client:3.1.3""", StringUtils.join(dependencies_runtime, "\n"));
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependency()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Dependency("com.uwyn.rife2", "rife2"));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertTrue(StringUtils.join(result, "\n").matches(StringUtils.replace("""
                %s:%scom/uwyn/rife2/rife2/.*/rife2-.*.jar"""
                    , "%s", repos.get(0).toString())));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(1, files.size());
            assertTrue(files.get(0).matches("rife2-.+\\.jar"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencySources()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Dependency("com.uwyn.rife2", "rife2"));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2, CLASSIFIER_SOURCES);
            assertTrue(StringUtils.join(result, "\n").matches(StringUtils.replace("""
                %s:%scom/uwyn/rife2/rife2/.*/rife2-.*.jar
                %s:%scom/uwyn/rife2/rife2/.*/rife2-.*-sources.jar""",
                    "%s", repos.get(0).toString())));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(2, files.size());
            assertTrue(files.get(0).matches("rife2-.+\\.jar"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencySourcesJavadoc()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Dependency("com.uwyn.rife2", "rife2"));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2, CLASSIFIER_SOURCES, CLASSIFIER_JAVADOC);
            assertTrue(StringUtils.join(result, "\n").matches(StringUtils.replace("""
                %s:%scom/uwyn/rife2/rife2/.*/rife2-.*.jar
                %s:%scom/uwyn/rife2/rife2/.*/rife2-.*-sources.jar
                %s:%scom/uwyn/rife2/rife2/.*/rife2-.*-javadoc.jar""", 
                    "%s", repos.get(0).toString())));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(3, files.size());
            assertTrue(files.get(0).matches("rife2-.+\\.jar"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencySnapshot()
    throws Exception {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), List.of(getNextRepository(), RIFE2_SNAPSHOTS), new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 9, 1, "SNAPSHOT")));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals("""
                https://repo.rife2.com/snapshots/:https://repo.rife2.com/snapshots/com/uwyn/rife2/rife2/1.9.1-SNAPSHOT/rife2-1.9.1-20241227.175755-4.jar""", StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(1, files.size());
            assertTrue(files.contains("rife2-1.9.1-20241227.175755-4.jar"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencySnapshotSources()
    throws Exception {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), List.of(getNextRepository(), RIFE2_SNAPSHOTS), new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 9, 1, "SNAPSHOT")));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2, CLASSIFIER_SOURCES);
            assertEquals("""
                https://repo.rife2.com/snapshots/:https://repo.rife2.com/snapshots/com/uwyn/rife2/rife2/1.9.1-SNAPSHOT/rife2-1.9.1-20241227.175755-4.jar
                https://repo.rife2.com/snapshots/:https://repo.rife2.com/snapshots/com/uwyn/rife2/rife2/1.9.1-SNAPSHOT/rife2-1.9.1-20241227.175755-4-sources.jar""", StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(2, files.size());
            assertTrue(files.contains("rife2-1.9.1-20241227.175755-4.jar"));
            assertTrue(files.contains("rife2-1.9.1-20241227.175755-4-sources.jar"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencySnapshotSourcesJavadoc()
    throws Exception {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), List.of(getNextRepository(), RIFE2_SNAPSHOTS), new Dependency("com.uwyn.rife2", "rife2", new VersionNumber(1, 9, 1, "SNAPSHOT")));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2, CLASSIFIER_SOURCES, CLASSIFIER_JAVADOC);
            assertEquals("""
                https://repo.rife2.com/snapshots/:https://repo.rife2.com/snapshots/com/uwyn/rife2/rife2/1.9.1-SNAPSHOT/rife2-1.9.1-20241227.175755-4.jar
                https://repo.rife2.com/snapshots/:https://repo.rife2.com/snapshots/com/uwyn/rife2/rife2/1.9.1-SNAPSHOT/rife2-1.9.1-20241227.175755-4-sources.jar
                https://repo.rife2.com/snapshots/:https://repo.rife2.com/snapshots/com/uwyn/rife2/rife2/1.9.1-SNAPSHOT/rife2-1.9.1-20241227.175755-4-javadoc.jar""", StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(3, files.size());
            assertTrue(files.contains("rife2-1.9.1-20241227.175755-4.jar"));
            assertTrue(files.contains("rife2-1.9.1-20241227.175755-4-javadoc.jar"));
            assertTrue(files.contains("rife2-1.9.1-20241227.175755-4-sources.jar"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencySourcesModule()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Module("com.uwyn.rife2", "rife2"));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2, CLASSIFIER_SOURCES);
            assertTrue(StringUtils.join(result, "\n").matches(StringUtils.replace("""
                %s:%scom/uwyn/rife2/rife2/.*/rife2-.*.jar
                %s:%scom/uwyn/rife2/rife2/.*/rife2-.*-sources.jar""",
                    "%s", repos.get(0).toString())));

            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            var files = FileUtils.getFileList(tmp2);
            assertEquals(2, files.size());
            assertTrue(files.get(0).matches("rife2-.+\\.jar"));
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencySourcesJavadocModule()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Module("com.uwyn.rife2", "rife2"));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2, CLASSIFIER_SOURCES, CLASSIFIER_JAVADOC);
            assertTrue(StringUtils.join(result, "\n").matches(StringUtils.replace("""
                %s:%scom/uwyn/rife2/rife2/.*/rife2-.*.jar
                %s:%scom/uwyn/rife2/rife2/.*/rife2-.*-sources.jar
                %s:%scom/uwyn/rife2/rife2/.*/rife2-.*-javadoc.jar""",
                    "%s", repos.get(0).toString())));

            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            var files = FileUtils.getFileList(tmp2);
            assertEquals(3, files.size());
            assertTrue(files.get(0).matches("rife2-.+\\.jar"));
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencySnapshotModule()
    throws Exception {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), List.of(getNextRepository(), RIFE2_SNAPSHOTS), new Module("com.uwyn.rife2", "rife2", new VersionNumber(1, 9, 1, "SNAPSHOT")));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals("""
                https://repo.rife2.com/snapshots/:https://repo.rife2.com/snapshots/com/uwyn/rife2/rife2/1.9.1-SNAPSHOT/rife2-1.9.1-20241227.175755-4.jar""", StringUtils.join(result, "\n"));

            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            var files = FileUtils.getFileList(tmp2);
            assertEquals(1, files.size());
            assertTrue(files.contains("rife2-1.9.1-20241227.175755-4.jar"));
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencySnapshotSourcesModule()
    throws Exception {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), List.of(getNextRepository(), RIFE2_SNAPSHOTS), new Module("com.uwyn.rife2", "rife2", new VersionNumber(1, 9, 1, "SNAPSHOT")));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2, CLASSIFIER_SOURCES);
            assertEquals("""
                https://repo.rife2.com/snapshots/:https://repo.rife2.com/snapshots/com/uwyn/rife2/rife2/1.9.1-SNAPSHOT/rife2-1.9.1-20241227.175755-4.jar
                https://repo.rife2.com/snapshots/:https://repo.rife2.com/snapshots/com/uwyn/rife2/rife2/1.9.1-SNAPSHOT/rife2-1.9.1-20241227.175755-4-sources.jar""", StringUtils.join(result, "\n"));

            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            var files = FileUtils.getFileList(tmp2);
            assertEquals(2, files.size());
            assertTrue(files.contains("rife2-1.9.1-20241227.175755-4.jar"));
            assertTrue(files.contains("rife2-1.9.1-20241227.175755-4-sources.jar"));
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencySnapshotSourcesJavadocModule()
    throws Exception {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), List.of(CENTRAL_SNAPSHOTS, RIFE2_SNAPSHOTS), new Module("com.uwyn.rife2", "rife2", new VersionNumber(1, 9, 1, "SNAPSHOT")));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2, CLASSIFIER_SOURCES, CLASSIFIER_JAVADOC);
            assertEquals("""
                https://repo.rife2.com/snapshots/:https://repo.rife2.com/snapshots/com/uwyn/rife2/rife2/1.9.1-SNAPSHOT/rife2-1.9.1-20241227.175755-4.jar
                https://repo.rife2.com/snapshots/:https://repo.rife2.com/snapshots/com/uwyn/rife2/rife2/1.9.1-SNAPSHOT/rife2-1.9.1-20241227.175755-4-sources.jar
                https://repo.rife2.com/snapshots/:https://repo.rife2.com/snapshots/com/uwyn/rife2/rife2/1.9.1-SNAPSHOT/rife2-1.9.1-20241227.175755-4-javadoc.jar""", StringUtils.join(result, "\n"));

            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            var files = FileUtils.getFileList(tmp2);
            assertEquals(3, files.size());
            assertTrue(files.contains("rife2-1.9.1-20241227.175755-4.jar"));
            assertTrue(files.contains("rife2-1.9.1-20241227.175755-4-javadoc.jar"));
            assertTrue(files.contains("rife2-1.9.1-20241227.175755-4-sources.jar"));
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyJetty()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%sorg/eclipse/jetty/jetty-server/11.0.14/jetty-server-11.0.14.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.14/jetty-http-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.14/jetty-io-11.0.14.jar
                %s:%sorg/slf4j/slf4j-api/2.0.5/slf4j-api-2.0.5.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.14/jetty-util-11.0.14.jar""",
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(6, files.size());
            Collections.sort(files);
            assertEquals("""
                jetty-http-11.0.14.jar
                jetty-io-11.0.14.jar
                jetty-jakarta-servlet-api-5.0.2.jar
                jetty-server-11.0.14.jar
                jetty-util-11.0.14.jar
                slf4j-api-2.0.5.jar""", StringUtils.join(files, "\n"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyJettyModule()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Module("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%sorg/eclipse/jetty/jetty-server/11.0.14/jetty-server-11.0.14.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.14/jetty-http-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.14/jetty-io-11.0.14.jar
                %s:%sorg/slf4j/slf4j-api/2.0.5/slf4j-api-2.0.5.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.14/jetty-util-11.0.14.jar""",
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            assertTrue(FileUtils.getFileList(tmp1).isEmpty())
            ;
            var files = FileUtils.getFileList(tmp2);
            assertEquals(6, files.size());
            Collections.sort(files);
            assertEquals("""
                jetty-http-11.0.14.jar
                jetty-io-11.0.14.jar
                jetty-jakarta-servlet-api-5.0.2.jar
                jetty-server-11.0.14.jar
                jetty-util-11.0.14.jar
                slf4j-api-2.0.5.jar""", StringUtils.join(files, "\n"));
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencySwagger()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Dependency("io.swagger.core.v3", "swagger-core", new VersionNumber(2,2,27)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%sio/swagger/core/v3/swagger-core/2.2.27/swagger-core-2.2.27.jar
                %s:%sjakarta/xml/bind/jakarta.xml.bind-api/2.3.3/jakarta.xml.bind-api-2.3.3.jar
                %s:%sorg/apache/commons/commons-lang3/3.17.0/commons-lang3-3.17.0.jar
                %s:%sorg/slf4j/slf4j-api/2.0.9/slf4j-api-2.0.9.jar
                %s:%scom/fasterxml/jackson/core/jackson-annotations/2.16.2/jackson-annotations-2.16.2.jar
                %s:%scom/fasterxml/jackson/core/jackson-databind/2.16.2/jackson-databind-2.16.2.jar
                %s:%scom/fasterxml/jackson/dataformat/jackson-dataformat-yaml/2.16.2/jackson-dataformat-yaml-2.16.2.jar
                %s:%scom/fasterxml/jackson/datatype/jackson-datatype-jsr310/2.16.2/jackson-datatype-jsr310-2.16.2.jar
                %s:%sio/swagger/core/v3/swagger-annotations/2.2.27/swagger-annotations-2.2.27.jar
                %s:%sorg/yaml/snakeyaml/2.3/snakeyaml-2.3.jar
                %s:%sio/swagger/core/v3/swagger-models/2.2.27/swagger-models-2.2.27.jar
                %s:%sjakarta/validation/jakarta.validation-api/2.0.2/jakarta.validation-api-2.0.2.jar
                %s:%sjakarta/activation/jakarta.activation-api/1.2.2/jakarta.activation-api-1.2.2.jar
                %s:%scom/fasterxml/jackson/core/jackson-core/2.16.2/jackson-core-2.16.2.jar""",
                    "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(14, files.size());
            Collections.sort(files);
            assertEquals("""
                commons-lang3-3.17.0.jar
                jackson-annotations-2.16.2.jar
                jackson-core-2.16.2.jar
                jackson-databind-2.16.2.jar
                jackson-dataformat-yaml-2.16.2.jar
                jackson-datatype-jsr310-2.16.2.jar
                jakarta.activation-api-1.2.2.jar
                jakarta.validation-api-2.0.2.jar
                jakarta.xml.bind-api-2.3.3.jar
                slf4j-api-2.0.9.jar
                snakeyaml-2.3.jar
                swagger-annotations-2.2.27.jar
                swagger-core-2.2.27.jar
                swagger-models-2.2.27.jar""", StringUtils.join(files, "\n"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyGoogleApi()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Dependency("com.google.apis", "google-api-services-youtube", new VersionGeneric("v3-rev20240514-2.0.0")));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%scom/google/apis/google-api-services-youtube/v3-rev20240514-2.0.0/google-api-services-youtube-v3-rev20240514-2.0.0.jar
                %s:%scom/google/api-client/google-api-client/2.5.0/google-api-client-2.5.0.jar
                %s:%scommons-codec/commons-codec/1.17.0/commons-codec-1.17.0.jar
                %s:%scom/google/oauth-client/google-oauth-client/1.35.0/google-oauth-client-1.35.0.jar
                %s:%scom/google/auth/google-auth-library-credentials/1.23.0/google-auth-library-credentials-1.23.0.jar
                %s:%scom/google/auth/google-auth-library-oauth2-http/1.23.0/google-auth-library-oauth2-http-1.23.0.jar
                %s:%scom/google/http-client/google-http-client-gson/1.44.1/google-http-client-gson-1.44.1.jar
                %s:%scom/google/guava/guava/33.2.0-jre/guava-33.2.0-jre.jar
                %s:%scom/google/http-client/google-http-client-apache-v2/1.44.1/google-http-client-apache-v2-1.44.1.jar
                %s:%sorg/apache/httpcomponents/httpcore/4.4.16/httpcore-4.4.16.jar
                %s:%sorg/apache/httpcomponents/httpclient/4.5.14/httpclient-4.5.14.jar
                %s:%scom/google/http-client/google-http-client/1.44.1/google-http-client-1.44.1.jar
                %s:%scom/google/auto/value/auto-value-annotations/1.10.4/auto-value-annotations-1.10.4.jar
                %s:%scom/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar
                %s:%scom/google/errorprone/error_prone_annotations/2.18.0/error_prone_annotations-2.18.0.jar
                %s:%scom/google/code/gson/gson/2.10.1/gson-2.10.1.jar
                %s:%scom/google/guava/failureaccess/1.0.2/failureaccess-1.0.2.jar
                %s:%scom/google/guava/listenablefuture/9999.0-empty-to-avoid-conflict-with-guava/listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar
                %s:%sorg/checkerframework/checker-qual/3.42.0/checker-qual-3.42.0.jar
                %s:%scom/google/j2objc/j2objc-annotations/3.0.0/j2objc-annotations-3.0.0.jar
                %s:%scommons-logging/commons-logging/1.2/commons-logging-1.2.jar
                %s:%sio/grpc/grpc-context/1.60.1/grpc-context-1.60.1.jar
                %s:%sio/opencensus/opencensus-api/0.31.1/opencensus-api-0.31.1.jar
                %s:%sio/opencensus/opencensus-contrib-http-util/0.31.1/opencensus-contrib-http-util-0.31.1.jar"""
                    , "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(24, files.size());
            Collections.sort(files);
            assertEquals("""
                auto-value-annotations-1.10.4.jar
                checker-qual-3.42.0.jar
                commons-codec-1.17.0.jar
                commons-logging-1.2.jar
                error_prone_annotations-2.18.0.jar
                failureaccess-1.0.2.jar
                google-api-client-2.5.0.jar
                google-api-services-youtube-v3-rev20240514-2.0.0.jar
                google-auth-library-credentials-1.23.0.jar
                google-auth-library-oauth2-http-1.23.0.jar
                google-http-client-1.44.1.jar
                google-http-client-apache-v2-1.44.1.jar
                google-http-client-gson-1.44.1.jar
                google-oauth-client-1.35.0.jar
                grpc-context-1.60.1.jar
                gson-2.10.1.jar
                guava-33.2.0-jre.jar
                httpclient-4.5.14.jar
                httpcore-4.4.16.jar
                j2objc-annotations-3.0.0.jar
                jsr305-3.0.2.jar
                listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar
                opencensus-api-0.31.1.jar
                opencensus-contrib-http-util-0.31.1.jar""", StringUtils.join(files, "\n"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyGoogleApiModule()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Module("com.google.apis", "google-api-services-youtube", new VersionGeneric("v3-rev20240514-2.0.0")));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%scom/google/apis/google-api-services-youtube/v3-rev20240514-2.0.0/google-api-services-youtube-v3-rev20240514-2.0.0.jar
                %s:%scom/google/api-client/google-api-client/2.5.0/google-api-client-2.5.0.jar
                %s:%scommons-codec/commons-codec/1.17.0/commons-codec-1.17.0.jar
                %s:%scom/google/oauth-client/google-oauth-client/1.35.0/google-oauth-client-1.35.0.jar
                %s:%scom/google/auth/google-auth-library-credentials/1.23.0/google-auth-library-credentials-1.23.0.jar
                %s:%scom/google/auth/google-auth-library-oauth2-http/1.23.0/google-auth-library-oauth2-http-1.23.0.jar
                %s:%scom/google/http-client/google-http-client-gson/1.44.1/google-http-client-gson-1.44.1.jar
                %s:%scom/google/guava/guava/33.2.0-jre/guava-33.2.0-jre.jar
                %s:%scom/google/http-client/google-http-client-apache-v2/1.44.1/google-http-client-apache-v2-1.44.1.jar
                %s:%sorg/apache/httpcomponents/httpcore/4.4.16/httpcore-4.4.16.jar
                %s:%sorg/apache/httpcomponents/httpclient/4.5.14/httpclient-4.5.14.jar
                %s:%scom/google/http-client/google-http-client/1.44.1/google-http-client-1.44.1.jar
                %s:%scom/google/auto/value/auto-value-annotations/1.10.4/auto-value-annotations-1.10.4.jar
                %s:%scom/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar
                %s:%scom/google/errorprone/error_prone_annotations/2.18.0/error_prone_annotations-2.18.0.jar
                %s:%scom/google/code/gson/gson/2.10.1/gson-2.10.1.jar
                %s:%scom/google/guava/failureaccess/1.0.2/failureaccess-1.0.2.jar
                %s:%scom/google/guava/listenablefuture/9999.0-empty-to-avoid-conflict-with-guava/listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar
                %s:%sorg/checkerframework/checker-qual/3.42.0/checker-qual-3.42.0.jar
                %s:%scom/google/j2objc/j2objc-annotations/3.0.0/j2objc-annotations-3.0.0.jar
                %s:%scommons-logging/commons-logging/1.2/commons-logging-1.2.jar
                %s:%sio/grpc/grpc-context/1.60.1/grpc-context-1.60.1.jar
                %s:%sio/opencensus/opencensus-api/0.31.1/opencensus-api-0.31.1.jar
                %s:%sio/opencensus/opencensus-contrib-http-util/0.31.1/opencensus-contrib-http-util-0.31.1.jar""",
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            var files = FileUtils.getFileList(tmp2);
            assertEquals(24, files.size());
            Collections.sort(files);
            assertEquals("""
                auto-value-annotations-1.10.4.jar
                checker-qual-3.42.0.jar
                commons-codec-1.17.0.jar
                commons-logging-1.2.jar
                error_prone_annotations-2.18.0.jar
                failureaccess-1.0.2.jar
                google-api-client-2.5.0.jar
                google-api-services-youtube-v3-rev20240514-2.0.0.jar
                google-auth-library-credentials-1.23.0.jar
                google-auth-library-oauth2-http-1.23.0.jar
                google-http-client-1.44.1.jar
                google-http-client-apache-v2-1.44.1.jar
                google-http-client-gson-1.44.1.jar
                google-oauth-client-1.35.0.jar
                grpc-context-1.60.1.jar
                gson-2.10.1.jar
                guava-33.2.0-jre.jar
                httpclient-4.5.14.jar
                httpcore-4.4.16.jar
                j2objc-annotations-3.0.0.jar
                jsr305-3.0.2.jar
                listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar
                opencensus-api-0.31.1.jar
                opencensus-contrib-http-util-0.31.1.jar""", StringUtils.join(files, "\n"));
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyJettyOverriddenVersions()
    throws Exception {
        var repos = getNextRepositories();
        var resolution = new VersionResolution(new HierarchicalProperties()
            .put(PROPERTY_OVERRIDE_PREFIX, "org.slf4j:slf4j-api:2.0.11")
            .put(PROPERTY_OVERRIDE_PREFIX + "1", "org.eclipse.jetty:jetty-io:11.0.13")
            .put(PROPERTY_OVERRIDE_PREFIX + "2", "org.eclipse.jetty:jetty-server:11.0.15"));
        var resolver = new DependencyResolver(resolution, ArtifactRetriever.instance(), repos, new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(resolution, ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%sorg/eclipse/jetty/jetty-server/11.0.15/jetty-server-11.0.15.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.15/jetty-http-11.0.15.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.13/jetty-io-11.0.13.jar
                %s:%sorg/slf4j/slf4j-api/2.0.11/slf4j-api-2.0.11.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.15/jetty-util-11.0.15.jar""",
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(6, files.size());
            Collections.sort(files);
            assertEquals("""
                jetty-http-11.0.15.jar
                jetty-io-11.0.13.jar
                jetty-jakarta-servlet-api-5.0.2.jar
                jetty-server-11.0.15.jar
                jetty-util-11.0.15.jar
                slf4j-api-2.0.11.jar""", StringUtils.join(files, "\n"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyJettyOverriddenVersionsModule()
    throws Exception {
        var repos = getNextRepositories();
        var resolution = new VersionResolution(new HierarchicalProperties()
            .put(PROPERTY_OVERRIDE_PREFIX, "org.slf4j:slf4j-api:2.0.11")
            .put(PROPERTY_OVERRIDE_PREFIX + "1", "org.eclipse.jetty:jetty-io:11.0.13")
            .put(PROPERTY_OVERRIDE_PREFIX + "2", "org.eclipse.jetty:jetty-server:11.0.15"));
        var resolver = new DependencyResolver(resolution, ArtifactRetriever.instance(), repos, new Module("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(resolution, ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%sorg/eclipse/jetty/jetty-server/11.0.15/jetty-server-11.0.15.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.15/jetty-http-11.0.15.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.13/jetty-io-11.0.13.jar
                %s:%sorg/slf4j/slf4j-api/2.0.11/slf4j-api-2.0.11.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.15/jetty-util-11.0.15.jar""",
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            var files = FileUtils.getFileList(tmp2);
            assertEquals(6, files.size());
            Collections.sort(files);
            assertEquals("""
                jetty-http-11.0.15.jar
                jetty-io-11.0.13.jar
                jetty-jakarta-servlet-api-5.0.2.jar
                jetty-server-11.0.15.jar
                jetty-util-11.0.15.jar
                slf4j-api-2.0.11.jar""", StringUtils.join(files, "\n"));
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyJettySources()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2, CLASSIFIER_SOURCES);
            assertEquals(StringUtils.replace("""
                %s:%sorg/eclipse/jetty/jetty-server/11.0.14/jetty-server-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-server/11.0.14/jetty-server-11.0.14-sources.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2-sources.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.14/jetty-http-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.14/jetty-http-11.0.14-sources.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.14/jetty-io-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.14/jetty-io-11.0.14-sources.jar
                %s:%sorg/slf4j/slf4j-api/2.0.5/slf4j-api-2.0.5.jar
                %s:%sorg/slf4j/slf4j-api/2.0.5/slf4j-api-2.0.5-sources.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.14/jetty-util-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.14/jetty-util-11.0.14-sources.jar""",
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(12, files.size());
            Collections.sort(files);
            assertEquals("""
                jetty-http-11.0.14-sources.jar
                jetty-http-11.0.14.jar
                jetty-io-11.0.14-sources.jar
                jetty-io-11.0.14.jar
                jetty-jakarta-servlet-api-5.0.2-sources.jar
                jetty-jakarta-servlet-api-5.0.2.jar
                jetty-server-11.0.14-sources.jar
                jetty-server-11.0.14.jar
                jetty-util-11.0.14-sources.jar
                jetty-util-11.0.14.jar
                slf4j-api-2.0.5-sources.jar
                slf4j-api-2.0.5.jar""", StringUtils.join(files, "\n"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyJettySourcesModule()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Module("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2, CLASSIFIER_SOURCES);
            assertEquals(StringUtils.replace("""
                %s:%sorg/eclipse/jetty/jetty-server/11.0.14/jetty-server-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-server/11.0.14/jetty-server-11.0.14-sources.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2-sources.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.14/jetty-http-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.14/jetty-http-11.0.14-sources.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.14/jetty-io-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.14/jetty-io-11.0.14-sources.jar
                %s:%sorg/slf4j/slf4j-api/2.0.5/slf4j-api-2.0.5.jar
                %s:%sorg/slf4j/slf4j-api/2.0.5/slf4j-api-2.0.5-sources.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.14/jetty-util-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.14/jetty-util-11.0.14-sources.jar""",
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            var files = FileUtils.getFileList(tmp2);
            assertEquals(12, files.size());
            Collections.sort(files);
            assertEquals("""
                jetty-http-11.0.14-sources.jar
                jetty-http-11.0.14.jar
                jetty-io-11.0.14-sources.jar
                jetty-io-11.0.14.jar
                jetty-jakarta-servlet-api-5.0.2-sources.jar
                jetty-jakarta-servlet-api-5.0.2.jar
                jetty-server-11.0.14-sources.jar
                jetty-server-11.0.14.jar
                jetty-util-11.0.14-sources.jar
                jetty-util-11.0.14.jar
                slf4j-api-2.0.5-sources.jar
                slf4j-api-2.0.5.jar""", StringUtils.join(files, "\n"));
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyJettySourcesJavadoc()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2, CLASSIFIER_SOURCES, CLASSIFIER_JAVADOC);
            assertEquals(StringUtils.replace("""
                %s:%sorg/eclipse/jetty/jetty-server/11.0.14/jetty-server-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-server/11.0.14/jetty-server-11.0.14-sources.jar
                %s:%sorg/eclipse/jetty/jetty-server/11.0.14/jetty-server-11.0.14-javadoc.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2-sources.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2-javadoc.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.14/jetty-http-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.14/jetty-http-11.0.14-sources.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.14/jetty-http-11.0.14-javadoc.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.14/jetty-io-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.14/jetty-io-11.0.14-sources.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.14/jetty-io-11.0.14-javadoc.jar
                %s:%sorg/slf4j/slf4j-api/2.0.5/slf4j-api-2.0.5.jar
                %s:%sorg/slf4j/slf4j-api/2.0.5/slf4j-api-2.0.5-sources.jar
                %s:%sorg/slf4j/slf4j-api/2.0.5/slf4j-api-2.0.5-javadoc.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.14/jetty-util-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.14/jetty-util-11.0.14-sources.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.14/jetty-util-11.0.14-javadoc.jar""",
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(18, files.size());
            Collections.sort(files);
            assertEquals("""
                jetty-http-11.0.14-javadoc.jar
                jetty-http-11.0.14-sources.jar
                jetty-http-11.0.14.jar
                jetty-io-11.0.14-javadoc.jar
                jetty-io-11.0.14-sources.jar
                jetty-io-11.0.14.jar
                jetty-jakarta-servlet-api-5.0.2-javadoc.jar
                jetty-jakarta-servlet-api-5.0.2-sources.jar
                jetty-jakarta-servlet-api-5.0.2.jar
                jetty-server-11.0.14-javadoc.jar
                jetty-server-11.0.14-sources.jar
                jetty-server-11.0.14.jar
                jetty-util-11.0.14-javadoc.jar
                jetty-util-11.0.14-sources.jar
                jetty-util-11.0.14.jar
                slf4j-api-2.0.5-javadoc.jar
                slf4j-api-2.0.5-sources.jar
                slf4j-api-2.0.5.jar""", StringUtils.join(files, "\n"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyJettySourcesJavadocModule()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Module("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2, CLASSIFIER_SOURCES, CLASSIFIER_JAVADOC);
            assertEquals(StringUtils.replace("""
                %s:%sorg/eclipse/jetty/jetty-server/11.0.14/jetty-server-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-server/11.0.14/jetty-server-11.0.14-sources.jar
                %s:%sorg/eclipse/jetty/jetty-server/11.0.14/jetty-server-11.0.14-javadoc.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2-sources.jar
                %s:%sorg/eclipse/jetty/toolchain/jetty-jakarta-servlet-api/5.0.2/jetty-jakarta-servlet-api-5.0.2-javadoc.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.14/jetty-http-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.14/jetty-http-11.0.14-sources.jar
                %s:%sorg/eclipse/jetty/jetty-http/11.0.14/jetty-http-11.0.14-javadoc.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.14/jetty-io-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.14/jetty-io-11.0.14-sources.jar
                %s:%sorg/eclipse/jetty/jetty-io/11.0.14/jetty-io-11.0.14-javadoc.jar
                %s:%sorg/slf4j/slf4j-api/2.0.5/slf4j-api-2.0.5.jar
                %s:%sorg/slf4j/slf4j-api/2.0.5/slf4j-api-2.0.5-sources.jar
                %s:%sorg/slf4j/slf4j-api/2.0.5/slf4j-api-2.0.5-javadoc.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.14/jetty-util-11.0.14.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.14/jetty-util-11.0.14-sources.jar
                %s:%sorg/eclipse/jetty/jetty-util/11.0.14/jetty-util-11.0.14-javadoc.jar""",
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            var files = FileUtils.getFileList(tmp2);
            assertEquals(18, files.size());
            Collections.sort(files);
            assertEquals("""
                jetty-http-11.0.14-javadoc.jar
                jetty-http-11.0.14-sources.jar
                jetty-http-11.0.14.jar
                jetty-io-11.0.14-javadoc.jar
                jetty-io-11.0.14-sources.jar
                jetty-io-11.0.14.jar
                jetty-jakarta-servlet-api-5.0.2-javadoc.jar
                jetty-jakarta-servlet-api-5.0.2-sources.jar
                jetty-jakarta-servlet-api-5.0.2.jar
                jetty-server-11.0.14-javadoc.jar
                jetty-server-11.0.14-sources.jar
                jetty-server-11.0.14.jar
                jetty-util-11.0.14-javadoc.jar
                jetty-util-11.0.14-sources.jar
                jetty-util-11.0.14.jar
                slf4j-api-2.0.5-javadoc.jar
                slf4j-api-2.0.5-sources.jar
                slf4j-api-2.0.5.jar""", StringUtils.join(files, "\n"));
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependenciesJunit()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos , new Dependency("org.junit.jupiter", "junit-jupiter", new VersionNumber(5, 9, 2)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile, runtime).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%sorg/junit/jupiter/junit-jupiter/5.9.2/junit-jupiter-5.9.2.jar
                %s:%sorg/junit/jupiter/junit-jupiter-api/5.9.2/junit-jupiter-api-5.9.2.jar
                %s:%sorg/junit/jupiter/junit-jupiter-params/5.9.2/junit-jupiter-params-5.9.2.jar
                %s:%sorg/junit/jupiter/junit-jupiter-engine/5.9.2/junit-jupiter-engine-5.9.2.jar
                %s:%sorg/opentest4j/opentest4j/1.2.0/opentest4j-1.2.0.jar
                %s:%sorg/junit/platform/junit-platform-commons/1.9.2/junit-platform-commons-1.9.2.jar
                %s:%sorg/apiguardian/apiguardian-api/1.1.2/apiguardian-api-1.1.2.jar
                %s:%sorg/junit/platform/junit-platform-engine/1.9.2/junit-platform-engine-1.9.2.jar""",
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(8, files.size());
            Collections.sort(files);
            assertEquals("""
                apiguardian-api-1.1.2.jar
                junit-jupiter-5.9.2.jar
                junit-jupiter-api-5.9.2.jar
                junit-jupiter-engine-5.9.2.jar
                junit-jupiter-params-5.9.2.jar
                junit-platform-commons-1.9.2.jar
                junit-platform-engine-1.9.2.jar
                opentest4j-1.2.0.jar""", StringUtils.join(files, "\n"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencySpringBoot()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Dependency("org.springframework.boot", "spring-boot-starter", new VersionNumber(3, 0, 4)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%sorg/springframework/boot/spring-boot-starter/3.0.4/spring-boot-starter-3.0.4.jar
                %s:%sorg/springframework/boot/spring-boot/3.0.4/spring-boot-3.0.4.jar
                %s:%sorg/springframework/boot/spring-boot-autoconfigure/3.0.4/spring-boot-autoconfigure-3.0.4.jar
                %s:%sorg/springframework/boot/spring-boot-starter-logging/3.0.4/spring-boot-starter-logging-3.0.4.jar
                %s:%sjakarta/annotation/jakarta.annotation-api/2.1.1/jakarta.annotation-api-2.1.1.jar
                %s:%sorg/springframework/spring-core/6.0.6/spring-core-6.0.6.jar
                %s:%sorg/yaml/snakeyaml/1.33/snakeyaml-1.33.jar
                %s:%sorg/springframework/spring-context/6.0.6/spring-context-6.0.6.jar
                %s:%sch/qos/logback/logback-classic/1.4.5/logback-classic-1.4.5.jar
                %s:%sorg/apache/logging/log4j/log4j-to-slf4j/2.19.0/log4j-to-slf4j-2.19.0.jar
                %s:%sorg/slf4j/jul-to-slf4j/2.0.6/jul-to-slf4j-2.0.6.jar
                %s:%sorg/springframework/spring-jcl/6.0.6/spring-jcl-6.0.6.jar
                %s:%sorg/springframework/spring-aop/6.0.6/spring-aop-6.0.6.jar
                %s:%sorg/springframework/spring-beans/6.0.6/spring-beans-6.0.6.jar
                %s:%sorg/springframework/spring-expression/6.0.6/spring-expression-6.0.6.jar
                %s:%sch/qos/logback/logback-core/1.4.5/logback-core-1.4.5.jar
                %s:%sorg/slf4j/slf4j-api/2.0.4/slf4j-api-2.0.4.jar
                %s:%sorg/apache/logging/log4j/log4j-api/2.19.0/log4j-api-2.19.0.jar""", 
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(18, files.size());
            Collections.sort(files);
            assertEquals("""
                jakarta.annotation-api-2.1.1.jar
                jul-to-slf4j-2.0.6.jar
                log4j-api-2.19.0.jar
                log4j-to-slf4j-2.19.0.jar
                logback-classic-1.4.5.jar
                logback-core-1.4.5.jar
                slf4j-api-2.0.4.jar
                snakeyaml-1.33.jar
                spring-aop-6.0.6.jar
                spring-beans-6.0.6.jar
                spring-boot-3.0.4.jar
                spring-boot-autoconfigure-3.0.4.jar
                spring-boot-starter-3.0.4.jar
                spring-boot-starter-logging-3.0.4.jar
                spring-context-6.0.6.jar
                spring-core-6.0.6.jar
                spring-expression-6.0.6.jar
                spring-jcl-6.0.6.jar""", StringUtils.join(files, "\n"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyMaven()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Dependency("org.apache.maven", "maven-core", new VersionNumber(3, 9, 0)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%sorg/apache/maven/maven-core/3.9.0/maven-core-3.9.0.jar
                %s:%sorg/apache/maven/maven-model/3.9.0/maven-model-3.9.0.jar
                %s:%sorg/apache/maven/maven-settings/3.9.0/maven-settings-3.9.0.jar
                %s:%sorg/apache/maven/maven-settings-builder/3.9.0/maven-settings-builder-3.9.0.jar
                %s:%sorg/apache/maven/maven-builder-support/3.9.0/maven-builder-support-3.9.0.jar
                %s:%sorg/apache/maven/maven-repository-metadata/3.9.0/maven-repository-metadata-3.9.0.jar
                %s:%sorg/apache/maven/maven-artifact/3.9.0/maven-artifact-3.9.0.jar
                %s:%sorg/apache/maven/maven-plugin-api/3.9.0/maven-plugin-api-3.9.0.jar
                %s:%sorg/apache/maven/maven-model-builder/3.9.0/maven-model-builder-3.9.0.jar
                %s:%sorg/apache/maven/maven-resolver-provider/3.9.0/maven-resolver-provider-3.9.0.jar
                %s:%sorg/apache/maven/resolver/maven-resolver-impl/1.9.4/maven-resolver-impl-1.9.4.jar
                %s:%sorg/apache/maven/resolver/maven-resolver-api/1.9.4/maven-resolver-api-1.9.4.jar
                %s:%sorg/apache/maven/resolver/maven-resolver-spi/1.9.4/maven-resolver-spi-1.9.4.jar
                %s:%sorg/apache/maven/resolver/maven-resolver-util/1.9.4/maven-resolver-util-1.9.4.jar
                %s:%sorg/apache/maven/shared/maven-shared-utils/3.3.4/maven-shared-utils-3.3.4.jar
                %s:%sorg/eclipse/sisu/org.eclipse.sisu.plexus/0.3.5/org.eclipse.sisu.plexus-0.3.5.jar
                %s:%sorg/eclipse/sisu/org.eclipse.sisu.inject/0.3.5/org.eclipse.sisu.inject-0.3.5.jar
                %s:%scom/google/inject/guice/5.1.0/guice-5.1.0.jar
                %s:%scom/google/guava/guava/30.1-jre/guava-30.1-jre.jar
                %s:%scom/google/guava/failureaccess/1.0.1/failureaccess-1.0.1.jar
                %s:%sjavax/inject/javax.inject/1/javax.inject-1.jar
                %s:%sorg/codehaus/plexus/plexus-utils/3.4.2/plexus-utils-3.4.2.jar
                %s:%sorg/codehaus/plexus/plexus-classworlds/2.6.0/plexus-classworlds-2.6.0.jar
                %s:%sorg/codehaus/plexus/plexus-interpolation/1.26/plexus-interpolation-1.26.jar
                %s:%sorg/codehaus/plexus/plexus-component-annotations/2.1.0/plexus-component-annotations-2.1.0.jar
                %s:%sorg/apache/commons/commons-lang3/3.8.1/commons-lang3-3.8.1.jar
                %s:%sorg/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar
                %s:%sorg/codehaus/plexus/plexus-sec-dispatcher/2.0/plexus-sec-dispatcher-2.0.jar
                %s:%sorg/apache/maven/resolver/maven-resolver-named-locks/1.9.4/maven-resolver-named-locks-1.9.4.jar
                %s:%sjavax/annotation/javax.annotation-api/1.2/javax.annotation-api-1.2.jar
                %s:%saopalliance/aopalliance/1.0/aopalliance-1.0.jar
                %s:%sorg/codehaus/plexus/plexus-cipher/2.0/plexus-cipher-2.0.jar""",
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(32, files.size());
            Collections.sort(files);
            assertEquals("""
                aopalliance-1.0.jar
                commons-lang3-3.8.1.jar
                failureaccess-1.0.1.jar
                guava-30.1-jre.jar
                guice-5.1.0.jar
                javax.annotation-api-1.2.jar
                javax.inject-1.jar
                maven-artifact-3.9.0.jar
                maven-builder-support-3.9.0.jar
                maven-core-3.9.0.jar
                maven-model-3.9.0.jar
                maven-model-builder-3.9.0.jar
                maven-plugin-api-3.9.0.jar
                maven-repository-metadata-3.9.0.jar
                maven-resolver-api-1.9.4.jar
                maven-resolver-impl-1.9.4.jar
                maven-resolver-named-locks-1.9.4.jar
                maven-resolver-provider-3.9.0.jar
                maven-resolver-spi-1.9.4.jar
                maven-resolver-util-1.9.4.jar
                maven-settings-3.9.0.jar
                maven-settings-builder-3.9.0.jar
                maven-shared-utils-3.3.4.jar
                org.eclipse.sisu.inject-0.3.5.jar
                org.eclipse.sisu.plexus-0.3.5.jar
                plexus-cipher-2.0.jar
                plexus-classworlds-2.6.0.jar
                plexus-component-annotations-2.1.0.jar
                plexus-interpolation-1.26.jar
                plexus-sec-dispatcher-2.0.jar
                plexus-utils-3.4.2.jar
                slf4j-api-1.7.36.jar""", StringUtils.join(files, "\n"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyPlay()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos, new Dependency("com.typesafe.play", "play_2.13", new VersionNumber(2, 8, 19)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%scom/typesafe/play/play_2.13/2.8.19/play_2.13-2.8.19.jar
                %s:%sorg/scala-lang/scala-library/2.13.10/scala-library-2.13.10.jar
                %s:%scom/typesafe/play/build-link/2.8.19/build-link-2.8.19.jar
                %s:%scom/typesafe/play/play-streams_2.13/2.8.19/play-streams_2.13-2.8.19.jar
                %s:%scom/typesafe/play/twirl-api_2.13/1.5.1/twirl-api_2.13-1.5.1.jar
                %s:%sorg/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar
                %s:%sorg/slf4j/jul-to-slf4j/1.7.36/jul-to-slf4j-1.7.36.jar
                %s:%sorg/slf4j/jcl-over-slf4j/1.7.36/jcl-over-slf4j-1.7.36.jar
                %s:%scom/typesafe/akka/akka-actor_2.13/2.6.20/akka-actor_2.13-2.6.20.jar
                %s:%scom/typesafe/akka/akka-actor-typed_2.13/2.6.20/akka-actor-typed_2.13-2.6.20.jar
                %s:%scom/typesafe/akka/akka-slf4j_2.13/2.6.20/akka-slf4j_2.13-2.6.20.jar
                %s:%scom/typesafe/akka/akka-serialization-jackson_2.13/2.6.20/akka-serialization-jackson_2.13-2.6.20.jar
                %s:%scom/fasterxml/jackson/core/jackson-core/2.11.4/jackson-core-2.11.4.jar
                %s:%scom/fasterxml/jackson/core/jackson-annotations/2.11.4/jackson-annotations-2.11.4.jar
                %s:%scom/fasterxml/jackson/datatype/jackson-datatype-jdk8/2.11.4/jackson-datatype-jdk8-2.11.4.jar
                %s:%scom/fasterxml/jackson/datatype/jackson-datatype-jsr310/2.11.4/jackson-datatype-jsr310-2.11.4.jar
                %s:%scom/fasterxml/jackson/core/jackson-databind/2.11.4/jackson-databind-2.11.4.jar
                %s:%scom/typesafe/play/play-json_2.13/2.8.2/play-json_2.13-2.8.2.jar
                %s:%scom/google/guava/guava/30.1.1-jre/guava-30.1.1-jre.jar
                %s:%sio/jsonwebtoken/jjwt/0.9.1/jjwt-0.9.1.jar
                %s:%sjakarta/xml/bind/jakarta.xml.bind-api/2.3.3/jakarta.xml.bind-api-2.3.3.jar
                %s:%sjakarta/transaction/jakarta.transaction-api/1.3.3/jakarta.transaction-api-1.3.3.jar
                %s:%sjavax/inject/javax.inject/1/javax.inject-1.jar
                %s:%sorg/scala-lang/modules/scala-java8-compat_2.13/1.0.2/scala-java8-compat_2.13-1.0.2.jar
                %s:%scom/typesafe/ssl-config-core_2.13/0.4.3/ssl-config-core_2.13-0.4.3.jar
                %s:%sorg/scala-lang/modules/scala-parser-combinators_2.13/1.1.2/scala-parser-combinators_2.13-1.1.2.jar
                %s:%scom/typesafe/play/play-exceptions/2.8.19/play-exceptions-2.8.19.jar
                %s:%sorg/reactivestreams/reactive-streams/1.0.3/reactive-streams-1.0.3.jar
                %s:%scom/typesafe/akka/akka-stream_2.13/2.6.20/akka-stream_2.13-2.6.20.jar
                %s:%sorg/scala-lang/modules/scala-xml_2.13/1.2.0/scala-xml_2.13-1.2.0.jar
                %s:%scom/typesafe/config/1.4.2/config-1.4.2.jar
                %s:%scom/fasterxml/jackson/module/jackson-module-parameter-names/2.11.4/jackson-module-parameter-names-2.11.4.jar
                %s:%scom/fasterxml/jackson/dataformat/jackson-dataformat-cbor/2.11.4/jackson-dataformat-cbor-2.11.4.jar
                %s:%scom/fasterxml/jackson/module/jackson-module-scala_2.13/2.11.4/jackson-module-scala_2.13-2.11.4.jar
                %s:%sorg/lz4/lz4-java/1.8.0/lz4-java-1.8.0.jar
                %s:%scom/typesafe/play/play-functional_2.13/2.8.2/play-functional_2.13-2.8.2.jar
                %s:%sorg/scala-lang/scala-reflect/2.13.1/scala-reflect-2.13.1.jar
                %s:%sjoda-time/joda-time/2.10.5/joda-time-2.10.5.jar
                %s:%scom/google/guava/failureaccess/1.0.1/failureaccess-1.0.1.jar
                %s:%scom/google/guava/listenablefuture/9999.0-empty-to-avoid-conflict-with-guava/listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar
                %s:%scom/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar
                %s:%sorg/checkerframework/checker-qual/3.8.0/checker-qual-3.8.0.jar
                %s:%scom/google/errorprone/error_prone_annotations/2.5.1/error_prone_annotations-2.5.1.jar
                %s:%scom/google/j2objc/j2objc-annotations/1.3/j2objc-annotations-1.3.jar
                %s:%sjakarta/activation/jakarta.activation-api/1.2.2/jakarta.activation-api-1.2.2.jar
                %s:%scom/typesafe/akka/akka-protobuf-v3_2.13/2.6.20/akka-protobuf-v3_2.13-2.6.20.jar
                %s:%scom/fasterxml/jackson/module/jackson-module-paranamer/2.11.4/jackson-module-paranamer-2.11.4.jar
                %s:%scom/thoughtworks/paranamer/paranamer/2.8/paranamer-2.8.jar""",
                            "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(48, files.size());
            Collections.sort(files);
            assertEquals("""
                akka-actor-typed_2.13-2.6.20.jar
                akka-actor_2.13-2.6.20.jar
                akka-protobuf-v3_2.13-2.6.20.jar
                akka-serialization-jackson_2.13-2.6.20.jar
                akka-slf4j_2.13-2.6.20.jar
                akka-stream_2.13-2.6.20.jar
                build-link-2.8.19.jar
                checker-qual-3.8.0.jar
                config-1.4.2.jar
                error_prone_annotations-2.5.1.jar
                failureaccess-1.0.1.jar
                guava-30.1.1-jre.jar
                j2objc-annotations-1.3.jar
                jackson-annotations-2.11.4.jar
                jackson-core-2.11.4.jar
                jackson-databind-2.11.4.jar
                jackson-dataformat-cbor-2.11.4.jar
                jackson-datatype-jdk8-2.11.4.jar
                jackson-datatype-jsr310-2.11.4.jar
                jackson-module-parameter-names-2.11.4.jar
                jackson-module-paranamer-2.11.4.jar
                jackson-module-scala_2.13-2.11.4.jar
                jakarta.activation-api-1.2.2.jar
                jakarta.transaction-api-1.3.3.jar
                jakarta.xml.bind-api-2.3.3.jar
                javax.inject-1.jar
                jcl-over-slf4j-1.7.36.jar
                jjwt-0.9.1.jar
                joda-time-2.10.5.jar
                jsr305-3.0.2.jar
                jul-to-slf4j-1.7.36.jar
                listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar
                lz4-java-1.8.0.jar
                paranamer-2.8.jar
                play-exceptions-2.8.19.jar
                play-functional_2.13-2.8.2.jar
                play-json_2.13-2.8.2.jar
                play-streams_2.13-2.8.19.jar
                play_2.13-2.8.19.jar
                reactive-streams-1.0.3.jar
                scala-java8-compat_2.13-1.0.2.jar
                scala-library-2.13.10.jar
                scala-parser-combinators_2.13-1.1.2.jar
                scala-reflect-2.13.1.jar
                scala-xml_2.13-1.2.0.jar
                slf4j-api-1.7.36.jar
                ssl-config-core_2.13-0.4.3.jar
                twirl-api_2.13-1.5.1.jar""", StringUtils.join(files, "\n"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyPlayOverriddenVersions()
    throws Exception {
        var repos = getNextRepositories();
        var resolution = new VersionResolution(new HierarchicalProperties()
            .put(PROPERTY_OVERRIDE_PREFIX, "org.scala-lang:scala-library:2.13.12,org.slf4j:slf4j-api:2.0.11,com.google.guava:guava:31.1-jre"));
        var resolver = new DependencyResolver(resolution, ArtifactRetriever.instance(), repos, new Dependency("com.typesafe.play", "play_2.13", new VersionNumber(2, 8, 19)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(resolution, ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%scom/typesafe/play/play_2.13/2.8.19/play_2.13-2.8.19.jar
                %s:%sorg/scala-lang/scala-library/2.13.12/scala-library-2.13.12.jar
                %s:%scom/typesafe/play/build-link/2.8.19/build-link-2.8.19.jar
                %s:%scom/typesafe/play/play-streams_2.13/2.8.19/play-streams_2.13-2.8.19.jar
                %s:%scom/typesafe/play/twirl-api_2.13/1.5.1/twirl-api_2.13-1.5.1.jar
                %s:%sorg/slf4j/slf4j-api/2.0.11/slf4j-api-2.0.11.jar
                %s:%sorg/slf4j/jul-to-slf4j/1.7.36/jul-to-slf4j-1.7.36.jar
                %s:%sorg/slf4j/jcl-over-slf4j/1.7.36/jcl-over-slf4j-1.7.36.jar
                %s:%scom/typesafe/akka/akka-actor_2.13/2.6.20/akka-actor_2.13-2.6.20.jar
                %s:%scom/typesafe/akka/akka-actor-typed_2.13/2.6.20/akka-actor-typed_2.13-2.6.20.jar
                %s:%scom/typesafe/akka/akka-slf4j_2.13/2.6.20/akka-slf4j_2.13-2.6.20.jar
                %s:%scom/typesafe/akka/akka-serialization-jackson_2.13/2.6.20/akka-serialization-jackson_2.13-2.6.20.jar
                %s:%scom/fasterxml/jackson/core/jackson-core/2.11.4/jackson-core-2.11.4.jar
                %s:%scom/fasterxml/jackson/core/jackson-annotations/2.11.4/jackson-annotations-2.11.4.jar
                %s:%scom/fasterxml/jackson/datatype/jackson-datatype-jdk8/2.11.4/jackson-datatype-jdk8-2.11.4.jar
                %s:%scom/fasterxml/jackson/datatype/jackson-datatype-jsr310/2.11.4/jackson-datatype-jsr310-2.11.4.jar
                %s:%scom/fasterxml/jackson/core/jackson-databind/2.11.4/jackson-databind-2.11.4.jar
                %s:%scom/typesafe/play/play-json_2.13/2.8.2/play-json_2.13-2.8.2.jar
                %s:%scom/google/guava/guava/31.1-jre/guava-31.1-jre.jar
                %s:%sio/jsonwebtoken/jjwt/0.9.1/jjwt-0.9.1.jar
                %s:%sjakarta/xml/bind/jakarta.xml.bind-api/2.3.3/jakarta.xml.bind-api-2.3.3.jar
                %s:%sjakarta/transaction/jakarta.transaction-api/1.3.3/jakarta.transaction-api-1.3.3.jar
                %s:%sjavax/inject/javax.inject/1/javax.inject-1.jar
                %s:%sorg/scala-lang/modules/scala-java8-compat_2.13/1.0.2/scala-java8-compat_2.13-1.0.2.jar
                %s:%scom/typesafe/ssl-config-core_2.13/0.4.3/ssl-config-core_2.13-0.4.3.jar
                %s:%sorg/scala-lang/modules/scala-parser-combinators_2.13/1.1.2/scala-parser-combinators_2.13-1.1.2.jar
                %s:%scom/typesafe/play/play-exceptions/2.8.19/play-exceptions-2.8.19.jar
                %s:%sorg/reactivestreams/reactive-streams/1.0.3/reactive-streams-1.0.3.jar
                %s:%scom/typesafe/akka/akka-stream_2.13/2.6.20/akka-stream_2.13-2.6.20.jar
                %s:%sorg/scala-lang/modules/scala-xml_2.13/1.2.0/scala-xml_2.13-1.2.0.jar
                %s:%scom/typesafe/config/1.4.2/config-1.4.2.jar
                %s:%scom/fasterxml/jackson/module/jackson-module-parameter-names/2.11.4/jackson-module-parameter-names-2.11.4.jar
                %s:%scom/fasterxml/jackson/dataformat/jackson-dataformat-cbor/2.11.4/jackson-dataformat-cbor-2.11.4.jar
                %s:%scom/fasterxml/jackson/module/jackson-module-scala_2.13/2.11.4/jackson-module-scala_2.13-2.11.4.jar
                %s:%sorg/lz4/lz4-java/1.8.0/lz4-java-1.8.0.jar
                %s:%scom/typesafe/play/play-functional_2.13/2.8.2/play-functional_2.13-2.8.2.jar
                %s:%sorg/scala-lang/scala-reflect/2.13.1/scala-reflect-2.13.1.jar
                %s:%sjoda-time/joda-time/2.10.5/joda-time-2.10.5.jar
                %s:%scom/google/guava/failureaccess/1.0.1/failureaccess-1.0.1.jar
                %s:%scom/google/guava/listenablefuture/9999.0-empty-to-avoid-conflict-with-guava/listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar
                %s:%scom/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar
                %s:%sorg/checkerframework/checker-qual/3.12.0/checker-qual-3.12.0.jar
                %s:%scom/google/errorprone/error_prone_annotations/2.11.0/error_prone_annotations-2.11.0.jar
                %s:%scom/google/j2objc/j2objc-annotations/1.3/j2objc-annotations-1.3.jar
                %s:%sjakarta/activation/jakarta.activation-api/1.2.2/jakarta.activation-api-1.2.2.jar
                %s:%scom/typesafe/akka/akka-protobuf-v3_2.13/2.6.20/akka-protobuf-v3_2.13-2.6.20.jar
                %s:%scom/fasterxml/jackson/module/jackson-module-paranamer/2.11.4/jackson-module-paranamer-2.11.4.jar
                %s:%scom/thoughtworks/paranamer/paranamer/2.8/paranamer-2.8.jar""", "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(48, files.size());
            Collections.sort(files);
            assertEquals("""
                akka-actor-typed_2.13-2.6.20.jar
                akka-actor_2.13-2.6.20.jar
                akka-protobuf-v3_2.13-2.6.20.jar
                akka-serialization-jackson_2.13-2.6.20.jar
                akka-slf4j_2.13-2.6.20.jar
                akka-stream_2.13-2.6.20.jar
                build-link-2.8.19.jar
                checker-qual-3.12.0.jar
                config-1.4.2.jar
                error_prone_annotations-2.11.0.jar
                failureaccess-1.0.1.jar
                guava-31.1-jre.jar
                j2objc-annotations-1.3.jar
                jackson-annotations-2.11.4.jar
                jackson-core-2.11.4.jar
                jackson-databind-2.11.4.jar
                jackson-dataformat-cbor-2.11.4.jar
                jackson-datatype-jdk8-2.11.4.jar
                jackson-datatype-jsr310-2.11.4.jar
                jackson-module-parameter-names-2.11.4.jar
                jackson-module-paranamer-2.11.4.jar
                jackson-module-scala_2.13-2.11.4.jar
                jakarta.activation-api-1.2.2.jar
                jakarta.transaction-api-1.3.3.jar
                jakarta.xml.bind-api-2.3.3.jar
                javax.inject-1.jar
                jcl-over-slf4j-1.7.36.jar
                jjwt-0.9.1.jar
                joda-time-2.10.5.jar
                jsr305-3.0.2.jar
                jul-to-slf4j-1.7.36.jar
                listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar
                lz4-java-1.8.0.jar
                paranamer-2.8.jar
                play-exceptions-2.8.19.jar
                play-functional_2.13-2.8.2.jar
                play-json_2.13-2.8.2.jar
                play-streams_2.13-2.8.19.jar
                play_2.13-2.8.19.jar
                reactive-streams-1.0.3.jar
                scala-java8-compat_2.13-1.0.2.jar
                scala-library-2.13.12.jar
                scala-parser-combinators_2.13-1.1.2.jar
                scala-reflect-2.13.1.jar
                scala-xml_2.13-1.2.0.jar
                slf4j-api-2.0.11.jar
                ssl-config-core_2.13-0.4.3.jar
                twirl-api_2.13-1.5.1.jar""", StringUtils.join(files, "\n"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferDependencyVaadin()
    throws Exception {
        var repos = getNextRepositories();
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repos , new Dependency("com.vaadin", "vaadin", new VersionNumber(23, 3, 7)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            var result = resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertEquals(StringUtils.replace("""
                %s:%scom/vaadin/vaadin/23.3.7/vaadin-23.3.7.jar
                %s:%scom/vaadin/vaadin-core/23.3.7/vaadin-core-23.3.7.jar
                %s:%scom/vaadin/vaadin-board-flow/23.3.7/vaadin-board-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-charts-flow/23.3.7/vaadin-charts-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-cookie-consent-flow/23.3.7/vaadin-cookie-consent-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-crud-flow/23.3.7/vaadin-crud-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-grid-pro-flow/23.3.7/vaadin-grid-pro-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-map-flow/23.3.7/vaadin-map-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-rich-text-editor-flow/23.3.7/vaadin-rich-text-editor-flow-23.3.7.jar
                %s:%scom/vaadin/collaboration-engine/5.3.0/collaboration-engine-5.3.0.jar
                %s:%scom/vaadin/flow-server/23.3.4/flow-server-23.3.4.jar
                %s:%scom/vaadin/vaadin-dev-server/23.3.4/vaadin-dev-server-23.3.4.jar
                %s:%scom/vaadin/flow-lit-template/23.3.4/flow-lit-template-23.3.4.jar
                %s:%scom/vaadin/flow-polymer-template/23.3.4/flow-polymer-template-23.3.4.jar
                %s:%scom/vaadin/flow-push/23.3.4/flow-push-23.3.4.jar
                %s:%scom/vaadin/flow-client/23.3.4/flow-client-23.3.4.jar
                %s:%scom/vaadin/flow-html-components/23.3.4/flow-html-components-23.3.4.jar
                %s:%scom/vaadin/flow-data/23.3.4/flow-data-23.3.4.jar
                %s:%scom/vaadin/flow-dnd/23.3.4/flow-dnd-23.3.4.jar
                %s:%scom/vaadin/vaadin-lumo-theme/23.3.7/vaadin-lumo-theme-23.3.7.jar
                %s:%scom/vaadin/vaadin-material-theme/23.3.7/vaadin-material-theme-23.3.7.jar
                %s:%scom/vaadin/vaadin-accordion-flow/23.3.7/vaadin-accordion-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-avatar-flow/23.3.7/vaadin-avatar-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-button-flow/23.3.7/vaadin-button-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-checkbox-flow/23.3.7/vaadin-checkbox-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-combo-box-flow/23.3.7/vaadin-combo-box-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-confirm-dialog-flow/23.3.7/vaadin-confirm-dialog-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-custom-field-flow/23.3.7/vaadin-custom-field-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-date-picker-flow/23.3.7/vaadin-date-picker-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-date-time-picker-flow/23.3.7/vaadin-date-time-picker-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-details-flow/23.3.7/vaadin-details-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-time-picker-flow/23.3.7/vaadin-time-picker-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-select-flow/23.3.7/vaadin-select-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-dialog-flow/23.3.7/vaadin-dialog-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-form-layout-flow/23.3.7/vaadin-form-layout-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-field-highlighter-flow/23.3.7/vaadin-field-highlighter-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-grid-flow/23.3.7/vaadin-grid-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-icons-flow/23.3.7/vaadin-icons-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-iron-list-flow/23.3.7/vaadin-iron-list-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-virtual-list-flow/23.3.7/vaadin-virtual-list-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-list-box-flow/23.3.7/vaadin-list-box-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-login-flow/23.3.7/vaadin-login-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-messages-flow/23.3.7/vaadin-messages-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-ordered-layout-flow/23.3.7/vaadin-ordered-layout-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-progress-bar-flow/23.3.7/vaadin-progress-bar-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-radio-button-flow/23.3.7/vaadin-radio-button-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-renderer-flow/23.3.7/vaadin-renderer-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-split-layout-flow/23.3.7/vaadin-split-layout-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-tabs-flow/23.3.7/vaadin-tabs-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-text-field-flow/23.3.7/vaadin-text-field-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-upload-flow/23.3.7/vaadin-upload-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-notification-flow/23.3.7/vaadin-notification-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-app-layout-flow/23.3.7/vaadin-app-layout-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-context-menu-flow/23.3.7/vaadin-context-menu-flow-23.3.7.jar
                %s:%scom/vaadin/vaadin-menu-bar-flow/23.3.7/vaadin-menu-bar-flow-23.3.7.jar
                %s:%scom/fasterxml/jackson/core/jackson-databind/2.14.1/jackson-databind-2.14.1.jar
                %s:%scom/fasterxml/jackson/datatype/jackson-datatype-jsr310/2.14.1/jackson-datatype-jsr310-2.14.1.jar
                %s:%scom/vaadin/license-checker/1.5.1/license-checker-1.5.1.jar
                %s:%scom/vaadin/servletdetector/throw-if-servlet5/1.0.2/throw-if-servlet5-1.0.2.jar
                %s:%sorg/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar
                %s:%sjavax/annotation/javax.annotation-api/1.3.2/javax.annotation-api-1.3.2.jar
                %s:%scom/vaadin/external/gwt/gwt-elemental/2.8.2.vaadin2/gwt-elemental-2.8.2.vaadin2.jar
                %s:%scommons-fileupload/commons-fileupload/1.4/commons-fileupload-1.4.jar
                %s:%scommons-io/commons-io/2.11.0/commons-io-2.11.0.jar
                %s:%scom/fasterxml/jackson/core/jackson-core/2.14.1/jackson-core-2.14.1.jar
                %s:%sorg/jsoup/jsoup/1.15.3/jsoup-1.15.3.jar
                %s:%scom/helger/ph-css/6.5.0/ph-css-6.5.0.jar
                %s:%snet/bytebuddy/byte-buddy/1.12.20/byte-buddy-1.12.20.jar
                %s:%scom/vaadin/external/gentyref/1.2.0.vaadin1/gentyref-1.2.0.vaadin1.jar
                %s:%sorg/apache/commons/commons-compress/1.22/commons-compress-1.22.jar
                %s:%sorg/apache/httpcomponents/httpclient/4.5.13/httpclient-4.5.13.jar
                %s:%scommons-codec/commons-codec/1.15/commons-codec-1.15.jar
                %s:%scom/vaadin/open/8.5.0/open-8.5.0.jar
                %s:%scom/vaadin/external/atmosphere/atmosphere-runtime/2.7.3.slf4jvaadin4/atmosphere-runtime-2.7.3.slf4jvaadin4.jar
                %s:%sjavax/validation/validation-api/2.0.1.Final/validation-api-2.0.1.Final.jar
                %s:%sorg/webjars/npm/vaadin__vaadin-mobile-drag-drop/1.0.1/vaadin__vaadin-mobile-drag-drop-1.0.1.jar
                %s:%sorg/webjars/npm/mobile-drag-drop/2.3.0-rc.2/mobile-drag-drop-2.3.0-rc.2.jar
                %s:%scom/vaadin/vaadin-flow-components-base/23.3.7/vaadin-flow-components-base-23.3.7.jar
                %s:%sorg/apache/commons/commons-lang3/3.12.0/commons-lang3-3.12.0.jar
                %s:%scom/fasterxml/jackson/core/jackson-annotations/2.14.1/jackson-annotations-2.14.1.jar
                %s:%scom/github/oshi/oshi-core/6.1.6/oshi-core-6.1.6.jar
                %s:%scom/auth0/java-jwt/3.19.2/java-jwt-3.19.2.jar
                %s:%scom/helger/commons/ph-commons/10.1.6/ph-commons-10.1.6.jar
                %s:%sorg/apache/httpcomponents/httpcore/4.4.13/httpcore-4.4.13.jar
                %s:%scommons-logging/commons-logging/1.2/commons-logging-1.2.jar
                %s:%snet/java/dev/jna/jna/5.11.0/jna-5.11.0.jar
                %s:%snet/java/dev/jna/jna-platform/5.11.0/jna-platform-5.11.0.jar
                %s:%scom/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar""", "%s", repos.get(0).toString()),
                    StringUtils.join(result, "\n"));

            var files = FileUtils.getFileList(tmp1);
            assertEquals(88, files.size());
            Collections.sort(files);
            assertEquals("""
                atmosphere-runtime-2.7.3.slf4jvaadin4.jar
                byte-buddy-1.12.20.jar
                collaboration-engine-5.3.0.jar
                commons-codec-1.15.jar
                commons-compress-1.22.jar
                commons-fileupload-1.4.jar
                commons-io-2.11.0.jar
                commons-lang3-3.12.0.jar
                commons-logging-1.2.jar
                flow-client-23.3.4.jar
                flow-data-23.3.4.jar
                flow-dnd-23.3.4.jar
                flow-html-components-23.3.4.jar
                flow-lit-template-23.3.4.jar
                flow-polymer-template-23.3.4.jar
                flow-push-23.3.4.jar
                flow-server-23.3.4.jar
                gentyref-1.2.0.vaadin1.jar
                gwt-elemental-2.8.2.vaadin2.jar
                httpclient-4.5.13.jar
                httpcore-4.4.13.jar
                jackson-annotations-2.14.1.jar
                jackson-core-2.14.1.jar
                jackson-databind-2.14.1.jar
                jackson-datatype-jsr310-2.14.1.jar
                java-jwt-3.19.2.jar
                javax.annotation-api-1.3.2.jar
                jna-5.11.0.jar
                jna-platform-5.11.0.jar
                jsoup-1.15.3.jar
                jsr305-3.0.2.jar
                license-checker-1.5.1.jar
                mobile-drag-drop-2.3.0-rc.2.jar
                open-8.5.0.jar
                oshi-core-6.1.6.jar
                ph-commons-10.1.6.jar
                ph-css-6.5.0.jar
                slf4j-api-1.7.36.jar
                throw-if-servlet5-1.0.2.jar
                vaadin-23.3.7.jar
                vaadin-accordion-flow-23.3.7.jar
                vaadin-app-layout-flow-23.3.7.jar
                vaadin-avatar-flow-23.3.7.jar
                vaadin-board-flow-23.3.7.jar
                vaadin-button-flow-23.3.7.jar
                vaadin-charts-flow-23.3.7.jar
                vaadin-checkbox-flow-23.3.7.jar
                vaadin-combo-box-flow-23.3.7.jar
                vaadin-confirm-dialog-flow-23.3.7.jar
                vaadin-context-menu-flow-23.3.7.jar
                vaadin-cookie-consent-flow-23.3.7.jar
                vaadin-core-23.3.7.jar
                vaadin-crud-flow-23.3.7.jar
                vaadin-custom-field-flow-23.3.7.jar
                vaadin-date-picker-flow-23.3.7.jar
                vaadin-date-time-picker-flow-23.3.7.jar
                vaadin-details-flow-23.3.7.jar
                vaadin-dev-server-23.3.4.jar
                vaadin-dialog-flow-23.3.7.jar
                vaadin-field-highlighter-flow-23.3.7.jar
                vaadin-flow-components-base-23.3.7.jar
                vaadin-form-layout-flow-23.3.7.jar
                vaadin-grid-flow-23.3.7.jar
                vaadin-grid-pro-flow-23.3.7.jar
                vaadin-icons-flow-23.3.7.jar
                vaadin-iron-list-flow-23.3.7.jar
                vaadin-list-box-flow-23.3.7.jar
                vaadin-login-flow-23.3.7.jar
                vaadin-lumo-theme-23.3.7.jar
                vaadin-map-flow-23.3.7.jar
                vaadin-material-theme-23.3.7.jar
                vaadin-menu-bar-flow-23.3.7.jar
                vaadin-messages-flow-23.3.7.jar
                vaadin-notification-flow-23.3.7.jar
                vaadin-ordered-layout-flow-23.3.7.jar
                vaadin-progress-bar-flow-23.3.7.jar
                vaadin-radio-button-flow-23.3.7.jar
                vaadin-renderer-flow-23.3.7.jar
                vaadin-rich-text-editor-flow-23.3.7.jar
                vaadin-select-flow-23.3.7.jar
                vaadin-split-layout-flow-23.3.7.jar
                vaadin-tabs-flow-23.3.7.jar
                vaadin-text-field-flow-23.3.7.jar
                vaadin-time-picker-flow-23.3.7.jar
                vaadin-upload-flow-23.3.7.jar
                vaadin-virtual-list-flow-23.3.7.jar
                vaadin__vaadin-mobile-drag-drop-1.0.1.jar
                validation-api-2.0.1.Final.jar""", StringUtils.join(files, "\n"));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferCheckExisting()
    throws Exception {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Dependency("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);

            var modification_map = new HashMap<String, Long>();
            Files.walk(Path.of(tmp1.getAbsolutePath()))
                .map(path -> path.toAbsolutePath().toString())
                .filter(s -> !s.equals(tmp1.getAbsolutePath()))
                .forEach(it -> modification_map.put(it, new File(it).lastModified()));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());

            // re-transfer and check the modification time didn't change
            resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            Files.walk(Path.of(tmp1.getAbsolutePath()))
                .map(path -> path.toAbsolutePath().toString())
                .filter(s -> !s.equals(tmp1.getAbsolutePath()))
                .forEach(it -> assertEquals(modification_map.get(it), new File(it).lastModified()));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());

            // delete one file and check that this is transferred again
            var first = modification_map.keySet().stream().findFirst().get();
            var first_file = new File(first);
            first_file.delete();
            resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertNotEquals(first_file.lastModified(), modification_map.get(first));
            modification_map.put(first, first_file.lastModified());
            Files.walk(Path.of(tmp1.getAbsolutePath()))
                .map(path -> path.toAbsolutePath().toString())
                .filter(s -> !s.equals(tmp1.getAbsolutePath()))
                .forEach(it -> assertEquals(modification_map.get(it), new File(it).lastModified()));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());

            // change one file and check that this is transferred again
            FileUtils.writeString("stuff", first_file);
            var before_transfer_modified = first_file.lastModified();
            resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertNotEquals(first_file.lastModified(), before_transfer_modified);
            modification_map.put(first, first_file.lastModified());
            Files.walk(Path.of(tmp1.getAbsolutePath()))
                .map(path -> path.toAbsolutePath().toString())
                .filter(s -> !s.equals(tmp1.getAbsolutePath()))
                .forEach(it -> assertEquals(modification_map.get(it), new File(it).lastModified()));

            assertTrue(FileUtils.getFileList(tmp2).isEmpty());
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testTransferCheckExistingModule()
    throws Exception {
        var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), getNextRepositories(), new Module("org.eclipse.jetty", "jetty-server", new VersionNumber(11, 0, 14)));
        var tmp1 = Files.createTempDirectory("transfers").toFile();
        var tmp2 = Files.createTempDirectory("modules").toFile();
        try {
            resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);

            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            var modification_map = new HashMap<String, Long>();
            Files.walk(Path.of(tmp2.getAbsolutePath()))
                .map(path -> path.toAbsolutePath().toString())
                .filter(s -> !s.equals(tmp2.getAbsolutePath()))
                .forEach(it -> modification_map.put(it, new File(it).lastModified()));

            // re-transfer and check the modification time didn't change
            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            Files.walk(Path.of(tmp2.getAbsolutePath()))
                .map(path -> path.toAbsolutePath().toString())
                .filter(s -> !s.equals(tmp2.getAbsolutePath()))
                .forEach(it -> assertEquals(modification_map.get(it), new File(it).lastModified()));

            // delete one file and check that this is transferred again
            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            var first = modification_map.keySet().stream().findFirst().get();
            var first_file = new File(first);
            first_file.delete();
            resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertNotEquals(first_file.lastModified(), modification_map.get(first));
            modification_map.put(first, first_file.lastModified());
            Files.walk(Path.of(tmp2.getAbsolutePath()))
                .map(path -> path.toAbsolutePath().toString())
                .filter(s -> !s.equals(tmp2.getAbsolutePath()))
                .forEach(it -> assertEquals(modification_map.get(it), new File(it).lastModified()));

            // change one file and check that this is transferred again
            assertTrue(FileUtils.getFileList(tmp1).isEmpty());

            FileUtils.writeString("stuff", first_file);
            var before_transfer_modified = first_file.lastModified();
            resolver.getAllDependencies(compile).transferIntoDirectory(VersionResolution.dummy(), ArtifactRetriever.instance(), resolver.repositories(), tmp1, tmp2);
            assertNotEquals(first_file.lastModified(), before_transfer_modified);
            modification_map.put(first, first_file.lastModified());
            Files.walk(Path.of(tmp2.getAbsolutePath()))
                .map(path -> path.toAbsolutePath().toString())
                .filter(s -> !s.equals(tmp2.getAbsolutePath()))
                .forEach(it -> assertEquals(modification_map.get(it), new File(it).lastModified()));
        } finally {
            FileUtils.deleteDirectory(tmp1);
            FileUtils.deleteDirectory(tmp2);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetAllDependenciesParallelPomPrefetching() throws Exception {
        var max_concurrent_retrievals = new AtomicInteger();
        var server = createPomServer(max_concurrent_retrievals);
        server.start();
        try {
            var repositories = List.of(new Repository("http://localhost:" + server.getAddress().getPort() + "/"));
            var root = new Dependency("com.example", "root", new VersionNumber(1, 0, 0));

            // the caching retriever enables parallel POM prefetching
            var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.cachingInstance(), repositories, root);
            assertEquals(StringUtils.convertLineSeparator("""
                com.example:root:1.0.0
                com.example:child1:1.0.0
                com.example:child2:1.0.0
                com.example:child3:1.0.0
                com.example:child4:1.0.0
                com.example:child5:1.0.0
                com.example:child6:1.0.0
                com.example:shared:1.0.0"""), StringUtils.join(resolver.getAllDependencies(compile), System.lineSeparator()));
            assertTrue(max_concurrent_retrievals.get() > 1, "expected concurrent POM retrievals, max was " + max_concurrent_retrievals.get());
        } finally {
            server.stop(0);
        }
    }

    @RetryTest(value = 3, delay = 2, withExceptions = IOException.class)
    void testGetAllDependenciesSequentialWithoutCachingRetriever() throws Exception {
        var max_concurrent_retrievals = new AtomicInteger();
        var server = createPomServer(max_concurrent_retrievals);
        server.start();
        try {
            var repositories = List.of(new Repository("http://localhost:" + server.getAddress().getPort() + "/"));
            var root = new Dependency("com.example", "root", new VersionNumber(1, 0, 0));

            // the uncached retriever disables prefetching, retrievals stay sequential
            var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repositories, root);
            assertEquals(8, resolver.getAllDependencies(compile).size());
            assertEquals(1, max_concurrent_retrievals.get(), "expected sequential POM retrievals, max was " + max_concurrent_retrievals.get());
        } finally {
            server.stop(0);
        }
    }

    private static HttpServer createPomServer(AtomicInteger maxConcurrentRetrievals)
    throws IOException {
        var graph = new HashMap<String, List<String>>();
        graph.put("root", List.of("child1", "child2", "child3", "child4", "child5", "child6"));
        graph.put("child1", List.of("shared"));

        var active_retrievals = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            var active = active_retrievals.incrementAndGet();
            maxConcurrentRetrievals.accumulateAndGet(active, Math::max);
            try {
                // delay the response so that parallel retrievals overlap
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            // serve the POM of the artifact in the request path
            var segments = exchange.getRequestURI().getPath().split("/");
            var artifact = segments[segments.length - 3];
            var body = buildPom(artifact, graph.getOrDefault(artifact, List.of())).getBytes();

            // stop counting before the response is released, a sequential
            // client sends its next request the moment the response
            // arrives, even while this handler is still finishing up
            active_retrievals.decrementAndGet();

            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.setExecutor(Executors.newCachedThreadPool());
        return server;
    }

    @Test
    void testTruncatedPomFallsThroughToTheNextRepository()
    throws Exception {
        // a mirror that serves a truncated document answers with a success, so
        // the transport sees nothing wrong and only the parse fails
        var truncated_requests = new AtomicInteger();
        var truncated = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        truncated.createContext("/", exchange -> {
            truncated_requests.incrementAndGet();
            var body = buildPom("root", List.of());
            body = body.substring(0, body.length() / 2);
            var bytes = body.getBytes();
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        var intact = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        intact.createContext("/", exchange -> {
            var bytes = buildPom("root", List.of()).getBytes();
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });

        truncated.start();
        intact.start();
        try {
            var repositories = List.of(
                new Repository("http://localhost:" + truncated.getAddress().getPort() + "/"),
                new Repository("http://localhost:" + intact.getAddress().getPort() + "/"));
            var root = new Dependency("com.example", "root", new VersionNumber(1, 0, 0));

            var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repositories, root);
            assertEquals(1, resolver.getAllDependencies(compile).size());
            assertTrue(truncated_requests.get() >= 1, "the broken repository should have been tried first");
        } finally {
            truncated.stop(0);
            intact.stop(0);
        }
    }

    @Test
    void testUnparseablePomEverywhereStillFails()
    throws Exception {
        // falling through is not the same as ignoring, a document that no
        // repository can supply intact still fails the resolution
        var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            var body = buildPom("root", List.of());
            var bytes = body.substring(0, body.length() / 2).getBytes();
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        try {
            var repositories = List.of(new Repository("http://localhost:" + server.getAddress().getPort() + "/"));
            var root = new Dependency("com.example", "root", new VersionNumber(1, 0, 0));

            var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repositories, root);
            assertThrows(DependencyXmlParsingErrorException.class, () -> resolver.getAllDependencies(compile));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void testGetAllDependenciesWithoutDescendingIntoADependency()
    throws Exception {
        var graph = Map.of(
            "root", List.of("child1", "child2"),
            "child1", List.of("grandchild"));
        var requested = Collections.synchronizedList(new ArrayList<String>());
        var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            var segments = exchange.getRequestURI().getPath().split("/");
            var artifact = segments[segments.length - 3];
            requested.add(artifact);
            var body = buildPom(artifact, graph.getOrDefault(artifact, List.of())).getBytes();
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            var repositories = List.of(new Repository("http://localhost:" + server.getAddress().getPort() + "/"));
            var root = new Dependency("com.example", "root", new VersionNumber(1, 0, 0));
            // a retriever that doesn't cache keeps the speculative POM
            // prefetching out of the requests that are counted
            var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.instance(), repositories, root);

            var dependencies = resolver.getAllDependencies(
                dependency -> !dependency.artifactId().equals("child1"), Scope.compile, Scope.runtime);

            // child1 is part of the result, the tree below it isn't
            assertEquals(List.of("root", "child1", "child2"),
                dependencies.stream().map(Dependency::artifactId).toList());
            assertFalse(requested.contains("child1"), requested.toString());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void testGetAllDependenciesWithoutDescendingIntoADependencyWhilePrefetching()
    throws Exception {
        var graph = Map.of(
            "root", List.of("child1", "child2"),
            "child1", List.of("grandchild"));
        var requested = Collections.synchronizedList(new ArrayList<String>());
        var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            var segments = exchange.getRequestURI().getPath().split("/");
            var artifact = segments[segments.length - 3];
            requested.add(artifact);
            var body = buildPom(artifact, graph.getOrDefault(artifact, List.of())).getBytes();
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            var repositories = List.of(new Repository("http://localhost:" + server.getAddress().getPort() + "/"));
            var root = new Dependency("com.example", "root", new VersionNumber(1, 0, 0));
            // the caching retriever enables the speculative POM prefetching,
            // which may not retrieve what the walk doesn't descend into either
            var resolver = new DependencyResolver(VersionResolution.dummy(), ArtifactRetriever.cachingInstance(), repositories, root);

            var dependencies = resolver.getAllDependencies(
                dependency -> !dependency.artifactId().equals("child1"), Scope.compile, Scope.runtime);

            assertEquals(List.of("root", "child1", "child2"),
                dependencies.stream().map(Dependency::artifactId).toList());
            assertFalse(requested.contains("child1"), requested.toString());
        } finally {
            server.stop(0);
        }
    }

    private static String buildPom(String artifact, List<String> children) {
        var dependencies = new StringBuilder();
        for (var child : children) {
            dependencies.append("<dependency><groupId>com.example</groupId><artifactId>")
                .append(child)
                .append("</artifactId><version>1.0.0</version></dependency>");
        }
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>%s</artifactId>
                <version>1.0.0</version>
                <dependencies>%s</dependencies>
            </project>""".formatted(artifact, dependencies);
    }
}
