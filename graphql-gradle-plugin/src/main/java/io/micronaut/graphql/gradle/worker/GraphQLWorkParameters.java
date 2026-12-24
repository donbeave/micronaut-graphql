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
package io.micronaut.graphql.gradle.worker;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.workers.WorkParameters;

/**
 * The parameters of the GraphQL work actions; each action reads the ones it needs.
 *
 * @since 6.0.0
 */
public interface GraphQLWorkParameters extends WorkParameters {

    /**
     * @return the SDL files of the schema
     */
    ConfigurableFileCollection getSchemaFiles();

    /**
     * @return the SDL files of the schema the client operations target
     */
    ConfigurableFileCollection getClientSchemaFiles();

    /**
     * @return the client operation documents
     */
    ConfigurableFileCollection getOperationFiles();

    /**
     * @return the directory the paths in messages and reports are relative to
     */
    DirectoryProperty getBaseDirectory();

    /**
     * @return the report file of the validation
     */
    RegularFileProperty getReportFile();

    /**
     * @return the schema baseline
     */
    RegularFileProperty getBaselineFile();

    /**
     * @return whether breaking changes are allowed
     */
    Property<Boolean> getAllowBreakingChanges();

    /**
     * @return the directory of the diff reports
     */
    DirectoryProperty getReportDirectory();

    /**
     * @return the directory of the generated sources
     */
    DirectoryProperty getOutputDirectory();

    /**
     * @return the package of the generated types
     */
    Property<String> getPackageName();

    /**
     * @return whether to annotate the generated types with {@code @Serdeable}
     */
    Property<Boolean> getSerdeable();

    /**
     * @return the Java types of scalars by scalar name or {@code Type.field}
     */
    MapProperty<String, String> getScalars();

    /**
     * @return the nullability annotation mode ({@code JSPECIFY} or {@code NONE})
     */
    Property<String> getNullability();

    /**
     * @return whether unmapped custom scalars fail generation
     */
    Property<Boolean> getFailOnUnmappedScalars();

    /**
     * @return the client emitter style name
     */
    Property<String> getStyle();

    /**
     * @return the classes to use for types of the schema
     */
    MapProperty<String, String> getTypeMappings();

    /**
     * @return the suffix of the names of the generated server types
     */
    Property<String> getTypeSuffix();

    /**
     * @return the fields that a resolver method resolves
     */
    SetProperty<String> getResolverFields();

    /**
     * @return the schema directives that mark such fields
     */
    SetProperty<String> getResolverDirectives();

    /**
     * @return the input fields of the type {@code InputValue}
     */
    SetProperty<String> getInputValueFields();

    /**
     * @return the fields whose value is delivered later, as a {@code CompletionStage}: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    SetProperty<String> getAsync();

    /**
     * @return the fields whose value can come with errors, as a {@code DataFetcherResult}: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    SetProperty<String> getPartialErrors();

    /**
     * @return the fields that a {@code @Batched} method resolves: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    SetProperty<String> getBatched();

    /**
     * @return the fields whose method takes the {@code DataFetchingEnvironment}: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    SetProperty<String> getEnvironment();

    /**
     * @return the fields whose resolver the application writes, so that no method is generated: {@code <pattern>[=true|false]},
     * where a pattern is {@code Type.field}, {@code Type.*} or {@code *}
     */
    SetProperty<String> getHandWritten();

    /**
     * @return whether to generate {@code InputValue} types
     */
    Property<Boolean> getInputValues();

    /**
     * @return the name of the client interface, or none
     */
    Property<String> getInterfaceName();

    /**
     * @return the URL or the id of the service of the interface
     */
    Property<String> getClientId();

    /**
     * @return the schema file of the interface, or empty
     */
    Property<String> getInterfaceSchema();

    /**
     * @return how queries and mutations of the interface give their result
     */
    Property<String> getInterfaceResults();

    /**
     * @return the path of the endpoint of the interface, or none
     */
    Property<String> getInterfacePath();

    /**
     * @return the path of the WebSocket endpoint of the interface, or none
     */
    Property<String> getInterfaceWebSocketPath();

    /**
     * @return whether the methods of the interface give a {@code GraphQLResponse}
     */
    Property<Boolean> getInterfaceResponses();

    /**
     * @return how the interface runs subscriptions, or none
     */
    Property<String> getInterfaceSubscriptionTransport();
}
