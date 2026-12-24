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

import graphql.ExceptionWhileDataFetching;
import graphql.GraphQLContext;
import graphql.execution.DataFetcherResult;
import graphql.language.OperationDefinition;
import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.DataFetchingEnvironmentImpl;
import graphql.schema.DataFetchingFieldSelectionSet;
import graphql.schema.GraphQLFieldDefinition;
import io.micronaut.core.convert.ConversionService;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.GraphQLRequest;
import io.micronaut.graphql.InFlightFetches;
import io.micronaut.graphql.OperationContextProvider;
import io.micronaut.graphql.OperationPropagatedContext;
import io.micronaut.graphql.StreamErrors;
import io.micronaut.graphql.annotation.Batched;
import io.micronaut.graphql.annotation.ContextValue;
import io.micronaut.graphql.annotation.Source;
import io.micronaut.http.HttpRequest;
import org.dataloader.BatchLoaderEnvironment;
import org.dataloader.BatchLoaderWithContext;
import org.dataloader.DataLoader;
import org.dataloader.DataLoaderFactory;
import org.dataloader.DataLoaderOptions;
import org.dataloader.DataLoaderRegistry;
import org.dataloader.MappedBatchLoaderWithContext;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The data fetcher of a field that a {@link Batched} method resolves. Each request gets a
 * {@link DataLoader} for the field the first time the field is fetched, so the method is
 * called once for all the objects of a level of the response. In a subscription, the objects
 * are cached only until their values are loaded, so that each event loads its own.
 *
 * <p>A field with arguments has a data loader for each set of argument values, as one call of
 * the method can take only one set. In a subscription such a data loader is removed once it
 * has no object left to load, so that values that are not equal to earlier ones do not pile
 * up.</p>
 *
 * @since 6.0.0
 */
final class BatchedDataFetcher implements DataFetcher<CompletableFuture<Object>> {

    private final String key;
    private final ResolverMethod method;
    private final BatchBinder[] binders;
    /**
     * Binds each parameter that is a field argument, and is {@code null} for the others.
     */
    private final ResolverDataFetcher.@Nullable ParameterBinder[] argumentBinders;
    private final boolean hasArguments;
    private final boolean mapped;
    private final boolean sourceIsSet;
    private final DataLoaderOptions baseOptions;
    private final @Nullable ConversionService formatter;
    private final @Nullable BatchPartialResults partialResults;

    /**
     * @param key            the key of the data loader, the type and field name
     * @param method         the batch method
     * @param converter      converts arguments, and the values of a method with {@code @Format}
     * @param partialResults reads the values of a method that fails, or {@code null} if no
     *                       exception has any
     */
    BatchedDataFetcher(String key, ResolverMethod method, InputConverter converter, @Nullable BatchPartialResults partialResults) {
        this.key = key;
        this.method = method;
        this.partialResults = partialResults;
        // the value of each object of a method with @Format is formatted into a string, as a
        // field that is not batched formats it
        this.formatter = FormattedValues.isFormatted(method.method().getAnnotationMetadata())
                ? converter.conversionService() : null;
        Argument<?>[] arguments = method.method().getArguments();
        this.binders = new BatchBinder[arguments.length];
        this.argumentBinders = new ResolverDataFetcher.ParameterBinder[arguments.length];
        boolean isSet = false;
        boolean takesArguments = false;
        for (int i = 0; i < arguments.length; i++) {
            if (arguments[i].getAnnotationMetadata().hasAnnotation(Source.class)
                    && Set.class.isAssignableFrom(arguments[i].getType())) {
                isSet = true;
            }
            BatchBinder binder = batchBinder(arguments[i]);
            if (binder == null) {
                argumentBinders[i] = ResolverDataFetcher.binder(arguments[i], converter, false, method.method().getDeclaringType());
                takesArguments = true;
            } else {
                binders[i] = binder;
            }
        }
        this.hasArguments = takesArguments;
        this.sourceIsSet = isSet;
        this.mapped = Map.class.isAssignableFrom(valueType(method));
        int maxBatchSize = method.method().intValue(Batched.class, "maxBatchSize").orElse(0);
        this.baseOptions = maxBatchSize > 0
                ? DataLoaderOptions.newOptions().setMaxBatchSize(maxBatchSize).build()
                : DataLoaderOptions.newOptions().build();
    }

