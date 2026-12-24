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
package io.micronaut.graphql

import graphql.ExecutionResult
import graphql.GraphQL
import graphql.GraphQLContext
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.EachBean
import io.micronaut.context.annotation.EachProperty
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Parameter
import io.micronaut.context.annotation.Prototype
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.ConfigurationException
import io.micronaut.core.annotation.Introspected
import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.core.propagation.PropagatedContextElement
import io.micronaut.graphql.annotation.Field
import io.micronaut.graphql.annotation.GraphQLApi
import io.micronaut.graphql.annotation.Query
import io.micronaut.graphql.annotation.Source
import io.micronaut.graphql.annotation.Subscription
import io.micronaut.graphql.binding.TypeDefinitionRegistryConfigurer
import io.micronaut.http.HttpRequest
import io.micronaut.http.context.ServerRequestContext
import io.micronaut.runtime.http.scope.RequestScope
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.BatchLoaderContextProvider
import org.dataloader.BatchLoaderEnvironment
import org.dataloader.BatchLoaderWithContext
import org.dataloader.DataLoader
import org.dataloader.DataLoaderFactory
import org.dataloader.DataLoaderOptions
import org.dataloader.DataLoaderRegistry
import org.dataloader.MappedBatchLoader
import org.dataloader.BatchPublisher
import org.dataloader.BatchPublisherWithContext
import org.dataloader.MappedBatchLoaderWithContext
import org.dataloader.MappedBatchPublisher
import org.dataloader.MappedBatchPublisherWithContext
import org.dataloader.registries.ScheduledDataLoaderRegistry
import org.dataloader.instrumentation.DataLoaderInstrumentation
import org.dataloader.instrumentation.DataLoaderInstrumentationContext
import org.reactivestreams.Subscriber
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import spock.lang.Specification

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Supplier

class BatchLoaderBeanSpec extends Specification {

    static final String SPEC = "BatchLoaderBeanSpec"

    static final List<List<String>> BATCHES = Collections.synchronizedList([])
    static final AtomicInteger CREATED = new AtomicInteger()

    void setup() {
        BATCHES.clear()
        CREATED.set(0)
    }

    private static ApplicationContext run(Map<String, Object> properties = [:]) {
        ApplicationContext.run(["spec.name": SPEC] + properties)
    }

    private static Map<String, Object> execute(ApplicationContext context, String query) {
        ExecutionResult result = context.getBean(GraphQLExecutor).execute(GraphQLRequest.builder(query).build())
                .toCompletableFuture().get(10, TimeUnit.SECONDS)
        assert result.errors.isEmpty()
        result.data
    }

    void "a named batch loader bean is a data loader of each operation"() {
        given:
        ApplicationContext context = run()

        when:
        Map<String, Object> data = execute(context, '{ a: name(id: "1") b: name(id: "2") c: name(id: "1") }')
        execute(context, '{ name(id: "1") }')

        then: "one batch per operation, and nothing cached between them"
        data == [a: "name-1", b: "name-2", c: "name-1"]
        BATCHES == [["1", "2"], ["1"]]

        cleanup:
        context.close()
    }

    void "the batch function runs in the context of the operation and has its GraphQL context"() {
        given:
        ApplicationContext context = run()

        when:
        Map<String, Object> data = PropagatedContext.getOrEmpty().plus(new User("alice"))
                .propagate({ execute(context, '{ user: who(id: "1") }') } as Supplier)

        then:
        data == [user: "alice true"]

        cleanup:
        context.close()
    }

    void "a #kind.simpleName bean is a data loader that runs in the context of the operation"() {
        given:
        ApplicationContext context = run("spec.kind": kind.simpleName)

        when:
        ExecutionResult result = PropagatedContext.getOrEmpty().plus(new User("alice")).propagate({
            context.getBean(GraphQLExecutor).execute(GraphQLRequest.builder('{ later { kind } }').build())
                    .toCompletableFuture().get(10, TimeUnit.SECONDS)
        } as Supplier)

        then:
        result.errors.isEmpty()
        result.data == [later: [kind: "alice"]]

        cleanup:
        context.close()

        where:
        kind << [BatchLoader, BatchLoaderWithContext, MappedBatchLoader, MappedBatchLoaderWithContext,
                 BatchPublisher, BatchPublisherWithContext, MappedBatchPublisher, MappedBatchPublisherWithContext]
    }

