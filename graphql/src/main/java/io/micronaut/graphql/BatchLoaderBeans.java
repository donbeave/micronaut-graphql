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

import graphql.GraphQLContext;
import io.micronaut.context.BeanContext;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.AnnotationUtil;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.core.type.Argument;
import io.micronaut.inject.BeanDefinition;
import io.micronaut.inject.qualifiers.Qualifiers;
import org.dataloader.BatchLoader;
import org.dataloader.BatchLoaderWithContext;
import org.dataloader.BatchPublisher;
import org.dataloader.BatchPublisherWithContext;
import org.dataloader.DataLoader;
import org.dataloader.DataLoaderFactory;
import org.dataloader.DataLoaderOptions;
import org.dataloader.MappedBatchLoader;
import org.dataloader.MappedBatchLoaderWithContext;
import org.dataloader.MappedBatchPublisher;
import org.dataloader.MappedBatchPublisherWithContext;
import org.dataloader.Try;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * The batch loader beans that have a {@code @Named} name. Each operation gets a data loader of
 * that name for each of them that it asks for, which a {@link DataLoaderOptions} bean of the
 * same name configures.
 *
 * @since 6.0.0
 */
@Internal
public final class BatchLoaderBeans {

    // in the order in which a data loader picks the kind of a function that is of more than one
    private static final List<Class<?>> KINDS = List.of(
            MappedBatchLoaderWithContext.class, MappedBatchLoader.class,
            BatchPublisherWithContext.class, BatchPublisher.class,
            MappedBatchPublisherWithContext.class, MappedBatchPublisher.class,
            BatchLoaderWithContext.class, BatchLoader.class);

    private final BeanContext beanContext;
    private final Map<String, Loader> loaders;

    private BatchLoaderBeans(BeanContext beanContext, Map<String, Loader> loaders) {
        this.beanContext = beanContext;
        this.loaders = loaders;
    }

    /**
     * @param beanContext the bean context
     * @param registrars  the registrars, whose declared names no bean may have
     * @return the batch loader beans
     * @throws ConfigurationException if two loaders have one name
     */
    public static BatchLoaderBeans of(BeanContext beanContext, Collection<DataLoaderRegistrar> registrars) {
        Map<String, Loader> loaders = new TreeMap<>();
        for (Class<?> kind : KINDS) {
            for (BeanDefinition<?> definition : beanContext.getBeanDefinitions(kind)) {
                String name = definition.stringValue(AnnotationUtil.NAMED).orElse("");
                if (name.isEmpty()) {
                    continue;
                }
                // a bean of several kinds is found once for each
                Loader previous = loaders.putIfAbsent(name, new Loader(definition, kind));
                if (previous != null && !previous.definition().equals(definition)) {
                    throw new ConfigurationException("Two batch loader beans are named '" + name + "': "
                            + previous.definition().getBeanType().getName() + " and " + definition.getBeanType().getName());
                }
            }
        }
        BatchLoaderBeans beans = new BatchLoaderBeans(beanContext, loaders);
        for (DataLoaderRegistrar registrar : registrars) {
            Set<String> declared = registrar.getDataLoaderNames();
            if (declared != null) {
                beans.checkRegistered(declared);
            }
        }
        return beans;
    }

    /**
     * @return the names of the loaders
     */
    public Set<String> names() {
        return loaders.keySet();
    }

    /**
     * Checks that a {@code DataLoader<K, V>} parameter fits the types that the bean of its name
     * states. A type that either of them does not state fits any.
     *
     * @param name       the name of the loader, which need not be that of a bean
     * @param parameter  the parameter
     * @param coordinate the field whose resolver method has the parameter
     * @throws ConfigurationException if the types do not fit
     */
    public void checkTypes(String name, Argument<?> parameter, String coordinate) {
        Loader loader = loaders.get(name);
        if (loader == null) {
            return;
        }
        Argument<?>[] asked = parameter.getTypeParameters();
        List<Argument<?>> stated = loader.definition().getTypeArguments(loader.kind());
        if (asked.length != 2 || stated.size() != 2) {
            return;
        }
        Argument<?> key = stated.get(0);
        Argument<?> value = stated.get(1);
        if (value.getType() == Try.class && value.getTypeParameters().length == 1) {
            value = value.getTypeParameters()[0];
        }
        if (!fits(asked[0], key) || !fits(value, asked[1])) {
            throw new ConfigurationException("The resolver method of " + coordinate + " declares DataLoader<"
                    + asked[0].getTypeString(true) + ", " + asked[1].getTypeString(true) + "> '" + name
                    + "', but the batch loader bean " + loader.definition().getBeanType().getName() + " loads "
                    + value.getTypeString(true) + " by " + key.getTypeString(true));
        }
    }

