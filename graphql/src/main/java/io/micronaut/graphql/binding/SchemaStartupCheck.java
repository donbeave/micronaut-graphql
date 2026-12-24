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
package io.micronaut.graphql.binding;

import graphql.GraphQL;
import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.context.event.ApplicationEventListener;
import io.micronaut.context.event.StartupEvent;
import io.micronaut.context.exceptions.BeanInstantiationException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.order.Ordered;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.GraphQLConfiguration;
import io.micronaut.inject.BeanDefinition;
import io.micronaut.runtime.context.scope.Refreshable;
import io.micronaut.runtime.server.EmbeddedServer;
import jakarta.inject.Singleton;

/**
 * Builds the {@link GraphQL} beans of an application with an embedded server when it starts, so
 * that a schema that cannot be built fails the start instead of the first request. The beans are
 * the ones that requests are executed with later: singletons, and the targets of refreshable
 * beans. A bean of another scope is left to whatever resolves it. So is an application that has
 * resolver beans but no schema: there is nothing to build.
 *
 * @since 6.0.0
 */
@Internal
@Singleton
@Requires(beans = EmbeddedServer.class)
@Requires(property = GraphQLConfiguration.ENABLED_CONFIG, notEquals = StringUtils.FALSE)
final class SchemaStartupCheck implements ApplicationEventListener<StartupEvent>, Ordered {

    private final BeanContext beanContext;

    SchemaStartupCheck(BeanContext beanContext) {
        this.beanContext = beanContext;
    }

    @Override
    public void onApplicationEvent(StartupEvent event) {
        for (BeanDefinition<GraphQL> definition : beanContext.getBeanDefinitions(GraphQL.class)) {
            try {
                build(definition);
            } catch (BeanInstantiationException e) {
                if (!(e.getCause() instanceof GraphQLApiFactory.NoSchemaException)) {
                    throw e;
                }
            }
        }
    }

    private void build(BeanDefinition<GraphQL> definition) {
        if (definition.isSingleton()) {
            beanContext.getBean(definition);
        } else if (definition.hasStereotype(Refreshable.class)) {
            beanContext.getProxyTargetBean(GraphQL.class, definition.getDeclaredQualifier());
        }
    }

    /**
     * Runs after the other listeners, which may prepare what the schema is built from.
     */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
