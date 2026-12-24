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
package io.micronaut.graphql.binding

import graphql.ExecutionResult
import graphql.GraphQL
import graphql.incremental.IncrementalExecutionResult
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.DataLoaderRegistrar
import io.micronaut.graphql.GraphQLExecutor
import io.micronaut.graphql.GraphQLRequest
import io.micronaut.graphql.annotation.Batched
import io.micronaut.graphql.annotation.Field
import io.micronaut.graphql.annotation.GraphQLApi
import io.micronaut.graphql.annotation.Query
import io.micronaut.graphql.annotation.Source
import io.micronaut.graphql.annotation.Subscription
import io.micronaut.scheduling.TaskExecutors
import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.dataloader.DataLoaderFactory
import org.dataloader.DataLoaderRegistry
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The setting {@code graphql.execution.data-loaders.dispatch}. An operation that hangs never
 * completes, so every wait here has a timeout: a short one where the hang is expected.
 */
class DataLoaderDispatchSettingSpec extends Specification {

    static final String SPEC = "DataLoaderDispatchSettingSpec"

    @Shared
    @AutoCleanup
    ApplicationContext level = run([:])

    @Shared
    @AutoCleanup
    ApplicationContext chaining = run(["graphql.execution.data-loaders.dispatch": "chaining"])

    void "a load that starts late completes with chaining: #fields"() {
        when:
        ExecutionResult result = execute(chaining, "{ books { $fields } }")

        then:
        result.errors.isEmpty()
        result.getData() == [books: books]

        where:
        fields           | books
        "chained"        | [[chained: "name name 1"], [chained: "name name 2"]]
        "name offloaded" | [[name: "name 1", offloaded: "name late 1"], [name: "name 2", offloaded: "name late 2"]]
        "name joined"    | [[name: "name 1", joined: "name late 1"], [name: "name 2", joined: "name late 2"]]
    }

    void "a load that starts late is never dispatched by level: #fields"() {
        when:
        execute(level, "{ books { $fields } }", 500)

        then:
        thrown(TimeoutException)

        where:
        fields << ["chained", "name offloaded", "name joined"]
    }

    void "a batched field is loaded with #mode"() {
        when:
        ExecutionResult result = execute(context(mode), "{ books { tag } }")

        then:
        result.errors.isEmpty()
        result.getData() == [books: [[tag: "tag 1"], [tag: "tag 2"]]]

        where:
        mode << ["level", "chaining"]
    }

    void "a subscription completes its chained loads with chaining"() {
        expect:
        events(chaining, 10_000) == [[ticks: [chained: "name name 1"]]]
    }

    void "a subscription with a chained load hangs by level"() {
        when:
        events(level, 500)

        then: "Reactor's blocking read times out"
        thrown(IllegalStateException)
    }

    void "a deferred chained load completes with chaining"() {
        expect:
        deferred(chaining, 10_000).toString().contains("name name 1")
    }

    void "a deferred chained load hangs by level"() {
        when:
        deferred(level, 500)

        then: "Reactor's blocking read times out"
        thrown(IllegalStateException)
    }

    void "an input that turns exhausted dispatching on keeps it"() {
        when:
        ExecutionResult result = execute(chaining, "{ books { chained } }", 10_000) {
            it.enableDataLoaderExhaustedDispatching(true)
        }

        then:
        result.errors.isEmpty()
        result.getData() == [books: [[chained: "name name 1"], [chained: "name name 2"]]]
    }

    void "an input that turns chaining off keeps it off"() {
        when:
        execute(chaining, "{ books { chained } }", 500) {
            it.enableDataLoaderChaining(false)
        }

        then:
        thrown(TimeoutException)
    }

    private static String expected(String field, String name) {
        field == "chained" ? "name " + name : name
    }

    private ApplicationContext context(String mode) {
        mode == "level" ? level : chaining
    }

    private static ApplicationContext run(Map<String, Object> properties) {
        ApplicationContext.run(["spec.name": SPEC, "graphql.execution.incremental.enabled": true] + properties)
    }

