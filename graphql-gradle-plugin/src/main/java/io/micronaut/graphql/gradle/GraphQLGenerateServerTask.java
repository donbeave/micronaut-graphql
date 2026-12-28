/*
 * Copyright 2017-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.gradle;

import io.micronaut.core.annotation.Experimental;
import io.micronaut.graphql.gradle.worker.GenerateServerAction;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;

import java.io.File;
import java.util.stream.Stream;

/**
 * Generates the Java types of a server from its schema, and the interfaces of its resolvers, into an owned
 * output directory. Without schema files it generates nothing and deletes the sources it generated before. It is
 * skipped without a package name.
 *
 * <p>The task is cacheable and refuses to run if {@code outputDirectory} overlaps the project root,
 * {@code src}, a schema input or the output directory of the client, or if it would generate into the package of
 * the client.</p>
 *
 * @since 6.0.0
 */
@Experimental
@CacheableTask
public abstract class GraphQLGenerateServerTask extends AbstractGraphQLTask {

    /**
     * @return the package of the generated types and resolver interfaces
     */
    @Input
    public abstract Property<String> getPackageName();

    /**
     * @return the Java types of scalars by scalar name
     */
    @Input
    public abstract MapProperty<String, String> getScalars();

    /**
     * @return the classes of the application that stand for types of the schema, by GraphQL name
     */
    @Input
    public abstract MapProperty<String, String> getTypeMappings();

    /**
     * @return the fields without arguments that a resolver method resolves, as {@code Type.field}
     */
    @Input
    public abstract SetProperty<String> getResolverFields();

    /**
     * @return the compile classpath searched for {@code META-INF/micronaut/graphql/scalars.properties} descriptors
     */
    @InputFiles
    @Classpath
    public abstract ConfigurableFileCollection getScalarsClasspath();

    /**
     * @return the directory of the generated sources
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * @return the output directory of the client, which the server cannot share
     */
    @Internal
    public abstract DirectoryProperty getClientOutputDirectory();

    /**
     * @return the package of the client, which the server cannot share; without a value when no client is generated
     */
    @Internal
    public abstract Property<String> getClientPackageName();

    /**
     * An input for the reason given in {@link GraphQLGenerateClientTask#getOutputDirectoryOverlap()}.
     *
     * @return why the task cannot generate into {@link #getOutputDirectory()} and {@link #getPackageName()}, or an
     * empty string
     */
    @Input
    public String getOutputDirectoryOverlap() {
        File output = getOutputDirectory().get().getAsFile();
        String overlap = OutputDirectories.overlap("server", output, getBaseDirectory().get().getAsFile(),
            getSchemaFiles().getFiles().stream(), Stream.empty());
        if (!overlap.isEmpty()) {
            return overlap;
        }
        overlap = OutputDirectories.overlapWithClient(output, getClientOutputDirectory().get().getAsFile());
        if (overlap.isEmpty() && getPackageName().get().equals(getClientPackageName().getOrNull())) {
            return "GraphQL server and client must not use the same package (" + getPackageName().get()
                + "): set graphql.server.packageName or graphql.client.packageName to another one";
        }
        return overlap;
    }

    /**
     * Generates the sources.
     */
    @TaskAction
    public void generate() {
        String overlap = getOutputDirectoryOverlap();
        if (!overlap.isEmpty()) {
            throw new GradleException(overlap);
        }
        workQueue().submit(GenerateServerAction.class, parameters -> {
            parameters.getSchemaFiles().from(getSchemaFiles());
            parameters.getOutputDirectory().set(getOutputDirectory());
            parameters.getPackageName().set(getPackageName());
            parameters.getScalars().set(getScalars());
            parameters.getTypeMappings().set(getTypeMappings());
            parameters.getResolverFields().set(getResolverFields());
            parameters.getScalarsClasspath().from(getScalarsClasspath());
            parameters.getBaseDirectory().set(getBaseDirectory());
        });
    }
}
