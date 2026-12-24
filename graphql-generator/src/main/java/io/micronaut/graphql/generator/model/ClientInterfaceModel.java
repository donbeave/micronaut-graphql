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
 * The interface of a client, with a method per operation.
 *
 * @param javaName the name of the interface, in {@link GeneratorModel#packageName()}
 * @param clientId the URL or the id of the service
 * @param schema   the schema file that the build of the client checks the operations against again, or an empty
 *                 string for none
 * @param path          the path of the endpoint, or {@code null} for the default
 * @param webSocketPath the path of the WebSocket endpoint, or {@code null} for the default
 * @param subscriptionTransport how subscriptions are run, or {@code null} for the default
 * @param methods  the methods, in the order of {@link ClientModel#operations()}
 * @since 6.0.0
 */
@Experimental
public record ClientInterfaceModel(String javaName, String clientId, String schema, @Nullable String path,
                                   @Nullable String webSocketPath,
                                   @Nullable SubscriptionTransport subscriptionTransport, List<MethodModel> methods) {

    /**
     * Copies the list.
     */
    public ClientInterfaceModel {
        methods = List.copyOf(methods);
    }

    /**
     * The method of an operation. Its parameters are the {@link OperationModel#variables()}.
     *
     * @param javaName      the name of the method
     * @param operationName the GraphQL name of the operation
     * @param resultType    the type of the value of the root field, when the operation selects one, and else of the
     *                      whole data
     * @param resultKind    how the method gives the value: always {@link ResultKind#PUBLISHER} for a subscription
     * @param response      whether the value comes in a {@code GraphQLResponse}, with the errors of the service
     */
    public record MethodModel(String javaName, String operationName, TypeRef resultType, ResultKind resultKind,
                              boolean response) {
    }
}
