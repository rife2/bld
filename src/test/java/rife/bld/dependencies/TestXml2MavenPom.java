/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.dependencies;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Timeout.ThreadMode.SEPARATE_THREAD;
import static rife.bld.dependencies.Scope.compile;

// the properties below refer to each other in circles, which the expansion
// used to follow forever, so a test that fails has to be able to interrupt it
@Timeout(value = 10, unit = SECONDS, threadMode = SEPARATE_THREAD)
public class TestXml2MavenPom {
    @Test
    void testCycleBetweenTwoProperties() {
        assertEquals("${first}", dependencyVersion("""
            <first>${second}</first>
            <second>${first}</second>""", "${first}"));
    }

    @Test
    void testPropertyThatRefersToItself() {
        assertEquals("${only}", dependencyVersion("<only>${only}</only>", "${only}"));
    }

    @Test
    void testPropertyThatRefersToItselfTwice() {
        assertEquals("${twice}${twice}", dependencyVersion("<twice>${twice}${twice}</twice>", "${twice}"));
    }

    @Test
    void testCycleWithTextAroundIt() {
        assertEquals("pre ${outer} post", dependencyVersion("""
            <outer>pre ${inner} post</outer>
            <inner>${outer}</inner>""", "${outer}"));
    }

    @Test
    void testPropertyBesideACycleStillResolves() {
        assertEquals("1.0.0-${cyclic}", dependencyVersion("""
            <resolvable>1.0.0</resolvable>
            <cyclic>${cyclic}</cyclic>""", "${resolvable}-${cyclic}"));
    }

    @Test
    void testSamePropertyResolvesEveryTimeItAppears() {
        assertEquals("1.0.0-1.0.0", dependencyVersion("<resolvable>1.0.0</resolvable>", "${resolvable}-${resolvable}"));
    }

    @Test
    void testEmptyPropertyExpandsToNothing() {
        assertEquals("1.0.0-", dependencyVersion("<empty></empty>", "1.0.0-${empty}"));
        assertEquals("1.0.0-", dependencyVersion("<blank>   </blank>", "1.0.0-${blank}"));
    }

    @Test
    void testNestedPropertiesKeepResolving() {
        var levels = 30;
        var properties = IntStream.range(0, levels)
            .mapToObj(i -> "<p%d>${p%d}</p%d>".formatted(i, i + 1, i))
            .collect(Collectors.joining("\n"));
        assertEquals("9.9", dependencyVersion(properties + "\n<p%d>9.9</p%d>".formatted(levels, levels), "${p0}"));
    }

    private static String dependencyVersion(String properties, String version) {
        var pom = new Xml2MavenPom(null, VersionResolution.dummy(), ArtifactRetriever.instance(), List.of());
        var xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>app</artifactId>
                <version>1.0.0</version>
                <properties>
            %s
                </properties>
                <dependencies>
                    <dependency>
                        <groupId>com.example</groupId>
                        <artifactId>lib</artifactId>
                        <version>%s</version>
                    </dependency>
                </dependencies>
            </project>""".formatted(properties, version);
        // first pass only extracts the properties from the pom, the second
        // parses all the rest, the way the resolver drives it
        assertTrue(pom.processXml(xml) && pom.processXml(xml));

        var dependencies = pom.getDependencies(compile);
        assertEquals(1, dependencies.size());
        return dependencies.iterator().next().version();
    }
}