    void "a batch loader bean without a name is left alone"() {
        given:
        ApplicationContext context = run()

        expect:
        execute(context, '{ registered(name: "unnamed") other: registered(name: "name") }') == [registered: false, other: true]

        cleanup:
        context.close()
    }

    void "a loader bean is created only for an operation that asks for its loader"() {
        given:
        ApplicationContext context = run("spec.prototype": true)

        when:
        execute(context, '{ name(id: "1") }')

        then:
        CREATED.get() == 0

        when: "a prototype is created for each operation that asks"
        execute(context, '{ a: counted(id: "1") b: counted(id: "2") }')
        execute(context, '{ counted(id: "1") }')

        then:
        CREATED.get() == 2

        cleanup:
        context.close()
    }

    void "a request scoped loader bean is the bean of the request"() {
        given:
        ApplicationContext context = run("spec.request": true)
        Supplier<Map<String, Object>> operation = { execute(context, '{ a: scoped(id: "1") b: scoped(id: "2") }') }

        when:
        Map<String, Object> first = ServerRequestContext.with(HttpRequest.GET("/"), operation)
        Map<String, Object> second = ServerRequestContext.with(HttpRequest.GET("/"), operation)

        then:
        first == [a: "1:1", b: "1:2"]
        second == [a: "2:1", b: "2:2"]

        cleanup:
        context.close()
    }

    void "a DataLoaderOptions bean of the same name configures the loader"() {
        given:
        ApplicationContext context = run("spec.options": true)

        when:
        execute(context, '{ a: name(id: "1") b: name(id: "2") }')

        then:
        BATCHES == [["1"], ["2"]]

        cleanup:
        context.close()
    }

    void "each event of a subscription loads afresh"() {
        given:
        ApplicationContext context = run()

        when:
        ExecutionResult result = context.getBean(GraphQLExecutor)
                .execute(GraphQLRequest.builder('subscription { events { name } }').build())
                .toCompletableFuture().get(10, TimeUnit.SECONDS)
        List<ExecutionResult> events = Flux.from(result.<Publisher<ExecutionResult>> getData()).collectList().block()

        then:
        events*.getData() == [[events: [name: "name-1"]], [events: [name: "name-1"]]]
        BATCHES == [["1"], ["1"]]

        cleanup:
        context.close()
    }

    void "a registry bean that registers the loader bean itself is used as it is"() {
        given:
        ApplicationContext context = run("spec.registry": true)

        expect:
        execute(context, '{ registry }') == [registry: true]
        execute(context, '{ name(id: "1") }') == [name: "name-1"]

        cleanup:
        context.close()
    }

    void "startup fails for #problem"() {
        given:
        ApplicationContext context = run("spec.broken": broken)

        when:
        context.getBean(GraphQL)

        then:
        def e = thrown(Exception)
        e.cause instanceof ConfigurationException
        parts.every { e.cause.message.contains(it) }

        cleanup:
        context.close()

        where:
        problem                  | broken      | parts
        "two beans of a used name" | "twice"   | ["'name' is used, but 2 batch loader beans", "NameLoader", "SecondNameLoader"]
        "a name no loader has"   | "missing"   | ["'unnamed'", "Query.unnamed", "@Named"]
        "a key type that differs" | "key"      | ["Query.wrongKey", "DataLoader<Integer, String> 'name'", "by String"]
        "a value type that differs" | "value"  | ["Query.wrongValue", "DataLoader<String, Integer> 'name'", "loads String"]
    }

    void "a registrar that #declares wins over the bean of its name"() {
        given:
        ApplicationContext context = run(["spec.registrar": registrar] + properties)

        when:
        context.getBean(GraphQL)

        then:
        execute(context, '{ name(id: "1") }') == [name: "own-1"]
        BATCHES.empty

        cleanup:
        context.close()

        where:
        declares                  | registrar  | properties
        "declares its name"       | "declared" | ["spec.broken": "value"]
        "does not declare a name" | "dynamic"  | [:]
    }