    @Override
    public CompletableFuture<Object> get(DataFetchingEnvironment environment) {
        DataLoaderRegistry registry = environment.getDataLoaderRegistry();
        GraphQLContext graphQLContext = environment.getGraphQlContext();
        GraphQLRequest request = graphQLContext.get(GraphQLRequest.class);
        OperationDefinition operation = environment.getOperationDefinition();
        boolean subscription = operation != null && operation.getOperation() == OperationDefinition.Operation.SUBSCRIPTION;
        Map<ArgumentValues, ArgumentLoader> argumentLoadersOfOperation = null;
        ArgumentValues argumentValues = null;
        String loaderKey = key;
        if (hasArguments) {
            Map<ArgumentValues, ArgumentLoader> loaders = graphQLContext.computeIfAbsent(this, fetcher -> new ConcurrentHashMap<>());
            argumentValues = new ArgumentValues(environment.getArguments());
            // counts this object in one step with finding the data loader, which keeps it registered
            ArgumentLoader argumentLoader = loaders.compute(argumentValues, (values, existing) -> existing == null
                    ? new ArgumentLoader(values, register(registry, loaders.size(), request, graphQLContext, environment), 1)
                    : new ArgumentLoader(existing.values(), existing.key(), existing.pending() + 1));
            loaderKey = argumentLoader.key();
            // the stored values, which find the entry again by identity
            argumentValues = argumentLoader.values();
            argumentLoadersOfOperation = loaders;
        } else {
            registry.computeIfAbsent(key, name -> dataLoader(name, request, graphQLContext, null));
        }
        // loaded through the environment, so that GraphQL Java sees the load in each of its dispatch modes
        DataLoader<Object, Object> loader = environment.getDataLoader(loaderKey);
        Object source = environment.getSource();
        CompletableFuture<Object> value = loader.load(source);
        if (partialResults != null) {
            value = value.thenApply(result -> result instanceof PartialValue partial ? partial.fetched(environment) : result);
        }
        if (formatter != null) {
            value = value.thenApply(this::format);
        }
        if (!subscription) {
            return value;
        }
        // GraphQL Java executes each event of a subscription with the same data loader, whose
        // cache would hold the objects of every event for as long as the subscription lasts, and
        // give a later event the value an equal object had in an earlier one: an object is
        // cached only until its value is loaded, so the objects of one level of an event are
        // still loaded at once
        Map<ArgumentValues, ArgumentLoader> loaders = argumentLoadersOfOperation;
        ArgumentValues values = argumentValues;
        return value.whenComplete((result, error) -> {
            loader.clear(source);
            if (loaders != null && values != null) {
                release(registry, loaders, values);
            }
        });
    }

    /**
     * Registers the data loader of a set of argument values under the first free key from the
     * count of the other sets, so that the keys stay the same from one operation to the next.
     */
    private String register(DataLoaderRegistry registry, int others, @Nullable GraphQLRequest request,
                            GraphQLContext graphQLContext, DataFetchingEnvironment environment) {
        // no more of the environment, whose source a subscription would hold for as long as it lasts
        FieldArguments fieldArguments = new FieldArguments(environment.getFieldDefinition(), environment.getArguments(),
                environment.getLocale());
        AtomicBoolean created = new AtomicBoolean();
        for (int i = others + 1; ; i++) {
            String loaderKey = key + "#" + i;
            registry.computeIfAbsent(loaderKey, name -> {
                created.set(true);
                return dataLoader(name, request, graphQLContext, fieldArguments);
            });
            if (created.get()) {
                return loaderKey;
            }
        }
    }

