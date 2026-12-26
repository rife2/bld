/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Handles the values of tool options that take several of them, in the same
 * way for all the options classes.
 * <p>
 * Values that are {@code null} are left out, and an option that has no values
 * left isn't added.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 3.1.0
 */
final class OptionValues {
    private OptionValues() {
    }

    @SafeVarargs
    static <T> List<T> of(T... values) {
        return values == null ? List.of() : of(Arrays.asList(values));
    }

    static <T> List<T> of(Collection<T> values) {
        return map(values, Function.identity());
    }

    static <T, R> List<R> map(Collection<T> values, Function<? super T, ? extends R> mapper) {
        if (values == null) {
            return List.of();
        }
        return values.stream().filter(Objects::nonNull).<R>map(mapper).toList();
    }

    static String join(Collection<String> values, String separator) {
        return String.join(separator, of(values));
    }

    static void add(List<String> options, String option, Collection<String> values, String separator) {
        var joined = join(values, separator);
        if (!joined.isEmpty()) {
            options.add(option);
            options.add(joined);
        }
    }

    static void put(Map<String, String> options, String option, Collection<String> values, String separator) {
        var joined = join(values, separator);
        if (!joined.isEmpty()) {
            options.put(option, joined);
        }
    }
}