    private static ExecutionResult execute(ApplicationContext context, String query, long timeout = 10_000,
                                           Closure<?> dataLoaderConfig = null) {
        context.getBean(Api).dispatched = new CountDownLatch(1)
        GraphQLRequest request = GraphQLRequest.builder(query).incrementalDelivery(true).build()
        if (dataLoaderConfig != null) {
            request.configureExecutionInput { input ->
                dataLoaderConfig.call(GraphQL.unusualConfiguration(input).dataloaderConfig())
            }
        }
        CompletableFuture<ExecutionResult> result = context.getBean(GraphQLExecutor).execute(request).toCompletableFuture()
        try {
            return result.get(timeout, TimeUnit.MILLISECONDS)
        } catch (TimeoutException e) {
            result.cancel(false)
            throw e
        }
    }

    private static List<Object> events(ApplicationContext context, long timeout) {
        ExecutionResult result = execute(context, "subscription { ticks { chained } }")
        Flux.from((Publisher<ExecutionResult>) result.getData())
                .map { it.getData() }
                .collectList()
                .block(Duration.ofMillis(timeout))
    }

    private static List<Object> deferred(ApplicationContext context, long timeout) {
        IncrementalExecutionResult result = (IncrementalExecutionResult) execute(context, "{ books { id ... @defer { chained } } }")
        Flux.from(result.incrementalItemPublisher)
                .map { it.toSpecification() }
                .collectList()
                .block(Duration.ofMillis(timeout))
    }

    @Introspected
    static record Book(String id) {
    }

    @Singleton
    @Requires(property = "spec.name", value = SPEC)
    static class Schema implements TypeDefinitionRegistryConfigurer {
        @Override
        void configure(TypeDefinitionRegistry registry) {
            registry.merge(new SchemaParser().parse("""
                type Query { books: [Book] }
                type Subscription { ticks: Book }
                type Book { id: String, tag: String, name: String, chained: String, offloaded: String, joined: String }
            """))
        }
    }

    @Singleton
    @Requires(property = "spec.name", value = SPEC)
    static class Registrar implements DataLoaderRegistrar {
        private final Api api

        Registrar(Api api) {
            this.api = api
        }

        @Override
        void registerDataLoaders(DataLoaderRegistry registry, GraphQLRequest request) {
            BatchLoader<String, String> names = { List<String> keys ->
                api.dispatched.countDown()
                CompletableFuture.supplyAsync { keys.collect { "name " + it } }
            }
            registry.register("names", DataLoaderFactory.newDataLoader(names))
        }

        @Override
        Set<String> getDataLoaderNames() {
            return ["names"] as Set
        }
    }

    @GraphQLApi
    @Requires(property = "spec.name", value = SPEC)
    static class Api {

        volatile CountDownLatch dispatched

        @Query
        List<Book> books() {
            return [new Book("1"), new Book("2")]
        }

        @Subscription
        Publisher<Book> ticks() {
            return Flux.just(new Book("1"))
        }

        @Field
        @Batched
        List<String> tag(@Source List<Book> books) {
            return books.collect { "tag " + it.id() }
        }

        @Field
        CompletionStage<String> name(@Source Book book, DataLoader<String, String> names) {
            return names.load(book.id())
        }

        @Field
        CompletionStage<String> chained(@Source Book book, DataLoader<String, String> names) {
            return names.load(book.id()).thenCompose { names.load(it) }
        }

        @Field
        @ExecuteOn(TaskExecutors.BLOCKING)
        CompletionStage<String> offloaded(@Source Book book, DataLoader<String, String> names) {
            awaitDispatch()
            return names.load("late " + book.id())
        }

        @Field
        @ExecuteOn(TaskExecutors.BLOCKING)
        String joined(@Source Book book, DataLoader<String, String> names) {
            awaitDispatch()
            return names.load("late " + book.id()).join()
        }

        /**
         * Waits until the loads of the field "name", on the same level, have been dispatched, so
         * that the load made next is one that starts late.
         */
        private void awaitDispatch() {
            assert dispatched.await(10, TimeUnit.SECONDS)
        }
    }
}