    private static void release(DataLoaderRegistry registry, Map<ArgumentValues, ArgumentLoader> loaders, ArgumentValues values) {
        loaders.computeIfPresent(values, (ignored, existing) -> {
            if (existing.pending() > 1) {
                return new ArgumentLoader(existing.values(), existing.key(), existing.pending() - 1);
            }
            registry.unregister(existing.key());
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private DataLoader<?, ?> dataLoader(String name, @Nullable GraphQLRequest request, GraphQLContext graphQLContext,
                                        @Nullable FieldArguments fieldArguments) {
        DataLoaderOptions options = DataLoaderOptions.newOptions(baseOptions)
                // named by the field alone for metrics and traces, as argument values can be personal data
                .setBatchLoaderContextProvider(new OperationContextProvider(graphQLContext, key))
                .build();
        // a batch is dispatched on whichever thread completes the last object of a level
        PropagatedContext propagatedContext = graphQLContext.get(PropagatedContext.class);
        if (mapped) {
            MappedBatchLoaderWithContext<Object, Object> loader = (keys, environment) ->
                    (CompletionStage<Map<Object, Object>>) (CompletionStage<?>) load(
                            sourceIsSet ? keys : new ArrayList<>(keys), environment, request, graphQLContext, propagatedContext,
                            fieldArguments);
            return DataLoaderFactory.newMappedDataLoader(name, loader, options);
        }
        BatchLoaderWithContext<Object, Object> loader = (keys, environment) ->
                (CompletionStage<List<Object>>) (CompletionStage<?>) load(keys, environment, request, graphQLContext, propagatedContext,
                        fieldArguments);
        return DataLoaderFactory.newDataLoader(name, loader, options);
    }

    private CompletionStage<?> load(Collection<?> keys, BatchLoaderEnvironment environment, @Nullable GraphQLRequest request,
                                    GraphQLContext graphQLContext, @Nullable PropagatedContext propagatedContext,
                                    @Nullable FieldArguments fieldArguments) {
        DataFetchingEnvironment fieldEnvironment = fieldArguments == null ? null : fieldArguments.environment(graphQLContext);
        Object[] arguments = new Object[binders.length];
        for (int i = 0; i < binders.length; i++) {
            ResolverDataFetcher.ParameterBinder argumentBinder = argumentBinders[i];
            // field arguments are converted for each batch, so that no batch sees what another changed
            arguments[i] = argumentBinder == null
                    ? binders[i].bind(keys, environment, request)
                    : OperationPropagatedContext.call(propagatedContext, () -> argumentBinder.bind(Objects.requireNonNull(fieldEnvironment)));
        }
        Object result;
        try {
            result = method.invoke(arguments, ResolverMethod.ResultAdapter.batch(method.singleValued()), propagatedContext);
        } catch (Throwable e) {
            Object partial = partialValues(e, keys, propagatedContext);
            if (partial == null) {
                throw e;
            }
            return CompletableFuture.completedFuture(partial);
        }
        // cancelling the values that the fields loaded does not reach the result, of which the
        // data loader holds a dependent stage: it is cancelled when the operation is cancelled
        InFlightFetches.register(graphQLContext, result);
        return result instanceof CompletionStage<?> stage ? values(stage, keys, propagatedContext) : CompletableFuture.completedFuture(values(result, keys));
    }

    private CompletionStage<Object> values(CompletionStage<?> stage, Collection<?> keys, @Nullable PropagatedContext propagatedContext) {
        CompletionStage<Object> values = stage.thenApply(result -> values(result, keys));
        return partialResults == null ? values : values.exceptionally(e -> {
            Object partial = partialValues(e, keys, propagatedContext);
            if (partial == null) {
                throw e instanceof CompletionException completion ? completion : new CompletionException(e);
            }
            return partial;
        });
    }

    /**
     * @return the result of the method as the data loader takes it
     */
    private Object values(@Nullable Object result, Collection<?> keys) {
        if (mapped) {
            return result == null ? Map.of() : result;
        }
        return normalizePositional(result, keys);
    }

    /**
     * Gives each object of a batch whose method failed its own of the values that the exception
     * has. The exception is reported once, by the first field that gets its value, as that of a
     * method that is not batched is; when the values are not those of the objects, such as a list
     * of another size, each field reports it, without a value.
     *
     * @return the values as the data loader takes them, or {@code null} if the exception has none
     */
    private @Nullable Object partialValues(Throwable e, Collection<?> keys, @Nullable PropagatedContext propagatedContext) {
        Throwable failure = StreamErrors.unwrap(e);
        // read in the context of the operation, which the thread that fails the batch need not have
        Object results = partialResults == null ? null
                : OperationPropagatedContext.call(propagatedContext, () -> partialResults.read(failure));
        if (results == null) {
            return null;
        }
        List<?> positional = positional(results, keys);
        AtomicBoolean reported = positional == null ? null : new AtomicBoolean();
        List<Object> values = new ArrayList<>(keys.size());
        for (int i = 0; i < keys.size(); i++) {
            values.add(new PartialValue(positional == null ? null : positional.get(i), failure, reported));
        }
        if (!mapped) {
            return values;
        }
        Map<Object, Object> valuesByObject = LinkedHashMap.newLinkedHashMap(keys.size());
        Iterator<Object> value = values.iterator();
        for (Object source : keys) {
            valuesByObject.put(source, value.next());
        }
        return valuesByObject;
    }

    /**
     * @return a value for each object, in order, or {@code null} if the values are not those of the
     * objects
     */
    private static @Nullable List<?> positional(Object results, Collection<?> keys) {
        if (results instanceof Map<?, ?> map) {
            return positional(map, keys);
        }
        return results instanceof List<?> list && list.size() == keys.size() ? list : null;
    }

    private static List<@Nullable Object> positional(Map<?, ?> values, Collection<?> keys) {
        List<@Nullable Object> positional = new ArrayList<>(keys.size());
        for (Object key : keys) {
            positional.add(values.get(key));
        }
        return positional;
    }

    private @Nullable Object format(@Nullable Object value) {
        if (value instanceof DataFetcherResult<?> fetcherResult) {
            return fetcherResult.map(data -> FormattedValues.format(data, method.method().getAnnotationMetadata(), formatter));
        }
        return FormattedValues.format(value, method.method().getAnnotationMetadata(), formatter);
    }

    private static Object normalizePositional(@Nullable Object result, Collection<?> keys) {
        if (result == null) {
            return Collections.nCopies(keys.size(), null);
        }
        if (result instanceof Map<?, ?> map) {
            // the declared result does not say that it is a map, such as that of a class of its own
            // that extends CompletableFuture<Map<Book, String>>: the values are looked up by each
            // object, as a mapped data loader does
            return positional(map, keys);
        }
        if (result instanceof List<?> list && list.isEmpty() && !keys.isEmpty()) {
            return Collections.nCopies(keys.size(), null);
        }
        return result;
    }

    /**
     * @param method a batch method
     * @return the type of the values the method gives, past any async or reactive wrapper, or
     * {@code Object} if the wrapper is a class that does not declare it as its own type argument
     */
    static Class<?> valueType(ResolverMethod method) {
        Argument<?> returnType = ResolverMethod.declaredResultArgument(method.method());
        if (method.singleValued()) {
            // the whole batch, later
            return returnType.getFirstTypeVariable().<Class<?>>map(Argument::getType).orElse(Object.class);
        }
        if (returnType.isAsyncOrReactive()) {
            // a stream of the value of each object, in order
            return List.class;
        }
        return returnType.getType();
    }

    /**
     * @return what binds a parameter that is of the whole batch, or {@code null} for a field argument
     */
    private static @Nullable BatchBinder batchBinder(Argument<?> argument) {
        Class<?> type = argument.getType();
        if (argument.getAnnotationMetadata().hasAnnotation(Source.class)) {
            return Set.class.isAssignableFrom(type) ? BatchedDataFetcher::bindSet : (keys, environment, request) -> keys;
        }
        if (type.getName().equals(KotlinSupport.CONTINUATION)) {
            return (keys, environment, request) -> null;
        }
        if (type == BatchLoaderEnvironment.class) {
            return (keys, environment, request) -> environment;
        }
        BatchBinder binder = requestBinder(argument);
        if (binder == null && (argument.getAnnotationMetadata().hasAnnotation(ContextValue.class)
                || type == DataFetchingEnvironment.class || type == DataFetchingFieldSelectionSet.class
                || type == GraphQLContext.class || type == DataLoader.class)) {
            // each of these belongs to one object of the batch, or has a place in the BatchLoaderEnvironment
            throw new IllegalStateException("A @Batched method is called for many objects at once, so it cannot take a @ContextValue,"
                    + " DataFetchingEnvironment, DataFetchingFieldSelectionSet, GraphQLContext or DataLoader parameter,"
                    + " such as " + argument.getName() + ". BatchLoaderEnvironment.getContext() is the GraphQLContext");
        }
        return binder;
    }

    private static Object bindSet(Collection<?> keys, BatchLoaderEnvironment environment, @Nullable GraphQLRequest request) {
        return keys instanceof LinkedHashSet<?> set ? set : new LinkedHashSet<>(keys);
    }

    private static @Nullable BatchBinder requestBinder(Argument<?> argument) {
        Class<?> type = argument.getType();
        if (type == GraphQLRequest.class) {
            return (keys, environment, request) -> request;
        }
        if (type == Locale.class) {
            return (keys, environment, request) -> request == null ? null : request.getLocale();
        }
        if (HttpRequest.class.isAssignableFrom(type)) {
            return (keys, environment, request) -> httpRequest(environment, request);
        }
        PrincipalBinding principal = PrincipalBinding.of(argument);
        if (principal != null) {
            return (keys, environment, request) -> environment.getContext() instanceof GraphQLContext context
                    ? principal.bind(context) : principal.bind(httpRequest(environment, request));
        }
        return null;
    }

    /**
     * @return the HTTP request, as a resolver method that is not batched sees it
     */
    private static @Nullable HttpRequest<?> httpRequest(BatchLoaderEnvironment environment, @Nullable GraphQLRequest request) {
        if (environment.getContext() instanceof GraphQLContext context) {
            return PrincipalBinding.httpRequest(context);
        }
        return request == null ? null : request.getHttpRequest();
    }

    /**
     * The data loader of a set of argument values.
     *
     * @param values  the values, as the instance that the entry is stored under
     * @param key     its key in the registry
     * @param pending how many fields were loaded with it and have no value yet
     */
    private record ArgumentLoader(ArgumentValues values, String key, int pending) {
    }

    /**
     * What the argument binders read of the field that a data loader of argument values was
     * registered for.
     *
     * @param definition the definition of the field
     * @param values     the values of its arguments
     * @param locale     the locale of the operation
     */
    private record FieldArguments(GraphQLFieldDefinition definition, Map<String, Object> values, Locale locale) {

        /**
         * @return an environment with its own maps and lists, so that no batch sees what another
         * changed
         */
        DataFetchingEnvironment environment(GraphQLContext graphQLContext) {
            Map<String, Object> copies = LinkedHashMap.newLinkedHashMap(values.size());
            values.forEach((name, value) -> copies.put(name, copy(value)));
            return DataFetchingEnvironmentImpl.newDataFetchingEnvironment()
                    .fieldDefinition(definition)
                    .arguments(copies)
                    .graphQLContext(graphQLContext)
                    .locale(locale)
                    .build();
        }

        /**
         * Copies the maps and lists that input objects, lists and JSON values are coerced to. A
         * value of another class, such as a collection of a custom scalar, is kept as it is.
         */
        private static @Nullable Object copy(@Nullable Object value) {
            if (value != null && (value.getClass() == LinkedHashMap.class || value.getClass() == HashMap.class)) {
                Map<?, ?> map = (Map<?, ?>) value;
                Map<Object, Object> copies = LinkedHashMap.newLinkedHashMap(map.size());
                map.forEach((key, element) -> copies.put(key, copy(element)));
                return copies;
            }
            if (value != null && value.getClass() == ArrayList.class) {
                List<?> list = (List<?>) value;
                List<Object> copies = new ArrayList<>(list.size());
                list.forEach(element -> copies.add(copy(element)));
                return copies;
            }
            return value;
        }
    }

    /**
     * The argument values of a field, as GraphQL Java coerced them: an omitted argument is not
     * an explicit null. The hash is taken once, so that an entry is still found when a resolver
     * changes a value that it was given, such as that of a custom scalar.
     */
    private static final class ArgumentValues {

        private final Map<String, Object> values;
        private final int hash;

        private ArgumentValues(Map<String, Object> values) {
            this.values = values;
            this.hash = values.hashCode();
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof ArgumentValues that && hash == that.hash && values.equals(that.values);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    /**
     * The value of an object of a batch whose method failed.
     *
     * @param value    the value that the exception has for the object
     * @param failure  the exception
     * @param reported whether a field has reported the exception, for all the objects of the batch,
     *                 or {@code null} if each field reports it
     */
    private record PartialValue(@Nullable Object value, Throwable failure, @Nullable AtomicBoolean reported) {

        @Nullable Object fetched(DataFetchingEnvironment environment) {
            if (reported != null && !reported.compareAndSet(false, true)) {
                return value;
            }
            return DataFetcherResult.newResult()
                    .data(value)
                    .error(new ExceptionWhileDataFetching(environment.getExecutionStepInfo().getPath(), failure,
                            environment.getField().getSourceLocation()))
                    .build();
        }
    }

    /**
     * Binds a parameter of a batch method.
     */
    @FunctionalInterface
    private interface BatchBinder {
        @Nullable Object bind(Collection<?> keys, BatchLoaderEnvironment environment, @Nullable GraphQLRequest request);
    }
}
