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
import io.micronaut.core.naming.NameResolver;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.core.type.Argument;
import io.micronaut.core.util.SupplierUtil;
import io.micronaut.inject.BeanDefinition;
import io.micronaut.inject.qualifiers.Qualifiers;
import org.dataloader.BatchLoader;
import org.dataloader.BatchLoaderContextProvider;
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
import org.dataloader.instrumentation.DataLoaderInstrumentation;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The batch loader beans that have a {@code @Named} name. Each operation gets a data loader of
 * that name for each of them that it asks for, which a {@link DataLoaderOptions} bean of the
 * same name configures. A loader of the same name that the application registers itself wins.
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

    // that of the options that set none
    private static final BatchLoaderContextProvider NO_PROVIDER =
            DataLoaderOptions.newOptions().build().getBatchLoaderContextProvider();

    private final BeanContext beanContext;
    // more than one bean of a name is a mistake only if the name is used
    private final Map<String, List<Loader>> loaders;

    private BatchLoaderBeans(BeanContext beanContext, Map<String, List<Loader>> loaders) {
        this.beanContext = beanContext;
        this.loaders = loaders;
    }

    /**
     * @param beanContext the bean context
     * @return the batch loader beans
     */
    public static BatchLoaderBeans of(BeanContext beanContext) {
        Map<String, List<Loader>> loaders = new TreeMap<>();
        for (Class<?> kind : KINDS) {
            for (BeanDefinition<?> definition : beanContext.getBeanDefinitions(kind)) {
                String name = name(definition);
                if (name.isEmpty()) {
                    continue;
                }
                List<Loader> named = loaders.computeIfAbsent(name, ignored -> new ArrayList<>(1));
                // a bean of several kinds is found once for each
                if (named.stream().noneMatch(loader -> loader.definition().equals(definition))) {
                    named.add(new Loader(definition, kind));
                }
            }
        }
        return new BatchLoaderBeans(beanContext, loaders);
    }

    // the name of a bean of @EachBean or @EachProperty is not in its annotations
    private static String name(BeanDefinition<?> definition) {
        Optional<String> resolved = definition instanceof NameResolver resolver ? resolver.resolveName() : Optional.empty();
        return resolved.or(() -> definition.stringValue(AnnotationUtil.NAMED)).orElse("");
    }

    private Loader loader(String name) {
        List<Loader> named = loaders.get(name);
        if (named.size() > 1) {
            throw new ConfigurationException("The data loader '" + name + "' is used, but " + named.size()
                    + " batch loader beans have that name: " + named.stream()
                    .map(loader -> loader.definition().getBeanType().getName())
                    .collect(Collectors.joining(", ")) + ". Give each a name of its own");
        }
        return named.get(0);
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
     * @throws ConfigurationException if the types do not fit, or two beans have the name
     */
    public void checkTypes(String name, Argument<?> parameter, String coordinate) {
        if (!loaders.containsKey(name)) {
            return;
        }
        Loader loader = loader(name);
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
     * @param name            the name of one of the loaders
     * @param context         the propagated context of the operation, read when a batch is loaded
     * @param graphQLContext  the GraphQL context of the operation, once it has one
     * @param instrumentation that of the registry that the loader is created for, which it must not
     *                        have too
     * @return a data loader of the operation, whose batch function runs in its context. The bean
     * is created when the first batch is loaded
     */
    DataLoader<?, ?> create(String name, Supplier<@Nullable PropagatedContext> context, @Nullable GraphQLContext graphQLContext,
                            @Nullable DataLoaderInstrumentation instrumentation) {
        DataLoaderOptions configured = beanContext.findBean(DataLoaderOptions.class, Qualifiers.byName(name))
                .orElseGet(() -> DataLoaderOptions.newOptions().build());
        DataLoaderOptions.Builder options = DataLoaderOptions.newOptions(configured);
        if (configured.getBatchLoaderContextProvider() == NO_PROVIDER) {
            options.setBatchLoaderContextProvider(new OperationContextProvider(graphQLContext, null));
        }
        Supplier<Object> bean = SupplierUtil.memoized(() -> beanContext.getBean(loader(name).definition()));
        DataLoader<?, ?> created = DataLoaderFactory.builder()
                .name(name)
                .options(options.build())
                .batchLoadFunction(inOperationContext(loaders.get(name).get(0).kind(), bean, context))
                .build();
        return instrumentation == null
                ? created
                : OperationDataLoaderInstrumentation.withoutInstrumentationOf(created, instrumentation);
    }

    /**
     * @return a batch function of the same kind, which calls the given one in the context of the
     * operation: the thread that dispatches a batch is the one that completed the last value of a
     * level, which may run outside the request
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object inOperationContext(Class<?> kind, Supplier<Object> bean, Supplier<@Nullable PropagatedContext> context) {
        if (kind == MappedBatchLoaderWithContext.class) {
            return (MappedBatchLoaderWithContext) (keys, environment) ->
                    call(context, () -> ((MappedBatchLoaderWithContext) bean.get()).load(keys, environment));
        }
        if (kind == MappedBatchLoader.class) {
            return (MappedBatchLoader) keys ->
                    call(context, () -> ((MappedBatchLoader) bean.get()).load(keys));
        }
        if (kind == BatchPublisherWithContext.class) {
            return (BatchPublisherWithContext) (keys, subscriber, environment) ->
                    run(context, () -> ((BatchPublisherWithContext) bean.get()).load(keys, subscriber, environment));
        }
        if (kind == BatchPublisher.class) {
            return (BatchPublisher) (keys, subscriber) ->
                    run(context, () -> ((BatchPublisher) bean.get()).load(keys, subscriber));
        }
        if (kind == MappedBatchPublisherWithContext.class) {
            return (MappedBatchPublisherWithContext) (keys, subscriber, environment) ->
                    run(context, () -> ((MappedBatchPublisherWithContext) bean.get()).load(keys, subscriber, environment));
        }
        if (kind == MappedBatchPublisher.class) {
            return (MappedBatchPublisher) (keys, subscriber) ->
                    run(context, () -> ((MappedBatchPublisher) bean.get()).load(keys, subscriber));
        }
        if (kind == BatchLoaderWithContext.class) {
            return (BatchLoaderWithContext) (keys, environment) ->
                    call(context, () -> ((BatchLoaderWithContext) bean.get()).load(keys, environment));
        }
        return (BatchLoader) keys -> call(context, () -> ((BatchLoader) bean.get()).load(keys));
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