    void "two beans of a name that nothing asks for do not fail anything"() {
        given:
        ApplicationContext context = run("spec.unused": true)

        when:
        context.getBean(GraphQL)

        then:
        execute(context, '{ name(id: "1") }') == [name: "name-1"]

        cleanup:
        context.close()
    }

    void "a shared registry bean is used as it is"() {
        given:
        ApplicationContext context = run("spec.scheduled": "singleton")

        expect:
        execute(context, '{ scheduled }') == [scheduled: true]

        cleanup:
        context.close()
    }

    void "a prototype registry bean stays the registry and gets the loader beans"() {
        given:
        ApplicationContext context = run("spec.scheduled": "prototype")

        expect:
        execute(context, '{ scheduled name(id: "1") }') == [scheduled: true, name: "name-1"]
        execute(context, '{ scheduled name(id: "1") }') == [scheduled: true, name: "name-1"]
        BATCHES == [["1"], ["1"]]

        cleanup:
        context.close()
    }

    void "a bean of @EachBean is a data loader of its name"() {
        given:
        ApplicationContext context = run("spec.each.first.on": true, "spec.each.second.on": true)

        expect:
        execute(context, '{ a: each(name: "first") b: each(name: "second") }') == [a: "first", b: "second"]

        cleanup:
        context.close()
    }

    void "the context provider of the options is kept, and their instrumentation runs once"() {
        given:
        ApplicationContext context = run("spec.own": true)

        expect:
        execute(context, '{ who(id: "1") }') == [who: "nobody false"]
        context.getBean(CountingInstrumentation).batches.get() == 1

        cleanup:
        context.close()
    }

    static class User implements PropagatedContextElement {
        final String name

        User(String name) {
            this.name = name
        }
    }

    @Singleton
    @Requires(property = "spec.name", value = SPEC)
    static class Schema implements TypeDefinitionRegistryConfigurer {
        @Override
        void configure(TypeDefinitionRegistry registry) {
            registry.merge(new SchemaParser().parse("""
                type Query {
                    name(id: ID!): String
                    who(id: ID!): String
                    registered(name: String!): Boolean
                }
                type Subscription { events: Event }
                type Event { name: String }
            """))
        }
    }

    @GraphQLApi
    @Requires(property = "spec.name", value = SPEC)
    static class Resolvers {
        @Query
        CompletionStage<String> name(String id, DataLoader<String, String> name) {
            name.load(id)
        }

        @Query
        CompletionStage<String> who(String id, DataLoader<String, String> who) {
            who.load(id)
        }

        @Query
        boolean registered(String name, graphql.schema.DataFetchingEnvironment environment) {
            environment.getDataLoader(name) != null
        }

        @Subscription
        Publisher<Event> events() {
            Flux.just(new Event("1"), new Event("1"))
        }

        @Field
        CompletionStage<String> name(@Source Event event, DataLoader<String, String> name) {
            name.load(event.id)
        }
    }

    @Introspected
    static class Event {
        final String id

        Event(String id) {
            this.id = id
        }
    }

