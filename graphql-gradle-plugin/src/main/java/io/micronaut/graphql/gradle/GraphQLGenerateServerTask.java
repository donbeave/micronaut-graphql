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
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;

import java.util.stream.Stream;

/**
 * Generates the Java types of a server from its schema, and the interfaces of its resolvers, into an owned
 * output directory. Without schema files it deletes the sources it generated before.
 *
 * <p>The task is cacheable and refuses to run if {@code outputDirectory} overlaps the project root,
 * {@code src} or a schema input.</p>
 *
 * @since 6.0.0
 */
@Experimental
@CacheableTask
public abstract class GraphQLGenerateServerTask extends AbstractGraphQLTask {

    /**
     * @return the package of the generation
     */
    @Input
    public abstract Property<String> getPackageName();

    /**
     * @return the Java types of scalars
     */
    @Input
    public abstract MapProperty<String, String> getScalars();

    /**
     * @return the classes to use for types of the schema
     */
    @Input
    public abstract MapProperty<String, String> getTypeMappings();

    /**
     * @return the suffix of the names of the generated types
     */
    @Input
    public abstract Property<String> getTypeSuffix();

    /**
     * @return the fields that a resolver method resolves
     */
    @Input
    public abstract SetProperty<String> getResolverFields();

    /**
     * @return the schema directives that mark such fields
     */
    @Input
    public abstract SetProperty<String> getResolverDirectives();

    /**
     * @return the input fields of the type {@code InputValue}
     */
    @Input
    public abstract SetProperty<String> getInputValueFields();

    /**
     * @return the fields whose value is delivered later, as a {@code CompletionStage}: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    @Input
    public abstract SetProperty<String> getAsync();

    /**
     * @return the fields whose value can come with errors, as a {@code DataFetcherResult}: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    @Input
    public abstract SetProperty<String> getPartialErrors();

    /**
     * @return the fields that a {@code @Batched} method resolves: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    @Input
    public abstract SetProperty<String> getBatched();

    /**
     * @return the fields whose method takes the {@code DataFetchingEnvironment}: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    @Input
    public abstract SetProperty<String> getEnvironment();

    /**
     * @return the fields whose resolver the application writes, so that no method is generated: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    @Input
    public abstract SetProperty<String> getHandWritten();

    /**
     * @return the server emitter style name
     */
    @Input
    public abstract Property<String> getStyle();

    /**
     * @return the directory of the generated sources
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * An input for the reason given in {@link GraphQLGenerateClientTask#getOutputDirectoryOverlap()}.
     *
     * @return why the task cannot write to {@link #getOutputDirectory()}, or an empty string
     */
    @Input
    public String getOutputDirectoryOverlap() {
        return OutputDirectories.overlap("server", getOutputDirectory().get().getAsFile(), getBaseDirectory().get().getAsFile(),
            getSchemaFiles().getFiles().stream(), Stream.empty());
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
            parameters.getTypeSuffix().set(getTypeSuffix());
            parameters.getResolverFields().set(getResolverFields());
            parameters.getResolverDirectives().set(getResolverDirectives());
            parameters.getInputValueFields().set(getInputValueFields());
            parameters.getAsync().set(getAsync());
            parameters.getPartialErrors().set(getPartialErrors());
            parameters.getBatched().set(getBatched());
            parameters.getEnvironment().set(getEnvironment());
            parameters.getHandWritten().set(getHandWritten());
            parameters.getStyle().set(getStyle());
            parameters.getBaseDirectory().set(getBaseDirectory());
        });
    }
}
