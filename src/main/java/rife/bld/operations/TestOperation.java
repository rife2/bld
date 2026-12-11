/*
 * Copyright 2001-2023 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.operations;

import rife.bld.BaseProject;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Tests a Java application.
 * <p>
 * A class path or module path among the java options is added to the one that
 * this operation runs the tests with, instead of replacing it.
 *
 * @author Geert Bevin (gbevin[remove] at uwyn dot com)
 * @since 1.5
 */
public class TestOperation<T extends TestOperation<T, O>, O extends List<String>> extends AbstractProcessOperation<T> {
    protected final O testToolOptions_;

    /**
     * Instantiates a new test operation.
     * @since 1.5.20
     */
    public TestOperation() {
        testToolOptions_ = createTestToolOptions();
    }

    /**
     * Creates a new collection of test tool options.
     *
     * @return the test tool options to use
     * @since 1.5.20
     */
    protected O createTestToolOptions() {
        return (O)new ArrayList<String>();
    }

    /**
     * Part of the {@link #execute} operation, constructs the command list
     * to use for building the process.
     *
     * @since 1.5
     */
    protected List<String> executeConstructProcessCommandList() {
        if (mainClass() == null) {
            throw new IllegalArgumentException("ERROR: Missing main class for test execution.");
        }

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
        args.add(mainClass());
        args.addAll(testToolOptions());

        return args;
    }

    /**
     * Configures a test operation from a {@link BaseProject}.
     *
     * @param project the project to configure the test operation from
     * @since 1.5
     */
    public T fromProject(BaseProject project) {
        var operation = verbose(project.verbose())
            .workDirectory(project.workDirectory())
            .javaTool(project.javaTool())
            .classpath(project.testClasspath())
            .modulePath(project.testModulePath());
        if (project.usesRife2Agent()) {
            operation.javaOptions().javaAgent(project.getRife2AgentFile());
        }
        return operation;
    }

    /**
     * Provides options to provide to the test tool.
     *
     * @param options test tool options
     * @return this operation instance
     * @since 1.5.18
     */
    public T testToolOptions(String... options) {
        testToolOptions_.addAll(List.of(options));
        return (T)this;
    }

    /**
     * Provides options to provide to the test tool.
     * <p>
     * A copy will be created to allow this list to be independently modifiable.
     *
     * @param options test tool options
     * @return this operation instance
     * @since 1.5
     */
    public T testToolOptions(List<String> options) {
        testToolOptions_.addAll(options);
        return (T)this;
    }

    /**
     * Configures the test tool options using a lambda configurator.
     *
     * @param configurer the configurer for the test tool options
     * @return this operation instance
     * @since 3.1.0
     */
    public T testToolOptions(Consumer<O> configurer) {
        configurer.accept(testToolOptions_);
        return (T)this;
    }

    /**
     * Retrieves the options for the test tool.
     *
     * @return the test tool's options
     * @since 1.5
     */
    public O testToolOptions() {
        return (O)testToolOptions_;
    }
}