    @Singleton
    @Named("name")
    @Requires(property = "spec.name", value = SPEC)
    static class NameLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> ids) {
            BATCHES.add(ids.sort(false) as List)
            CompletableFuture.completedFuture(ids.collectEntries { [(it): "name-" + it] })
        }
    }

    @Singleton
    @Named("who")
    @Requires(property = "spec.name", value = SPEC)
    static class WhoLoader implements BatchLoaderWithContext<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> ids, BatchLoaderEnvironment environment) {
            String user = PropagatedContext.getOrEmpty().find(User).map { it.name }.orElse("nobody")
            boolean context = environment.getContext() instanceof GraphQLContext
            CompletableFuture.completedFuture(ids.collect { user + " " + context })
        }
    }

    @Singleton
    @Requires(property = "spec.name", value = SPEC)
    static class UnnamedLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> ids) {
            CompletableFuture.completedFuture(ids)
        }
    }

    @GraphQLApi
    @Requires(property = "spec.prototype", value = "true")
    static class CountedApi {
        @Query
        CompletionStage<String> counted(String id, DataLoader<String, String> counted) {
            counted.load(id)
        }
    }

    @Singleton
    @Requires(property = "spec.prototype", value = "true")
    static class CountedSchema implements TypeDefinitionRegistryConfigurer {
        @Override
        void configure(TypeDefinitionRegistry registry) {
            registry.merge(new SchemaParser().parse('extend type Query { counted(id: ID!): String }'))
        }
    }

    @Prototype
    @Named("counted")
    @Requires(property = "spec.prototype", value = "true")
    static class CountedLoader implements BatchLoader<String, String> {
        CountedLoader() {
            CREATED.incrementAndGet()
        }

        @Override
        CompletionStage<List<String>> load(List<String> ids) {
            CompletableFuture.completedFuture(ids)
        }
    }

    @GraphQLApi
    @Requires(property = "spec.request", value = "true")
    static class ScopedApi {
        @Query
        CompletionStage<String> scoped(String id, DataLoader<String, String> scoped) {
            scoped.load(id)
        }
    }

    @Singleton
    @Requires(property = "spec.request", value = "true")
    static class ScopedSchema implements TypeDefinitionRegistryConfigurer {
        @Override
        void configure(TypeDefinitionRegistry registry) {
            registry.merge(new SchemaParser().parse('extend type Query { scoped(id: ID!): String }'))
        }
    }

    @RequestScope
    @Named("scoped")
    @Requires(property = "spec.request", value = "true")
    static class ScopedLoader implements BatchLoader<String, String> {
        private int instance

        @Override
        CompletionStage<List<String>> load(List<String> ids) {
            if (instance == 0) {
                instance = CREATED.incrementAndGet()
            }
            CompletableFuture.completedFuture(ids.collect { instance + ":" + it })
        }
    }

    @Singleton
    @Named("kind")
    @Requires(property = "spec.kind", value = "BatchLoader")
    static class KindBatchLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> ids) {
            CompletableFuture.completedFuture(ids.collect { user() })
        }
    }

    @Singleton
    @Named("kind")
    @Requires(property = "spec.kind", value = "BatchLoaderWithContext")
    static class KindBatchLoaderWithContext implements BatchLoaderWithContext<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> ids, BatchLoaderEnvironment environment) {
            CompletableFuture.completedFuture(ids.collect { user() })
        }
    }

    @Singleton
    @Named("kind")
    @Requires(property = "spec.kind", value = "MappedBatchLoader")
    static class KindMappedBatchLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> ids) {
            CompletableFuture.completedFuture(ids.collectEntries { [(it): user()] })
        }
    }

    @Singleton
    @Named("kind")
    @Requires(property = "spec.kind", value = "MappedBatchLoaderWithContext")
    static class KindMappedBatchLoaderWithContext implements MappedBatchLoaderWithContext<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> ids, BatchLoaderEnvironment environment) {
            CompletableFuture.completedFuture(ids.collectEntries { [(it): user()] })
        }
    }

    @Singleton
    @Named("kind")
    @Requires(property = "spec.kind", value = "BatchPublisher")
    static class KindBatchPublisher implements BatchPublisher<String, String> {
        @Override
        void load(List<String> ids, Subscriber<String> subscriber) {
            Flux.fromIterable(ids.collect { user() }).subscribe(subscriber)
        }
    }

    @Singleton
    @Named("kind")
    @Requires(property = "spec.kind", value = "BatchPublisherWithContext")
    static class KindBatchPublisherWithContext implements BatchPublisherWithContext<String, String> {
        @Override
        void load(List<String> ids, Subscriber<String> subscriber, BatchLoaderEnvironment environment) {
            Flux.fromIterable(ids.collect { user() }).subscribe(subscriber)
        }
    }

    @Singleton
    @Named("kind")
    @Requires(property = "spec.kind", value = "MappedBatchPublisher")
    static class KindMappedBatchPublisher implements MappedBatchPublisher<String, String> {
        @Override
        void load(Set<String> ids, Subscriber<Map.Entry<String, String>> subscriber) {
            Flux.fromIterable(ids.collectEntries { [(it): user()] }.entrySet()).subscribe(subscriber)
        }
    }

    @Singleton
    @Named("kind")
    @Requires(property = "spec.kind", value = "MappedBatchPublisherWithContext")
    static class KindMappedBatchPublisherWithContext implements MappedBatchPublisherWithContext<String, String> {
        @Override
        void load(List<String> ids, Subscriber<Map.Entry<String, String>> subscriber, BatchLoaderEnvironment environment) {
            Flux.fromIterable(ids.collectEntries { [(it): user()] }.entrySet()).subscribe(subscriber)
        }
    }

    @GraphQLApi
    @Requires(property = "spec.kind")
    static class KindApi {
        // completes on another thread, which then dispatches the batch of the next level
        @Query
        CompletionStage<Later> later() {
            CompletableFuture.supplyAsync({ new Later() }, CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS))
        }

        @Field
        CompletionStage<String> kind(@Source Later later, DataLoader<String, String> kind) {
            kind.load("1")
        }
    }

    @Singleton
    @Requires(property = "spec.kind")
    static class KindSchema implements TypeDefinitionRegistryConfigurer {
        @Override
        void configure(TypeDefinitionRegistry registry) {
            registry.merge(new SchemaParser().parse('extend type Query { later: Later } type Later { kind: String }'))
        }
    }

    @Introspected
    static class Later {
    }

    static String user() {
        PropagatedContext.getOrEmpty().find(User).map { it.name }.orElse("nobody")
    }

    @Factory
    @Requires(property = "spec.options", value = "true")
    static class Options {
        @Singleton
        @Named("name")
        DataLoaderOptions name() {
            DataLoaderOptions.newOptions().setMaxBatchSize(1).build()
        }
    }

    @Factory
    @Requires(property = "spec.registry", value = "true")
    static class Registry {
        @Prototype
        DataLoaderRegistry registry(@Named("name") MappedBatchLoader<String, String> name,
                                    @Named("who") BatchLoaderWithContext<String, String> who) {
            new OwnRegistry()
                    .register("name", DataLoaderFactory.newMappedDataLoader(name))
                    .register("who", DataLoaderFactory.newDataLoader(who))
        }
    }

    static class OwnRegistry extends DataLoaderRegistry {
    }

    @GraphQLApi
    @Requires(property = "spec.registry", value = "true")
    static class RegistryApi {
        @Query
        boolean registry(graphql.schema.DataFetchingEnvironment environment) {
            environment.dataLoaderRegistry instanceof OwnRegistry
        }
    }

    @Singleton
    @Requires(property = "spec.registry", value = "true")
    static class RegistrySchema implements TypeDefinitionRegistryConfigurer {
        @Override
        void configure(TypeDefinitionRegistry registry) {
            registry.merge(new SchemaParser().parse('extend type Query { registry: Boolean }'))
        }
    }

    @Singleton
    @Requires(property = "spec.registrar", value = "declared")
    static class DeclaringRegistrar implements DataLoaderRegistrar {
        @Override
        void registerDataLoaders(DataLoaderRegistry registry, GraphQLRequest request) {
            registry.register("name", ownLoader())
        }

        @Override
        Set<String> getDataLoaderNames() {
            Set.of("name")
        }
    }

    @Singleton
    @Requires(property = "spec.registrar", value = "dynamic")
    static class DynamicRegistrar implements DataLoaderRegistrar {
        @Override
        void registerDataLoaders(DataLoaderRegistry registry, GraphQLRequest request) {
            registry.register("name", ownLoader())
        }
    }

    static DataLoader<String, String> ownLoader() {
        DataLoaderFactory.newDataLoader({ ids -> CompletableFuture.completedFuture(ids.collect { "own-" + it }) } as BatchLoader<String, String>)
    }

    @Singleton
    @Named("other")
    @Requires(property = "spec.unused", value = "true")
    static class OtherLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> ids) {
            CompletableFuture.completedFuture(ids)
        }
    }

    @Singleton
    @Named("other")
    @Requires(property = "spec.unused", value = "true")
    static class OtherPublisher implements BatchPublisher<String, String> {
        @Override
        void load(List<String> ids, Subscriber<String> subscriber) {
            Flux.fromIterable(ids).subscribe(subscriber)
        }
    }

    @Factory
    @Requires(property = "spec.scheduled", value = "singleton")
    static class SharedScheduledRegistry {
        @Singleton
        @Bean(preDestroy = "close")
        ScheduledDataLoaderRegistry registry() {
            ScheduledDataLoaderRegistry.newScheduledRegistry().build()
        }
    }

    @Factory
    @Requires(property = "spec.scheduled", value = "prototype")
    static class OwnScheduledRegistry {
        @Prototype
        @Bean(preDestroy = "close")
        ScheduledDataLoaderRegistry registry() {
            ScheduledDataLoaderRegistry.newScheduledRegistry().build()
        }
    }

    @GraphQLApi
    @Requires(property = "spec.scheduled")
    static class ScheduledApi {
        @Query
        boolean scheduled(graphql.schema.DataFetchingEnvironment environment) {
            environment.dataLoaderRegistry instanceof ScheduledDataLoaderRegistry
        }
    }

    @Singleton
    @Requires(property = "spec.scheduled")
    static class ScheduledSchema implements TypeDefinitionRegistryConfigurer {
        @Override
        void configure(TypeDefinitionRegistry registry) {
            registry.merge(new SchemaParser().parse('extend type Query { scheduled: Boolean }'))
        }
    }

    @EachProperty("spec.each")
    static class Source {
        final String name
        boolean on

        Source(@Parameter String name) {
            this.name = name
        }
    }

    @EachBean(Source)
    static class EachLoader implements BatchLoader<String, String> {
        private final Source source

        EachLoader(Source source) {
            this.source = source
        }

        @Override
        CompletionStage<List<String>> load(List<String> ids) {
            CompletableFuture.completedFuture(ids.collect { source.name })
        }
    }

    @GraphQLApi
    @Requires(property = "spec.each")
    static class EachApi {
        @Query
        CompletionStage<String> each(String name, graphql.schema.DataFetchingEnvironment environment) {
            environment.<String, String> getDataLoader(name).load("1")
        }
    }

    @Singleton
    @Requires(property = "spec.each")
    static class EachSchema implements TypeDefinitionRegistryConfigurer {
        @Override
        void configure(TypeDefinitionRegistry registry) {
            registry.merge(new SchemaParser().parse('extend type Query { each(name: String!): String }'))
        }
    }

    @Singleton
    @Requires(property = "spec.own", value = "true")
    static class CountingInstrumentation implements DataLoaderInstrumentation {
        final AtomicInteger batches = new AtomicInteger()

        @Override
        DataLoaderInstrumentationContext<List<?>> beginBatchLoader(DataLoader<?, ?> loader, List<?> keys, BatchLoaderEnvironment environment) {
            batches.incrementAndGet()
            null
        }
    }

    @Factory
    @Requires(property = "spec.own", value = "true")
    static class OwnOptions {
        @Singleton
        @Named("who")
        DataLoaderOptions who(CountingInstrumentation instrumentation) {
            DataLoaderOptions.newOptions()
                    .setInstrumentation(instrumentation)
                    .setBatchLoaderContextProvider({ -> "mine" } as BatchLoaderContextProvider)
                    .build()
        }
    }

    @Singleton
    @Named("name")
    @Requires(property = "spec.broken", value = "twice")
    static class SecondNameLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> ids) {
            CompletableFuture.completedFuture(ids)
        }
    }

    @GraphQLApi
    @Requires(property = "spec.broken", value = "missing")
    static class MissingApi {
        @Query
        CompletionStage<String> unnamed(DataLoader<String, String> unnamed) {
            unnamed.load("1")
        }
    }

    @GraphQLApi
    @Requires(property = "spec.broken", value = "key")
    static class WrongKeyApi {
        @Query
        CompletionStage<String> wrongKey(DataLoader<Integer, String> name) {
            name.load(1)
        }
    }

    @GraphQLApi
    @Requires(property = "spec.broken", value = "value")
    static class WrongValueApi {
        @Query
        CompletionStage<Integer> wrongValue(DataLoader<String, Integer> name) {
            name.load("1")
        }
    }

    @Singleton
    @Requires(property = "spec.broken")
    static class BrokenSchema implements TypeDefinitionRegistryConfigurer {
        @Override
        void configure(TypeDefinitionRegistry registry) {
            registry.merge(new SchemaParser().parse('extend type Query { unnamed: String wrongKey: String wrongValue: Int }'))
        }
    }
}
