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
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;

/**
 * The server generation settings of the {@code graphql} extension. The generation is off until
 * {@code graphql.server { }} is called, or {@link #getEnabled()} is {@code true}.
 *
 * @since 6.0.0
 */
@Experimental
public abstract class GraphQLServerExtension {

    /**
     * @return whether the types of the server are generated and compiled with the {@code main} source set, by
     * default {@code false}, and {@code true} once {@code server { }} is called
     */
    public abstract Property<Boolean> getEnabled();

    /**
     * @return the SDL files of the schema of the server, by default the {@code schemaFiles} of the
     * {@code graphql} extension
     */
    public abstract ConfigurableFileCollection getSchemaFiles();

    /**
     * @return the package of the generation, by default {@code graphql.server}: the types are in its
     * subpackage {@code model}, and the interfaces of the resolvers in {@code resolver}
     */
    public abstract Property<String> getPackageName();

    /**
     * @return the Java types of scalars by scalar name, {@code Type.field} or {@code Type.field.argument}, in
     * addition to those of the scalars that need no configuration at run time
     */
    public abstract MapProperty<String, String> getScalars();

    /**
     * @return the classes of the application to use for types of the schema, by GraphQL name, instead of
     * generating them
     */
    public abstract MapProperty<String, String> getTypeMappings();

    /**
     * @return the suffix of the names of the generated types, by default none
     */
    public abstract Property<String> getTypeSuffix();

    /**
     * @return the fields that a resolver method resolves, so that the record of the type lacks them:
     * {@code Type.field} or {@code Type.*}
     */
    public abstract SetProperty<String> getResolverFields();

    /**
     * @return the names of the schema directives that mark such fields
     */
    public abstract SetProperty<String> getResolverDirectives();

    /**
     * @return the nullable input fields of the type {@code InputValue}: {@code Input.field} or {@code Input.*}
     */
    public abstract SetProperty<String> getInputValueFields();

    /**
     * @return the fields whose value is delivered later, as a {@code CompletionStage}: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    public abstract SetProperty<String> getAsync();

    /**
     * @return the fields whose value can come with errors, as a {@code DataFetcherResult}: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    public abstract SetProperty<String> getPartialErrors();

    /**
     * @return the fields that a {@code @Batched} method resolves: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    public abstract SetProperty<String> getBatched();

    /**
     * @return the fields whose method takes the {@code DataFetchingEnvironment}: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    public abstract SetProperty<String> getEnvironment();

    /**
     * @return the fields whose resolver the application writes, so that no method is generated: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    public abstract SetProperty<String> getHandWritten();

    /**
     * @return the {@code SourceEmitter} style name, by default {@code records}
     */
    public abstract Property<String> getStyle();

    /**
     * @return the directory of the generated sources, by default
     * {@code build/generated/sources/graphql-server}
     */
    public abstract DirectoryProperty getOutputDirectory();
}
