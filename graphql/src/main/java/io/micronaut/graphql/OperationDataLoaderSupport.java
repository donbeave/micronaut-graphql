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
import io.micronaut.aop.InterceptedProxy;
import io.micronaut.context.BeanContext;
import io.micronaut.context.BeanProvider;
import io.micronaut.context.BeanRegistration;
import io.micronaut.context.annotation.Prototype;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.order.OrderUtil;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.inject.BeanDefinition;
import org.dataloader.DataLoader;
import org.dataloader.DataLoaderRegistry;
import org.dataloader.instrumentation.DataLoaderInstrumentation;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Resolves and populates the {@link DataLoaderRegistry} for an operation.
 *
 * @since 6.0.0
 */
@Internal
final class OperationDataLoaderSupport {

    private static final Logger LOG = LoggerFactory.getLogger(OperationDataLoaderSupport.class);
    private static final Runnable NOTHING = () -> { };
    private static final Object CALLER_PROVIDER = new Object();

    private final BeanContext beanContext;
    private final @Nullable BeanProvider<DataLoaderRegistry> dataLoaderRegistry;
    private final List<DataLoaderRegistrar> dataLoaderRegistrars;
    private final BatchLoaderBeans loaderBeans;
    // what was logged, so that each is logged once
    private final Set<String> loggedOverrides = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean loggedMissing = new AtomicBoolean();
    @SuppressWarnings("java:S3077") // volatile publishes the reference, and what it refers to is safe to share
    private volatile @Nullable List<DataLoaderInstrumentation> dataLoaderInstrumentations;
    /**
     * The bean definition of the registry provider, or {@link #CALLER_PROVIDER} for a provider that has none.
     */
    @SuppressWarnings("java:S3077") // volatile publishes the reference, and what it refers to is safe to share
    private volatile @Nullable Object dataLoaderRegistryDefinition;

    OperationDataLoaderSupport(BeanContext beanContext,
                               @Nullable BeanProvider<DataLoaderRegistry> dataLoaderRegistry,
                               List<DataLoaderRegistrar> dataLoaderRegistrars) {
        this.beanContext = beanContext;
        this.dataLoaderRegistry = dataLoaderRegistry;
        this.dataLoaderRegistrars = List.copyOf(dataLoaderRegistrars);
        this.loaderBeans = BatchLoaderBeans.of(beanContext);
    }

    /**
     * Resolves the registry bean for an operation and a release callback that destroys
     * operation-scoped beans when execution completes.
     *
     * @return the operation registry holder and release hook
     */
    OperationRegistry operationRegistry() {
        BeanProvider<DataLoaderRegistry> provider = dataLoaderRegistry;
        if (provider == null) {
            return OperationRegistry.NONE;
        }
        Object definition = definition(provider);
        if (!(definition instanceof BeanDefinition<?> beanDefinition) || beanDefinition.isSingleton()) {
            return new OperationRegistry(provider.get(), NOTHING);
        }
        @SuppressWarnings("unchecked")
        BeanRegistration<DataLoaderRegistry> registration = beanContext.getBeanRegistration((BeanDefinition<DataLoaderRegistry>) beanDefinition);
        if (!registration.hasOwnLifecycle()) {
            return new OperationRegistry(registration.bean(), NOTHING);
        }
        // the thread that ends the operation, such as one that times it out, may run outside the request
        PropagatedContext context = PropagatedContext.getOrEmpty();
        AtomicBoolean released = new AtomicBoolean();
        return new OperationRegistry(registration.bean(), () -> {
            if (released.compareAndSet(false, true)) {
                try {
                    ContextCleanup.run(context, () -> beanContext.destroyBean(registration));
                } catch (RuntimeException e) {
                    LOG.warn("The data loader registry of an operation could not be destroyed", e);
                }
            }
        });
    }

    private Object definition(BeanProvider<DataLoaderRegistry> provider) {
        Object definition = dataLoaderRegistryDefinition;
        if (definition == null) {
            try {
                definition = provider.getDefinition();
            } catch (UnsupportedOperationException e) {
                // a provider of the caller's own, such as a lambda
                definition = CALLER_PROVIDER;
            }
            dataLoaderRegistryDefinition = definition;
        }
        return definition;
    }

    /**
     * @return whether each operation gets a registry bean of its own: that of a request scope,
     * which a proxy stands for, is shared by the operations of a WebSocket connection
     */
    private boolean isPerOperation(DataLoaderRegistry beanRegistry) {
        BeanProvider<DataLoaderRegistry> provider = dataLoaderRegistry;
        return !(beanRegistry instanceof InterceptedProxy<?>)
                && provider != null
                && definition(provider) instanceof BeanDefinition<?> definition
                && !definition.isSingleton()
                && definition.getScope().map(Prototype.class::equals).orElse(true);
    }

    void configure(ExecutionInput.Builder builder, GraphQLRequest request) {
        configure(builder, request, dataLoaderRegistry == null ? null : dataLoaderRegistry.get());
    }

