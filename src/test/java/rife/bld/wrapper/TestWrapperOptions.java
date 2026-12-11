/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.wrapper;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class TestWrapperOptions {
    @Test
    void testTheOptionsAreSplitAtTheWhitespace() {
        var wrapper = new Wrapper();
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVAC_OPTIONS, "-nowarn  -cp lib/x.jar ");
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVA_OPTIONS, "-Xmx1g\t-Dkey=value\n-Dother=1");

        assertEquals(List.of("-nowarn", "-cp", "lib/x.jar"), wrapper.bldJavacOptions());
        assertEquals(List.of("-Xmx1g", "-Dkey=value", "-Dother=1"), wrapper.bldJavaOptions());
    }

    @Test
    void testAQuotedValueKeepsItsSpacesAndLosesItsQuotes() {
        var wrapper = new Wrapper();
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVAC_OPTIONS, "-cp \"my dir/x.jar\" -nowarn");
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVA_OPTIONS, "--class-path=\"my dir/x.jar\" -Dfoo=\"a b\" -Xmx1g");

        assertEquals(List.of("-cp", "my dir/x.jar", "-nowarn"), wrapper.bldJavacOptions());
        assertEquals(List.of("--class-path=my dir/x.jar", "-Dfoo=a b", "-Xmx1g"), wrapper.bldJavaOptions());
    }

    @Test
    void testQuotesWithNothingBetweenThemAreAnEmptyOption() {
        var wrapper = new Wrapper();
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVAC_OPTIONS, "-cp \"\" -nowarn");
        // the empty option is the last one here, so it is the one that is kept
        // or lost by how the final option is added
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVA_OPTIONS, "-Dfoo=\"\" -cp \"\"");

        assertEquals(List.of("-cp", "", "-nowarn"), wrapper.bldJavacOptions());
        assertEquals(List.of("-Dfoo=", "-cp", ""), wrapper.bldJavaOptions());
    }

    @Test
    void testABackslashOnlyEscapesADoubleQuote() {
        var wrapper = new Wrapper();
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVA_OPTIONS, "-Djson={\\\"a\\\":1} \\\" -Dre=\\\\\"x -Dq=\\\"");
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVAC_OPTIONS, "-cp \"a \\\"b\\\" c\"");

        // a backslash never escapes another backslash, so the first one is part
        // of the option and the second one escapes the quote behind it
        assertEquals(List.of("-Djson={\"a\":1}", "\"", "-Dre=\\\"x", "-Dq=\""), wrapper.bldJavaOptions());
        assertEquals(List.of("-cp", "a \"b\" c"), wrapper.bldJavacOptions());
    }

    @Test
    void testABackslashInAPathIsAnOrdinaryCharacter() {
        var wrapper = new Wrapper();
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVA_OPTIONS,
            "-Djava.library.path=C:\\native\\lib -javaagent:C:\\tools\\agent.jar -Dpattern=\\d+");
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVAC_OPTIONS, "-cp \"C:\\Program Files\\lib\\x.jar\"");

        assertEquals(List.of("-Djava.library.path=C:\\native\\lib", "-javaagent:C:\\tools\\agent.jar", "-Dpattern=\\d+"),
            wrapper.bldJavaOptions());
        assertEquals(List.of("-cp", "C:\\Program Files\\lib\\x.jar"), wrapper.bldJavacOptions());
    }

    @Test
    void testAPathThatEndsInASeparatorKeepsItAndTheOptionBehindIt() {
        var wrapper = new Wrapper();
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVA_OPTIONS, "-Djava.io.tmpdir=C:\\temp\\ -Xmx1g");
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVAC_OPTIONS, "-d C:\\classes\\");

        assertEquals(List.of("-Djava.io.tmpdir=C:\\temp\\", "-Xmx1g"), wrapper.bldJavaOptions());
        assertEquals(List.of("-d", "C:\\classes\\"), wrapper.bldJavacOptions());
    }

    @Test
    void testASingleQuoteIsAnOrdinaryCharacter() {
        var wrapper = new Wrapper();
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVAC_OPTIONS, "-cp /Users/o'brien/lib/x.jar");

        assertEquals(List.of("-cp", "/Users/o'brien/lib/x.jar"), wrapper.bldJavacOptions());
    }

    @Test
    void testAQuoteThatIsntClosedHoldsTheRestTogether() {
        var wrapper = new Wrapper();
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVAC_OPTIONS, "-cp \"my dir/x.jar");

        assertEquals(List.of("-cp", "my dir/x.jar"), wrapper.bldJavacOptions());
    }

    @Test
    void testThereAreNoOptionsWithoutTheProperties() {
        var wrapper = new Wrapper();

        assertTrue(wrapper.bldJavacOptions().isEmpty());
        assertTrue(wrapper.bldJavaOptions().isEmpty());

        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVAC_OPTIONS, "");
        wrapper.wrapperProperties().put(Wrapper.PROPERTY_JAVA_OPTIONS, " \t ");

        assertTrue(wrapper.bldJavacOptions().isEmpty());
        assertTrue(wrapper.bldJavaOptions().isEmpty());
    }
}
