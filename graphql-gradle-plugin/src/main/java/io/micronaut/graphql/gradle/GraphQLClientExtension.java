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

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;

/**
 * The client generation settings of the {@code graphql} extension.
 *
 * @since 6.0.0
 */
public abstract class GraphQLClientExtension {

    /**
     * @return the SDL files of the schema the operations target, by default the {@code schemaFiles} of the
     * {@code graphql} extension
     */
    public abstract ConfigurableFileCollection getSchemaFiles();

    /**
     * @return the package of the generated types, by default {@code graphql.client}
     */
    public abstract Property<String> getPackageName();

    /**
     * @return whether to annotate the generated types with {@code @Serdeable}, by default {@code false};
     * the project then needs {@code micronaut-serde-jackson} on its compile classpath
     */
    public abstract Property<Boolean> getSerdeable();

    /**
     * @return the Java types of scalars by scalar name or {@code Type.field}, overriding classpath
     * {@code META-INF/micronaut/graphql/scalars.properties} descriptors and the defaults ({@code ID} and
     * {@code String} to {@code String}, {@code Int} to {@code Integer}, {@code Float} to {@code Double},
     * {@code Boolean} to {@code Boolean}); scalars without mapping are generated as {@code Object} unless
     * {@link #getFailOnUnmappedScalars()} is {@code true}
     */
    public abstract MapProperty<String, String> getScalars();

    /**
     * @return the nullability annotation mode ({@code JSPECIFY} or {@code NONE}), by default {@code JSPECIFY}
     */
    public abstract Property<String> getNullability();

    /**
     * @return whether an unmapped custom scalar fails generation instead of emitting {@code Object} with a
     * warning, by default {@code false}
     */
    public abstract Property<Boolean> getFailOnUnmappedScalars();

    /**
     * @return the {@code SourceEmitter} style name, by default {@code records}
     */
    public abstract Property<String> getStyle();

    /**
     * @return whether nullable variables and input fields are generated as
     * {@code io.micronaut.graphql.InputValue}, which the project then needs from
     * {@code io.micronaut.graphql:micronaut-graphql-annotations}; by default {@code false}
     */
    public abstract Property<Boolean> getInputValues();

    /**
     * @return the name of a {@code @GraphQLClient} interface to generate with a method per operation; with
     * {@link #getClientId()} it turns the interface on, which needs {@link #getSerdeable()}; by default none
     */
    public abstract Property<String> getInterfaceName();

    /**
     * @return the URL or the id of the service of the interface
     */
    public abstract Property<String> getClientId();

    /**
     * @return the schema file, in the client directory of the annotation processor, that it checks the operations of
     * the interface against; by default empty, for none, as the generation checks them already
     */
    public abstract Property<String> getInterfaceSchema();

    /**
     * @return how queries and mutations of the interface give their result: {@code plain}, the default,
     * {@code CompletionStage} or {@code Publisher}
     */
    public abstract Property<String> getInterfaceResults();

    /**
     * @return the directory of the generated sources, by default
     * {@code build/generated/sources/graphql-client}
     */
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * @return the path of the endpoint of the interface, by default {@code /graphql}
     */
    public abstract Property<String> getInterfacePath();

    /**
     * @return the path of the WebSocket endpoint of the interface, by default {@code /graphql-ws}
     */
    public abstract Property<String> getInterfaceWebSocketPath();

    /**
     * @return whether the methods of the interface give a {@code GraphQLResponse}, with the data and the errors, so
     * that the data is not lost to an error; by default {@code false}
     */
    public abstract Property<Boolean> getInterfaceResponses();

    /**
     * @return how the interface runs subscriptions, {@code WEBSOCKET} or {@code SSE}; by default none, for the
     * default of {@code @GraphQLClient}
     */
    public abstract Property<String> getInterfaceSubscriptionTransport();
}
