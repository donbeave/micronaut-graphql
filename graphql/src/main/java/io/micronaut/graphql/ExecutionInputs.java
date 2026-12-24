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
package io.micronaut.graphql;

import graphql.ExecutionInput;
import graphql.ExperimentalApi;
import graphql.GraphQLContext;
import graphql.execution.instrumentation.dataloader.DataLoaderDispatchingContextKeys;
import graphql.execution.instrumentation.dataloader.EmptyDataLoaderRegistryInstance;
import graphql.introspection.Introspection;
import graphql.language.OperationDefinition;
import graphql.parser.ParserOptions;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.security.GraphQLRolesResolver;
import io.micronaut.http.HttpRequest;
import org.dataloader.DataLoaderRegistry;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * Makes the input of each execution from its request, with the limits of the configuration.
 *
 * @since 6.0.0
 */
@Internal
final class ExecutionInputs {

    private final OperationDataLoaderSupport dataLoaderSupport;
    private final GraphQLExecutionConfiguration configuration;
    private final @Nullable GraphQLRolesResolver rolesResolver;
    private final @Nullable ParserOptions parserOptions;

    /**
     * @param dataLoaderSupport gives each input its data loaders
     * @param configuration     the execution configuration
     * @param rolesResolver     finds the roles of a request's user, if any bean does
     * @param parserOptions     the parser options that the limits set, if any
     */
    ExecutionInputs(OperationDataLoaderSupport dataLoaderSupport, GraphQLExecutionConfiguration configuration,
                    @Nullable GraphQLRolesResolver rolesResolver, @Nullable ParserOptions parserOptions) {
        this.dataLoaderSupport = dataLoaderSupport;
        this.configuration = configuration;
        this.rolesResolver = rolesResolver;
        this.parserOptions = parserOptions;
    }

    ExecutionInput executionInput(GraphQLRequest request, @Nullable DataLoaderRegistry beanRegistry) {
        ExecutionInput.Builder builder = ExecutionInput.newExecutionInput()
                .query(request.getDocument())
                .operationName(request.getOperationName())
                .variables(request.getVariables())
                .extensions(request.getExtensions());
        if (request.getLocale() != null) {
            builder.locale(request.getLocale());
        }
        dataLoaderSupport.configure(builder, request, beanRegistry);
        Map<Object, Object> context = new HashMap<>(4);
        context.put(GraphQLRequest.class, request);
        if (request.getHttpRequest() != null) {
            context.put(HttpRequest.class, request.getHttpRequest());
        }
        builder.graphQLContext(context);
        request.applyExecutionInputConfigurers(builder);
        return builder.build();
    }

    /**
     * Puts the request's restrictions into the context of the input that is executed. They are
     * applied last, so that neither a configurer nor a customizer that gives the input a context
     * of its own can lift them.
     */
    void enforceLimits(ExecutionInput executionInput, GraphQLRequest request, boolean mayIntrospect) {
        if (!mayIntrospect) {
            // GraphQL Java answers __schema and __type with an error
            executionInput.getGraphQLContext().put(Introspection.INTROSPECTION_DISABLED, true);
        }
        if (request.getAllowedOperations().size() < OperationDefinition.Operation.values().length) {
            // enforced on the operation GraphQL Java executes, see OperationTypeInstrumentation
            executionInput.getGraphQLContext().put(OperationTypeInstrumentation.ALLOWED_OPERATIONS_KEY, request.getAllowedOperations());
        }
        if (parserOptions != null) {
            executionInput.getGraphQLContext().put(ParserOptions.class, parserOptions);
        }
        if (configuration.getIncremental().isEnabled()) {
            if (request.isIncrementalDelivery()) {
                executionInput.getGraphQLContext().put(ExperimentalApi.ENABLE_INCREMENTAL_SUPPORT, true);
            } else {
                // GraphQL Java would run deferred fragments with the rest, see OperationTypeInstrumentation
                executionInput.getGraphQLContext().put(ExperimentalApi.ENABLE_INCREMENTAL_SUPPORT, false);
                executionInput.getGraphQLContext().put(OperationTypeInstrumentation.INCREMENTAL_NOT_ACCEPTED_KEY, true);
            }
        }
    }

    /**
     * Turns data loader chaining on, if configured, for an input that has data loaders and has not
     * chosen a dispatch mode itself. GraphQL Java rejects an input with both modes on, and looks at
     * neither without data loaders.
     */
    void applyDataLoaderDispatch(ExecutionInput executionInput) {
        if (configuration.getDataLoaders().getDispatch() != DataLoaderDispatch.CHAINING
                || executionInput.getDataLoaderRegistry() == EmptyDataLoaderRegistryInstance.EMPTY_DATALOADER_REGISTRY) {
            return;
        }
        GraphQLContext context = executionInput.getGraphQLContext();
        if (!context.hasKey(DataLoaderDispatchingContextKeys.ENABLE_DATA_LOADER_CHAINING)
                && !context.hasKey(DataLoaderDispatchingContextKeys.ENABLE_DATA_LOADER_EXHAUSTED_DISPATCHING)) {
            context.put(DataLoaderDispatchingContextKeys.ENABLE_DATA_LOADER_CHAINING, true);
        }
    }

    boolean mayIntrospect(GraphQLRequest request, GraphQLContext context) {
        GraphQLExecutionConfiguration.IntrospectionConfiguration introspection = configuration.getIntrospection();
        if (!introspection.isEnabled()) {
            return false;
        }
        if (introspection.getRoles().isEmpty()) {
            return true;
        }
        if (rolesResolver == null) {
            // no user can be shown to have one of the roles
            return false;
        }
        Collection<String> roles = rolesResolver.roles(request, context);
        return roles != null && roles.stream().anyMatch(introspection.getRoles()::contains);
    }
}
