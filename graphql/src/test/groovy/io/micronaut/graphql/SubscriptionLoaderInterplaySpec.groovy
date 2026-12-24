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
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import groovy.transform.EqualsAndHashCode
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.annotation.Batched
import io.micronaut.graphql.annotation.Field
import io.micronaut.graphql.annotation.GraphQLApi
import io.micronaut.graphql.annotation.GraphQLError
import io.micronaut.graphql.annotation.Query
import io.micronaut.graphql.annotation.Source
import io.micronaut.graphql.annotation.Subscription
import io.micronaut.graphql.binding.TypeDefinitionRegistryConfigurer
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import spock.lang.Specification

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A batched field with arguments and a loader bean in the events of a subscription whose source
 * then fails.
 */
class SubscriptionLoaderInterplaySpec extends Specification {

    static final String SPEC = "SubscriptionLoaderInterplaySpec"

    void "each event loads afresh from both loaders, and the failure of the source is the last result"() {
        given:
        ApplicationContext context = ApplicationContext.run(["spec.name": SPEC])

        when:
        ExecutionResult result = context.getBean(GraphQLExecutor)
                .execute(GraphQLRequest.builder('subscription { events { label(prefix: "a") other: label(prefix: "b") name } }').build())
                .toCompletableFuture().get(10, TimeUnit.SECONDS)
        List<ExecutionResult> events = Flux.from(result.<Publisher<ExecutionResult>> getData())
                .collectList().block(Duration.ofSeconds(10))

        then:
        events.size() == 3
        events.take(2)*.data.events*.name == ["name-1-1", "name-1-2"]
        events[0].data.events.label.startsWith("a-1-")
        events[0].data.events.other.startsWith("b-1-")
        events[1].data.events.label != events[0].data.events.label
        events[1].data.events.other != events[0].data.events.other
        !events[2].dataPresent
        events[2].errors*.message == ["Handled"]
        events[2].errors[0].path == ["events"]

        cleanup:
        context.close()
    }

    @Singleton
    @Requires(property = "spec.name", value = SPEC)
    static class Schema implements TypeDefinitionRegistryConfigurer {
        @Override
        void configure(TypeDefinitionRegistry registry) {
            registry.merge(new SchemaParser().parse("""
                type Query { hello: String }
                type Subscription { events: Event }
                type Event { label(prefix: String!): String, name: String }
            """))
        }
    }

    @GraphQLApi
    @Requires(property = "spec.name", value = SPEC)
    static class Resolvers {
        private final AtomicInteger batches = new AtomicInteger()

        @Query
        String hello() {
            "hello"
        }

        @Subscription
        Publisher<Event> events() {
            // apart in time, so that the events are not loaded together, and the failure does not
            // overtake an event that is still loading
            Duration gap = Duration.ofMillis(200)
            Flux.just(new Event("1"), new Event("1")).delayElements(gap)
                    .concatWith(Mono.delay(gap).then(Mono.error(new IllegalStateException())))
        }

        @Batched
        @Field
        Map<Event, String> label(@Source List<Event> events, String prefix) {
            int batch = batches.incrementAndGet()
            events.collectEntries { [(it): "$prefix-${it.id}-$batch".toString()] }
        }

        @Field
        CompletionStage<String> name(@Source Event event, DataLoader<String, String> names) {
            names.load(event.id)
        }
    }

    @Introspected
    @EqualsAndHashCode
    static class Event {
        final String id

        Event(String id) {
            this.id = id
        }
    }

    @Singleton
    @Named("names")
    @Requires(property = "spec.name", value = SPEC)
    static class Names implements BatchLoader<String, String> {
        private final AtomicInteger batches = new AtomicInteger()

        @Override
        CompletionStage<List<String>> load(List<String> ids) {
            int batch = batches.incrementAndGet()
            CompletableFuture.completedFuture(ids.collect { "name-$it-$batch".toString() })
        }
    }

    @Singleton
    @Requires(property = "spec.name", value = SPEC)
    static class Errors {
        @GraphQLError
        graphql.GraphQLError handled(IllegalStateException exception) {
            graphql.GraphQLError.newError().message("Handled").build()
        }
    }
}
