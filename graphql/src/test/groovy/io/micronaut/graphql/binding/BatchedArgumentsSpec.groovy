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
import graphql.language.StringValue
import graphql.schema.Coercing
import graphql.schema.GraphQLScalarType
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.DataLoaderRegistrar
import io.micronaut.graphql.GraphQLExecutor
import io.micronaut.graphql.GraphQLRequest
import io.micronaut.graphql.InputValue
import io.micronaut.graphql.annotation.Batched
import io.micronaut.graphql.annotation.Field
import io.micronaut.graphql.annotation.GraphQLApi
import io.micronaut.graphql.annotation.Query
import io.micronaut.graphql.annotation.Source
import io.micronaut.graphql.annotation.Subscription
import io.micronaut.graphql.micrometer.GraphQLMetrics
import jakarta.inject.Singleton
import org.dataloader.BatchLoaderEnvironment
import org.dataloader.DataLoader
import org.dataloader.DataLoaderRegistry
import org.dataloader.instrumentation.DataLoaderInstrumentation
import org.dataloader.instrumentation.DataLoaderInstrumentationContext
import org.jspecify.annotations.Nullable
import org.reactivestreams.Publisher
import reactor.core.Disposable
import reactor.core.publisher.Flux
import reactor.core.publisher.Sinks
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.util.concurrent.BlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * A batched field with arguments is loaded once for each set of argument values.
 */
class BatchedArgumentsSpec extends Specification {

    static final String SPEC = "BatchedArgumentsSpec"

    @Shared
    @AutoCleanup
    ApplicationContext context = ApplicationContext.run(["spec.name": SPEC])

    Api api = context.getBean(Api)
    Names names = context.getBean(Names)

    MeterRegistry meters = context.getBean(MeterRegistry)

    void setup() {
        api.calls.clear()
        names.names.clear()
    }

    void "aliases with equal values share a call and others get their own"() {
        when:
        ExecutionResult result = execute('{ authors { a: books(first: 1) b: books(first: 2) c: books(first: 1) } }')

        then:
        result.errors.isEmpty()
        result.getData() == [authors: [
                [a: ["x1"], b: ["x1", "x2"], c: ["x1"]],
                [a: ["y1"], b: ["y1", "y2"], c: ["y1"]]
        ]]
        api.calls.toSorted() == ["books 1 [x, y]", "books 2 [x, y]"]

        and: "the data loaders are numbered, and the metrics have the name of the field alone"
        names.names.toSet() == ["Author.books#1", "Author.books#2"] as Set
        meters.find(GraphQLMetrics.DATA_LOADER).meters()*.id*.getTag(GraphQLMetrics.LOADER_TAG).toSet() == ["Author.books"] as Set
    }

    void "a variable and the default of the schema are the values they stand for"() {
        when:
        ExecutionResult result = execute(
                'query($n: Int) { authors { a: books(first: $n) b: books(first: 2) c: books } }', [n: 2])

        then:
        result.errors.isEmpty()
        result.getData().authors[0] == [a: ["x1", "x2"], b: ["x1", "x2"], c: ["x1", "x2"]]
        api.calls == ["books 2 [x, y]"]
    }

    void "an explicit null is not an omitted argument"() {
        when:
        ExecutionResult result = execute('query($unset: String) { authors { a: note b: note(text: null) c: note(text: $unset) d: note(text: "n") } }')

        then:
        result.errors.isEmpty()
        result.getData().authors[0] == [a: "omitted", b: "null", c: "omitted", d: "n"]
        api.calls.toSorted() == ["note n", "note null", "note omitted"]
    }

    void "lists and input objects are compared by value"() {
        when:
        ExecutionResult result = execute('''query($filter: Filter, $tags: [String!]) { authors {
            a: filtered(filter: {prefix: "p", tags: ["t"]}, tags: ["u"])
            b: filtered(filter: $filter, tags: $tags)
            c: filtered(filter: {prefix: "p", tags: ["other"]}, tags: ["u"])
        } }''', [filter: [prefix: "p", tags: ["t"]], tags: ["u"]])

        then:
        result.errors.isEmpty()
        result.getData().authors[1] == [a: "y p[t][u]", b: "y p[t][u]", c: "y p[other][u]"]
        api.calls.size() == 2
    }

