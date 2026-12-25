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

import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.context.event.ApplicationEventListener;
import io.micronaut.context.exceptions.BeanInstantiationException;
import io.micronaut.context.exceptions.NoSuchBeanException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.order.Ordered;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.binding.NoSchemaException;
import io.micronaut.runtime.context.scope.Refreshable;
import io.micronaut.runtime.server.event.ServerStartupEvent;
import jakarta.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds the {@link graphql.GraphQL} bean that the endpoint serves when a server starts, so that a
 * schema that cannot be built fails the start instead of the first request. Other beans are left
 * to whatever resolves them, and so is a served bean of a scope other than singleton and
 * refreshable. Nothing is done when there is no single bean to serve, or when the
 * {@link GraphQLExecutor} is not a {@link DefaultGraphQLExecutor}.
 *
 * @since 6.0.0
 */
@Internal
@Singleton
@Requires(property = GraphQLConfiguration.ENABLED_CONFIG, notEquals = StringUtils.FALSE)
final class SchemaStartupCheck implements ApplicationEventListener<ServerStartupEvent>, Ordered {

    private static final Logger LOG = LoggerFactory.getLogger(SchemaStartupCheck.class);

    private final BeanContext beanContext;

    SchemaStartupCheck(BeanContext beanContext) {
        this.beanContext = beanContext;
    }

    @Override
    public void onApplicationEvent(ServerStartupEvent event) {
        try {
            Class<?> executor = beanContext.getBeanDefinition(GraphQLExecutor.class).getBeanType();
            if (!DefaultGraphQLExecutor.class.isAssignableFrom(executor)) {
                return;
            }
            ServedGraphQL served = ServedGraphQL.find(beanContext);
            if (served.definition().isSingleton() || served.definition().hasStereotype(Refreshable.class)) {
                served.resolve(beanContext);
            }
        } catch (NoSuchBeanException e) {
            LOG.debug("No single GraphQL bean to build at the start", e);
        } catch (BeanInstantiationException e) {
            if (!(e.getCause() instanceof NoSchemaException cause)) {
                throw e;
            }
            LOG.warn("Requests to the GraphQL endpoint will fail: {}", cause.getMessage());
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
