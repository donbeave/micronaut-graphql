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
 * The output types of a server, and the interfaces of its resolvers. The root types have no value, so they are not
 * among the object types.
 *
 * @param objects   the object types, sorted by GraphQL name
 * @param abstracts the interfaces and unions, sorted by GraphQL name
 * @param contracts the interfaces that the resolvers implement, sorted by Java name
 * @since 6.0.0
 */
@Experimental
public record ServerModel(List<ObjectModel> objects, List<AbstractModel> abstracts, List<ContractModel> contracts) {

    /**
     * Copies the lists.
     */
    public ServerModel {
        objects = List.copyOf(objects);
        abstracts = List.copyOf(abstracts);
        contracts = List.copyOf(contracts);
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

    /**
     * An interface that a resolver implements: that of a root field, or that of the fields of an object type.
     *
     * @param packageName the package of the interface
     * @param javaName    the simple name of the interface
     * @param graphQLType the name of the type that has the fields, which is a root type for a root field
     * @param source      the type of the object that has the fields, or {@code null} for a root field
     * @param resolvers   the methods, at least one
     */
    public record ContractModel(
        String packageName,
        String javaName,
        String graphQLType,
        @Nullable TypeRef source,
        List<ResolverModel> resolvers
    ) {

        /**
         * Copies the list.
         */
        public ContractModel {
            resolvers = List.copyOf(resolvers);
        }
    }

    /**
     * A method that resolves a field.
     *
     * @param root      the kind of operation that a root field belongs to, or {@code null} for a field of an object type.
     *                  A method of a subscription returns a publisher of the type of the field, which is neither a primitive nor
     *                  nullable
     * @param field     the field
     * @param arguments the arguments of the field in the order of the schema
     */
    public record ResolverModel(
        @Nullable OperationKind root,
        FieldModel field,
        List<InputFieldModel> arguments
    ) {

        /**
         * Copies the list.
         */
        public ResolverModel {
            arguments = List.copyOf(arguments);
        }
    }
}