    void "a method that changes a list or an input object it was given changes no other call"() {
        when: "each batch changes its argument, for two batches of one object each"
        ExecutionResult result = execute('{ authors { a: changed(tags: ["t"]) b: changed(tags: ["t"]) } }')

        then:
        result.errors.isEmpty()
        result.getData().authors == [[a: "[t]", b: "[t]"], [a: "[t]", b: "[t]"]]
        api.calls == ["changed [t]", "changed [t]"]
    }

    void "a method that changes a map it was given changes no other batch"() {
        when:
        ExecutionResult result = execute('{ authors { a: mapped(filter: {prefix: "p", tags: ["t"]}) b: mapped(filter: {prefix: "p", tags: ["t"]}) } }')

        then:
        result.errors.isEmpty()
        result.getData().authors == [[a: "p[t]", b: "p[t]"], [a: "p[t]", b: "p[t]"]]
        api.calls == ["mapped p[t]", "mapped p[t]"]
    }

    void "the objects of a set of values are split at the maximum batch size"() {
        when:
        ExecutionResult result = execute('{ authors { a: changed(tags: ["a"]) b: changed(tags: ["b"]) } }')

        then:
        result.errors.isEmpty()
        api.calls.toSorted() == ["changed [a]", "changed [a]", "changed [b]", "changed [b]"]
    }

    void "a custom scalar whose values are not equal to each other gives each object its own call"() {
        when:
        ExecutionResult result = execute('{ authors { opaque(value: "v") } }')

        then:
        result.errors.isEmpty()
        result.getData() == [authors: [[opaque: "x v"], [opaque: "y v"]]]
        api.calls == ["opaque [x]", "opaque [y]"] || api.calls == ["opaque [y]", "opaque [x]"]
    }

    void "a value that cannot be converted is the error of each field"() {
        when:
        ExecutionResult result = execute('{ authors { typed(id: "nope") } }')

        then:
        result.errors*.path == [["authors", 0, "typed"], ["authors", 1, "typed"]]
        result.errors.every { it.message.contains("id") }
        api.calls.isEmpty()
    }

    void "arguments are loaded with #mode"() {
        when:
        ExecutionResult result = execute('{ authors { a: books(first: 1) b: books(first: 2) } }', [:], mode)

        then:
        result.errors.isEmpty()
        result.getData().authors[1] == [a: ["y1"], b: ["y1", "y2"]]

        where:
        mode << ["chaining", "exhausted"]
    }

    void "a subscription keeps no data loader of argument values between events with #mode"() {
        given:
        Registrar registrar = context.getBean(Registrar)
        BlockingQueue<ExecutionResult> received = new LinkedBlockingQueue<>()
        ExecutionResult result = execute(
                'subscription { events { a: books(first: 1) b: books(first: 2) opaque(value: "v") c: mapped(filter: {prefix: "p", tags: ["t"]}) } }', [:], mode)
        Disposable subscription = Flux.from((Publisher<ExecutionResult>) result.getData()).subscribe { received.add(it) }

        when:
        List<Map> values = (1..3).collect {
            api.events.tryEmitNext(new Author("x")).orThrow()
            ExecutionResult event = received.poll(5, TimeUnit.SECONDS)
            assert event != null && event.errors.isEmpty()
            event.getData().events
        }

        then:
        values == [[a: ["x1"], b: ["x1", "x2"], opaque: "x v", c: "p[t]"]] * 3
        api.calls.size() == 12
        registrar.registry.keys.isEmpty()

        cleanup:
        subscription?.dispose()

        where:
        mode << ["level", "chaining", "exhausted"]
    }

    private ExecutionResult execute(String query, Map<String, Object> variables = [:], String mode = "level") {
        GraphQLRequest request = GraphQLRequest.builder(query).variables(variables).build()
        if (mode != "level") {
            request.configureExecutionInput { input ->
                def config = GraphQL.unusualConfiguration(input).dataloaderConfig()
                if (mode == "chaining") {
                    config.enableDataLoaderChaining(true)
                } else {
                    config.enableDataLoaderExhaustedDispatching(true)
                }
            }
        }
        return context.getBean(GraphQLExecutor).execute(request).toCompletableFuture().get(5, TimeUnit.SECONDS)
    }

    @Introspected
    static record Author(String id) {
    }

    @Introspected
    static record Filter(String prefix, List<String> tags) {
    }

    /**
     * The value of a scalar that does not define equals.
     */
    static class Opaque {
        final String text

        Opaque(String text) {
            this.text = text
        }
    }