    private static boolean fits(Argument<?> from, Argument<?> to) {
        if (from.getType() == Object.class || to.getType() == Object.class) {
            return true;
        }
        if (!to.getType().isAssignableFrom(from.getType())) {
            return false;
        }
        Argument<?>[] fromParameters = from.getTypeParameters();
        Argument<?>[] toParameters = to.getTypeParameters();
        if (from.getType() != to.getType() || fromParameters.length != toParameters.length) {
            return true;
        }
        for (int i = 0; i < fromParameters.length; i++) {
            if (!fits(fromParameters[i], toParameters[i])) {
                return false;
            }
        }
        return true;
    }

    /**
     * @throws ConfigurationException if a registrar registers a name that a bean has
     */
    void checkRegistered(Set<String> registered) {
        for (String name : registered) {
            Loader loader = loaders.get(name);
            if (loader != null) {
                throw new ConfigurationException("The data loader '" + name + "' is both registered by a DataLoaderRegistrar"
                        + " and the batch loader bean " + loader.definition().getBeanType().getName() + ". Remove one of them");
            }
        }
    }

    /**
     * @param name           the name of one of the loaders
     * @param context        the propagated context of the operation, read when a batch is loaded
     * @param graphQLContext the GraphQL context of the operation, once it has one
     * @return a data loader of the operation, whose batch function runs in its context
     */
    DataLoader<?, ?> create(String name, Supplier<@Nullable PropagatedContext> context, @Nullable GraphQLContext graphQLContext) {
        DataLoaderOptions configured = beanContext.findBean(DataLoaderOptions.class, Qualifiers.byName(name))
                .orElseGet(() -> DataLoaderOptions.newOptions().build());
        return DataLoaderFactory.builder()
                .name(name)
                .options(DataLoaderOptions.newOptions(configured)
                        .setBatchLoaderContextProvider(new OperationContextProvider(graphQLContext))
                        .build())
                .batchLoadFunction(inOperationContext(beanContext.getBean(loaders.get(name).definition()), context))
                .build();
    }

    /**
     * @return a batch function of the same kind, which calls the given one in the context of the
     * operation: the thread that dispatches a batch is the one that completed the last value of a
     * level, which may run outside the request
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object inOperationContext(Object function, Supplier<@Nullable PropagatedContext> context) {
        // in the order of KINDS
        return switch (function) {
            case MappedBatchLoaderWithContext loader -> (MappedBatchLoaderWithContext) (keys, environment) ->
                    call(context, () -> loader.load(keys, environment));
            case MappedBatchLoader loader -> (MappedBatchLoader) keys -> call(context, () -> loader.load(keys));
            case BatchPublisherWithContext loader -> (BatchPublisherWithContext) (keys, subscriber, environment) ->
                    run(context, () -> loader.load(keys, subscriber, environment));
            case BatchPublisher loader -> (BatchPublisher) (keys, subscriber) ->
                    run(context, () -> loader.load(keys, subscriber));
            case MappedBatchPublisherWithContext loader -> (MappedBatchPublisherWithContext) (keys, subscriber, environment) ->
                    run(context, () -> loader.load(keys, subscriber, environment));
            case MappedBatchPublisher loader -> (MappedBatchPublisher) (keys, subscriber) ->
                    run(context, () -> loader.load(keys, subscriber));
            case BatchLoaderWithContext loader -> (BatchLoaderWithContext) (keys, environment) ->
                    call(context, () -> loader.load(keys, environment));
            case BatchLoader loader -> (BatchLoader) keys -> call(context, () -> loader.load(keys));
            default -> throw new IllegalStateException("Not a batch loader: " + function.getClass().getName());
        };
    }

    private static <T> T call(Supplier<@Nullable PropagatedContext> context, Supplier<T> batch) {
        return OperationPropagatedContext.call(context.get(), batch);
    }

    private static void run(Supplier<@Nullable PropagatedContext> context, Runnable batch) {
        call(context, () -> {
            batch.run();
            return Boolean.TRUE;
        });
    }

    private record Loader(BeanDefinition<?> definition, Class<?> kind) {
    }
}