    void configure(ExecutionInput.Builder builder, GraphQLRequest request, @Nullable DataLoaderRegistry beanRegistry) {
        DataLoaderRegistry registry;
        if (beanRegistry != null && dataLoaderRegistrars.isEmpty()) {
            // the application's registry bean is used as it is, so that it keeps what it does,
            // such as the schedule of a ScheduledDataLoaderRegistry
            registry = target(beanRegistry);
            addLoaderBeans(builder, registry, isPerOperation(beanRegistry));
        } else {
            registry = dataLoaderRegistry(builder, request, beanRegistry == null ? null : target(beanRegistry));
        }
        if (registry != null) {
            builder.dataLoaderRegistry(registry);
        }
    }

    private void addLoaderBeans(ExecutionInput.Builder builder, DataLoaderRegistry registry, boolean perOperation) {
        if (registry.getKeys().containsAll(loaderBeans.names())) {
            return;
        }
        if (perOperation) {
            RegistrarDataLoaders state = new RegistrarDataLoaders(null);
            state.offerTo(registry, loaderBeans);
            builder.graphQLContext(context -> context.put(RegistrarDataLoaders.KEY, state));
        } else if (loggedMissing.compareAndSet(false, true)) {
            Set<String> missing = new TreeSet<>(loaderBeans.names());
            missing.removeAll(registry.getKeys());
            LOG.info("The DataLoaderRegistry bean is shared by operations, so the batch loader beans {} are not"
                    + " data loaders. To have them, register them in it, or declare it as a @Prototype bean", missing);
        }
    }

    /**
     * The request's data loader registry, when it is not the registry bean as it is: the loaders of
     * the registrars and of the batch loader beans are in a registry of their own, with those of the
     * registry bean, so that a registry bean that is not request scoped is never changed.
     */
    private @Nullable DataLoaderRegistry dataLoaderRegistry(ExecutionInput.Builder builder, GraphQLRequest request,
                                                            @Nullable DataLoaderRegistry registry) {
        if (dataLoaderRegistrars.isEmpty() && loaderBeans.names().isEmpty()) {
            // Avoid allocating a registry when no loaders or registrars exist
            return null;
        }
        DataLoaderInstrumentation instrumentation = dataLoaderInstrumentation();
        // The loaders of the request, including those registered on first use, are instrumented.
        RegistrarDataLoaders registered = new RegistrarDataLoaders(instrumentation);
        for (DataLoaderRegistrar registrar : dataLoaderRegistrars) {
            registrar.registerDataLoaders(registered, request);
        }
        // a registrar's loader wins over the bean of its name
        for (String name : registered.getKeys()) {
            if (loaderBeans.names().contains(name) && loggedOverrides.add(name)) {
                LOG.debug("The data loader '{}' of a DataLoaderRegistrar is used, not the batch loader bean of that name", name);
            }
        }
        if (instrumentation != null) {
            // a data loader that a registrar built with the instrumentations already calls each once
            registered.getDataLoadersMap().forEach((name, loader) -> {
                DataLoader<?, ?> once = OperationDataLoaderInstrumentation.withoutInstrumentationOf(loader, instrumentation);
                if (once != loader) {
                    registered.register(name, once);
                }
            });
        }
        registered.adopt();
        registered.offer(loaderBeans);
        builder.graphQLContext(context -> context.put(RegistrarDataLoaders.KEY, registered));
        if (registry != null) {
            // As DataLoaderRegistry.combine does, the loaders of the registry bean win. A registry
            // bean built with the instrumentations, as the guide shows, does not call them twice.
            registry.getDataLoadersMap().forEach((name, loader) -> registered.register(name, instrumentation == null
                    ? loader
                    : OperationDataLoaderInstrumentation.withoutInstrumentationOf(loader, instrumentation)));
        }
        return registered;
    }

    /**
     * @return the data loader instrumentation beans, chained, or {@code null} if there are none
     */
    private @Nullable DataLoaderInstrumentation dataLoaderInstrumentation() {
        List<DataLoaderInstrumentation> instrumentations = dataLoaderInstrumentations;
        if (instrumentations == null) {
            List<DataLoaderInstrumentation> beans = new ArrayList<>(beanContext.getBeansOfType(DataLoaderInstrumentation.class));
            OrderUtil.sort(beans);
            instrumentations = List.copyOf(beans);
            dataLoaderInstrumentations = instrumentations;
        }
        if (instrumentations.isEmpty()) {
            return null;
        }
        return instrumentations.size() == 1 ? instrumentations.get(0) : new OperationDataLoaderInstrumentation(instrumentations);
    }

    /**
     * The registry of the current request, rather than the proxy of a request-scoped bean, which
     * looks for the current request each time it is called: GraphQL Java dispatches the registry on
     * the thread that completed the last value it waited for, which may run outside the request.
     */
    private static DataLoaderRegistry target(DataLoaderRegistry registry) {
        return registry instanceof InterceptedProxy<?> proxy && proxy.interceptedTarget() instanceof DataLoaderRegistry target
                ? target
                : registry;
    }

    /**
     * @param registry the registry bean of an operation, if any
     * @param release  what releases it when the operation ends
     */
    record OperationRegistry(@Nullable DataLoaderRegistry registry, Runnable release) {
        static final OperationRegistry NONE = new OperationRegistry(null, NOTHING);
    }
}
