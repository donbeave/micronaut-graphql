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

import graphql.GraphQL;
import io.micronaut.context.BeanContext;
import io.micronaut.inject.BeanDefinition;

import java.util.Optional;

/**
 * The {@link GraphQL} bean that {@link DefaultGraphQLExecutor} executes requests with.
 *
 * @param definition the definition of the bean, which for a proxied bean is that of the target
 * @param proxied    whether the bean is behind a scoped proxy, such as a refreshable bean
 */
record ServedGraphQL(BeanDefinition<GraphQL> definition, boolean proxied) {

    /**
     * @param beanContext the bean context
     * @return the served bean
     * @throws io.micronaut.context.exceptions.NoSuchBeanException if there is no single one
     */
    static ServedGraphQL find(BeanContext beanContext) {
        Optional<BeanDefinition<GraphQL>> target = beanContext.findProxyTargetBeanDefinition(GraphQL.class, null);
        return target.isPresent()
                ? new ServedGraphQL(target.get(), true)
                : new ServedGraphQL(beanContext.getBeanDefinition(GraphQL.class), false);
    }

    /**
     * @param beanContext the bean context
     * @return the bean, or the current target of its proxy
     */
    GraphQL resolve(BeanContext beanContext) {
        return proxied ? beanContext.getProxyTargetBean(GraphQL.class, null) : beanContext.getBean(definition);
    }
}
