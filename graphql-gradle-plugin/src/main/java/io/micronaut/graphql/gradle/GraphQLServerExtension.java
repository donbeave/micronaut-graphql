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
 * The server generation settings of the {@code graphql} extension. The server types are generated once
 * {@link #getPackageName()} is set.
 *
 * @since 6.0.0
 */
@Experimental
public abstract class GraphQLServerExtension {

    /**
     * @return the SDL files of the schema of the server, by default the {@code schemaFiles} of the
     * {@code graphql} extension. The annotation processor reads {@code src/main/resources/graphql} unless told
     * otherwise with its option {@code micronaut.graphql.schema.dir}
     */
    public abstract ConfigurableFileCollection getSchemaFiles();

    /**
     * @return the package of the generated types and resolver interfaces. It has no default: without it,
     * nothing is generated
     */
    public abstract Property<String> getPackageName();

    /**
     * @return the Java types of scalars by scalar name, overriding classpath
     * {@code META-INF/micronaut/graphql/scalars.properties} descriptors and the types of the built-in scalars
     */
    public abstract MapProperty<String, String> getScalars();

    /**
     * @return the qualified names of the classes of the application that stand for types of the schema, by
     * GraphQL name; these types are not generated
     */
    public abstract MapProperty<String, String> getTypeMappings();

    /**
     * @return the fields without arguments that a resolver method resolves, as {@code Type.field}, so that the
     * record of the type lacks them
     */
    public abstract SetProperty<String> getResolverFields();

    /**
     * @return the directory of the generated sources, by default
     * {@code build/generated/sources/graphql-server}
     */
    public abstract DirectoryProperty getOutputDirectory();
}