    @Singleton
    @Requires(property = "spec.name", value = SPEC)
    static class Schema implements TypeDefinitionRegistryConfigurer, RuntimeWiringConfigurer {
        @Override
        void configure(TypeDefinitionRegistry registry) {
            registry.merge(new SchemaParser().parse("""
                scalar Opaque
                input Filter { prefix: String!, tags: [String!] }
                type Query { authors: [Author] }
                type Subscription { events: Author }
                type Author {
                    books(first: Int = 2): [String]
                    note(text: String): String
                    filtered(filter: Filter, tags: [String!]): String
                    changed(tags: [String!]): String
                    opaque(value: Opaque): String
                    typed(id: String): String
                    mapped(filter: Filter): String
                }
            """))
        }

        @Override
        void configure(RuntimeWiring.Builder builder) {
            builder.scalar(GraphQLScalarType.newScalar().name("Opaque").coercing(new Coercing<Opaque, String>() {
                @Override
                String serialize(Object value) {
                    return ((Opaque) value).text
                }

                @Override
                Opaque parseValue(Object value) {
                    return new Opaque(value.toString())
                }

                @Override
                Opaque parseLiteral(Object value) {
                    return new Opaque(((StringValue) value).value)
                }
            }).build())
        }
    }

    @Factory
    @Requires(property = "spec.name", value = SPEC)
    static class Meters {
        @Singleton
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry()
        }
    }

    @Singleton
    @Requires(property = "spec.name", value = SPEC)
    static class Names implements DataLoaderInstrumentation {
        final List<String> names = new CopyOnWriteArrayList<>()

        @Override
        DataLoaderInstrumentationContext<List<?>> beginBatchLoader(DataLoader<?, ?> dataLoader, List<?> keys,
                                                                   BatchLoaderEnvironment environment) {
            names << dataLoader.name
            return null
        }
    }

    @Singleton
    @Requires(property = "spec.name", value = SPEC)
    static class Registrar implements DataLoaderRegistrar {
        volatile DataLoaderRegistry registry

        @Override
        void registerDataLoaders(DataLoaderRegistry registry, GraphQLRequest request) {
            this.registry = registry
        }
    }

    @GraphQLApi
    @Requires(property = "spec.name", value = SPEC)
    static class Api {

        final List<String> calls = new CopyOnWriteArrayList<>()
        volatile Sinks.Many<Author> events

        @Query
        List<Author> authors() {
            return [new Author("x"), new Author("y")]
        }

        @Subscription
        Publisher<Author> events() {
            events = Sinks.many().unicast().onBackpressureBuffer()
            return events.asFlux()
        }

        @Field
        @Batched
        List<List<String>> books(@Source List<Author> authors, int first) {
            calls << "books ${first} ${authors*.id()}".toString()
            return authors.collect { author -> (1..first).collect { author.id() + it } }
        }

        @Field
        @Batched
        List<String> note(@Source List<Author> authors, InputValue<String> text) {
            String value = text.isOmitted() ? "omitted" : String.valueOf(text.get())
            calls << "note ${value}".toString()
            return authors.collect { value }
        }

        @Field
        @Batched
        List<String> filtered(@Source List<Author> authors, @Nullable Filter filter, @Nullable List<String> tags) {
            calls << "filtered"
            return authors.collect { "${it.id()} ${filter.prefix()}${filter.tags()}${tags}".toString() }
        }

        @Field
        @Batched(maxBatchSize = 1)
        List<String> changed(@Source List<Author> authors, List<String> tags) {
            String given = tags.toString()
            tags.add("changed")
            calls << "changed ${given}".toString()
            return authors.collect { given }
        }

        @Field
        @Batched(maxBatchSize = 1)
        List<String> mapped(@Source List<Author> authors, Map<String, Object> filter) {
            String given = "${filter.prefix}${filter.tags}".toString()
            filter.tags.add("changed")
            filter.prefix = "changed"
            calls << "mapped ${given}".toString()
            return authors.collect { given }
        }

        @Field
        @Batched
        List<String> opaque(@Source List<Author> authors, Opaque value) {
            calls << "opaque ${authors*.id()}".toString()
            return authors.collect { "${it.id()} ${value.text}".toString() }
        }

        @Field
        @Batched
        List<String> typed(@Source List<Author> authors, UUID id) {
            calls << "typed"
            return authors.collect { id.toString() }
        }
    }
}
