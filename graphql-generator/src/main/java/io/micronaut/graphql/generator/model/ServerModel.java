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
package io.micronaut.graphql.generator.model;

import io.micronaut.core.annotation.Experimental;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The output types of a server. The root types are not among them, as they have no value.
 *
 * @param objects   the object types, sorted by GraphQL name
 * @param abstracts the interfaces and unions, sorted by GraphQL name
 * @since 6.0.0
 */
@Experimental
public record ServerModel(List<ObjectModel> objects, List<AbstractModel> abstracts) {

    /**
     * Copies the lists.
     */
    public ServerModel {
        objects = List.copyOf(objects);
        abstracts = List.copyOf(abstracts);
    }

    /**
     * An object type.
     *
     * @param javaName    the simple name of the Java type
     * @param graphQLName the name in the schema
     * @param description the description, if any
     * @param fields      the fields that the Java type holds, without those that a resolver method resolves
     * @param supertypes  the qualified names of the Java types of its interfaces and of the unions it is a member of
     */
    public record ObjectModel(
        String javaName,
        String graphQLName,
        @Nullable String description,
        List<FieldModel> fields,
        List<String> supertypes
    ) {

        /**
         * Copies the lists.
         */
        public ObjectModel {
            fields = List.copyOf(fields);
            supertypes = List.copyOf(supertypes);
        }
    }

    /**
     * An interface or union.
     *
     * @param javaName    the simple name of the Java type
     * @param graphQLName the name in the schema
     * @param description the description, if any
     * @param union       whether it is a union
     * @param fields      the fields of an interface that the Java types of all its implementations hold
     * @param supertypes  the qualified names of the Java types of the interfaces that an interface implements
     * @param subtypes    the qualified names of the Java types that implement it, sorted: the generated sources have them all
     */
    public record AbstractModel(
        String javaName,
        String graphQLName,
        @Nullable String description,
        boolean union,
        List<FieldModel> fields,
        List<String> supertypes,
        List<String> subtypes
    ) {

        /**
         * Copies the lists.
         */
        public AbstractModel {
            fields = List.copyOf(fields);
            supertypes = List.copyOf(supertypes);
            subtypes = List.copyOf(subtypes);
        }
    }
}
