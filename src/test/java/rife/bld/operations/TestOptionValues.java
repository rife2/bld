/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class TestOptionValues {
    @ParameterizedTest
    @ValueSource(classes = {JavaOptions.class, JavacOptions.class, JavadocOptions.class,
        JlinkOptions.class, JmodOptions.class, JpackageOptions.class})
    void testNullValuesAreLeftOut(Class<?> options)
    throws Exception {
        var methods = Arrays.stream(options.getDeclaredMethods())
            .filter(TestOptionValues::takesSeveralValues)
            .toList();
        assertFalse(methods.isEmpty());

        for (var method : methods) {
            var type = valueType(method);
            var one = value(type, 0);
            var two = value(type, 1);

            var complete = call(options, method, Arrays.asList(one, two));
            assertNotEquals(call(options, method, List.of(one)), complete, method.toString());
            assertEquals(complete, call(options, method, Arrays.asList(null, one, null, two, null)), method.toString());

            var none = call(options, method, List.of());
            // an agent doesn't need any options
            if (!method.getName().matches("agentLib|agentPath|javaAgent")) {
                assertEquals(options.getConstructor().newInstance(), none, method.toString());
            }
            assertEquals(none, call(options, method, Arrays.asList(null, null)), method.toString());
            assertEquals(none, call(options, method, null), method.toString());
        }
    }

    @Test
    void testAgentsStayWithoutOptions() {
        var none = Arrays.asList((String) null);
        assertEquals(List.of("-agentlib:lib"), new JavaOptions().agentLib("lib", none));
        assertEquals(List.of("-agentpath:path"), new JavaOptions().agentPath("path", none));
        assertEquals(List.of("-javaagent:jar"), new JavaOptions().javaAgent("jar", none));
    }

    @Test
    void testEmptyJlinkOptionsAreLeftOut() {
        assertTrue(new JpackageOptions().jlinkOptions(new JlinkOptions()).isEmpty());
        assertEquals("--add-modules one",
            new JpackageOptions().jlinkOptions(new JlinkOptions().addModules("one")).get("--jlink-options"));
    }

    private static boolean takesSeveralValues(Method method) {
        var types = method.getParameterTypes();
        return Modifier.isPublic(method.getModifiers()) && types.length > 0 &&
            (types[types.length - 1].isArray() || Collection.class.isAssignableFrom(types[types.length - 1]));
    }

    private static Class<?> valueType(Method method) {
        var last = method.getParameterCount() - 1;
        return method.getParameterTypes()[last].isArray()
            ? method.getParameterTypes()[last].getComponentType()
            : (Class<?>) ((ParameterizedType) method.getGenericParameterTypes()[last]).getActualTypeArguments()[0];
    }

    private static Object value(Class<?> type, int index) {
        if (type == String.class) {
            return "value" + index + "=v";
        } else if (type == File.class) {
            return new File("value" + index);
        } else if (type == Path.class) {
            return Path.of("value" + index);
        } else if (type == JmodOptions.FilePattern.class) {
            return new JmodOptions.FilePattern(JmodOptions.FilePatternType.GLOB, "value" + index);
        }
        assertTrue(type.isEnum(), type.toString());
        return type.getEnumConstants()[index];
    }

    private static Object call(Class<?> options, Method method, List<?> values)
    throws Exception {
        var arguments = new ArrayList<>();
        for (var type : Arrays.asList(method.getParameterTypes()).subList(0, method.getParameterCount() - 1)) {
            arguments.add(value(type, 9));
        }
        if (values != null && method.getParameterTypes()[method.getParameterCount() - 1].isArray()) {
            arguments.add(values.toArray((Object[]) Array.newInstance(valueType(method), 0)));
        } else {
            arguments.add(values);
        }

        var instance = options.getConstructor().newInstance();
        assertSame(instance, method.invoke(instance, arguments.toArray()));
        return instance;
    }
}
