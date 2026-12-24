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

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import graphql.ExecutionResult
import graphql.ExecutionResultImpl
import graphql.GraphQL
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.EachBean
import io.micronaut.context.annotation.EachProperty
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Parameter
import io.micronaut.context.annotation.Primary
import io.micronaut.context.annotation.Replaces
import io.micronaut.context.annotation.Requires
import io.micronaut.context.event.ApplicationEventListener
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.context.exceptions.ConfigurationException
import io.micronaut.graphql.annotation.GraphQLApi
import io.micronaut.graphql.annotation.Query
import io.micronaut.http.HttpRequest
import io.micronaut.http.client.HttpClient
import io.micronaut.inject.qualifiers.Qualifiers
import io.micronaut.runtime.context.scope.Refreshable
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.runtime.server.event.ServerStartupEvent
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import spock.lang.Specification

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

class SchemaStartupSpec extends Specification {

    static final String SPEC = "SchemaStartupSpec"
    static final List<String> BUILT = Collections.synchronizedList([])

    void setup() {
        BUILT.clear()
    }

    void "a served GraphQL bean that cannot be built fails the start of the server"() {
        when:
        ApplicationContext.run(EmbeddedServer, ["spec.name": SPEC, "spec.served": served]).close()

        then:
        def e = thrown(Exception)
        causes(e).any { it.message?.contains("broken schema") }

        where:
        served << ["broken", "broken-refreshable"]
    }

    void "the served bean is built once, when the server starts, and no other bean is"() {
        when:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer, ["spec.name": SPEC, "spec.served": served])

        then:
        BUILT == ["served"]

        when:
        server.applicationContext.getBean(GraphQLExecutor)
                .execute(GraphQLRequest.builder("{ hello }").build())
                .toCompletableFuture().join()

        then:
        BUILT == ["served"]

        cleanup:
        server?.close()

        where:
        served << ["singleton", "refreshable"]
    }

    void "an executor of the application that replaces the default one builds no schema"() {
        when:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer,
                ["spec.name": SPEC, "spec.served": "singleton-broken", "spec.executor": "own"])
        HttpClient client = server.applicationContext.createBean(HttpClient, server.URL)
        String response = client.toBlocking().retrieve(HttpRequest.POST("/graphql", [query: "{ hello }"]))

        then:
        response.contains("own executor")
        BUILT.empty

        cleanup:
        client?.close()
        server?.close()
    }

    void "a broken schema of one tenant does not stop the others"() {
        when:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer, [
                "spec.name": SPEC,
                "spec.served": "singleton",
                "spec.tenants.one.broken": false,
                "spec.tenants.two.broken": true
        ])

        then:
        BUILT == ["served"]

        cleanup:
        server?.close()
    }

    void "nothing is built when there is no single bean to serve"() {
        when:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer, ["spec.name": SPEC, "spec.served": served])

        then:
        BUILT.empty

        cleanup:
        server?.close()

        where:
        served << ["none", "two-refreshable"]
    }

    void "a context whose server is not started builds no schema"() {
        when:
        ApplicationContext context = ApplicationContext.run(["spec.name": SPEC, "spec.served": "broken"])

        then:
        BUILT.empty

        cleanup:
        context?.close()
    }

    void "a disabled endpoint builds no schema"() {
        when:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer,
                ["spec.name": SPEC, "spec.served": "broken", "graphql.enabled": "false"])

        then:
        BUILT.empty

        cleanup:
        server?.close()
    }

    void "the schema is built after the other listeners of the server start"() {
        when:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer, ["spec.name": SPEC, "spec.served": "loaded"])

        then:
        BUILT == ["served"]

        cleanup:
        server?.close()
    }

    void "resolver beans without a schema are logged and do not fail the start"() {
        given:
        Logger logger = (Logger) LoggerFactory.getLogger(SchemaStartupCheck)
        ListAppender<ILoggingEvent> logged = new ListAppender<>()
        logged.start()
        logger.addAppender(logged)

        when:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer, ["spec.name": "SchemaStartupSpecNoSchema"])

        then:
        logged.list.any { it.level == Level.WARN && it.formattedMessage.contains("No GraphQL schema was found") }

        cleanup:
        logger.detachAppender(logged)
        server?.close()
    }

    private static List<Throwable> causes(Throwable e) {
        List<Throwable> causes = []
        for (Throwable cause = e; cause != null; cause = cause.cause) {
            causes.add(cause)
        }
        causes
    }

    private static GraphQL graphQL(String sdl = "type Query { hello: String }") {
        BUILT.add("served")
        def registry = new SchemaParser().parse(sdl)
        GraphQL.newGraphQL(new SchemaGenerator().makeExecutableSchema(registry, RuntimeWiring.newRuntimeWiring().build())).build()
    }

    @GraphQLApi
    @Requires(property = "spec.name", value = "SchemaStartupSpecNoSchema")
    static class Unwritten {
        @Query
        String hello() {
            "hello"
        }
    }

    @Factory
    @Requires(property = "spec.name", value = SPEC)
    @Requires(property = "spec.served", value = "singleton")
    static class Served {
        @Singleton
        @Primary
        GraphQL served() {
            graphQL()
        }

        @Singleton
        @Named("unused")
        GraphQL unused() {
            throw new ConfigurationException("broken schema")
        }
    }

    @Factory
    @Requires(property = "spec.name", value = SPEC)
    @Requires(property = "spec.served", value = "singleton-broken")
    static class BrokenPrimary {
        @Singleton
        @Primary
        GraphQL broken() {
            throw new ConfigurationException("broken schema")
        }
    }

    @Singleton
    @Named("own")
    @Replaces(DefaultGraphQLExecutor)
    @Requires(property = "spec.name", value = SPEC)
    @Requires(property = "spec.executor", value = "own")
    static class OwnExecutor implements GraphQLExecutor {
        @Override
        CompletionStage<ExecutionResult> execute(GraphQLRequest request) {
            CompletableFuture.completedFuture(ExecutionResultImpl.newExecutionResult().data([hello: "own executor"]).build())
        }
    }

    @Factory
    @Requires(property = "spec.name", value = SPEC)
    @Requires(property = "spec.served", value = "broken")
    static class Broken {
        @Singleton
        GraphQL broken() {
            throw new ConfigurationException("broken schema")
        }
    }

    @Factory
    @Requires(property = "spec.name", value = SPEC)
    @Requires(property = "spec.served", value = "refreshable")
    static class Refreshed {
        @Refreshable
        GraphQL served() {
            graphQL()
        }
    }

    @Factory
    @Requires(property = "spec.name", value = SPEC)
    @Requires(property = "spec.served", value = "broken-refreshable")
    static class BrokenRefreshed {
        @Refreshable
        GraphQL broken() {
            throw new ConfigurationException("broken schema")
        }
    }

    @Factory
    @Requires(property = "spec.name", value = SPEC)
    @Requires(property = "spec.served", value = "two-refreshable")
    static class TwoRefreshed {
        @Refreshable
        GraphQL first() {
            graphQL()
        }

        @Refreshable
        @Named("second")
        GraphQL second() {
            graphQL()
        }
    }

    @EachProperty("spec.tenants")
    @Requires(property = "spec.name", value = SPEC)
    static class Tenant {
        final String name
        boolean broken

        Tenant(@Parameter String name) {
            this.name = name
        }
    }

    @Factory
    @Requires(property = "spec.name", value = SPEC)
    static class Tenants {
        @EachBean(Tenant)
        @Singleton
        GraphQL tenant(Tenant tenant) {
            if (tenant.broken) {
                throw new ConfigurationException("broken schema of " + tenant.name)
            }
            graphQL()
        }
    }

    @Factory
    @Requires(property = "spec.name", value = SPEC)
    @Requires(property = "spec.served", value = "loaded")
    static class Loaded {
        @Singleton
        GraphQL served(SdlLoader loader) {
            graphQL(loader.sdl)
        }
    }

    @Singleton
    @Requires(property = "spec.name", value = SPEC)
    static class SdlLoader implements ApplicationEventListener<ServerStartupEvent> {
        String sdl

        @Override
        void onApplicationEvent(ServerStartupEvent event) {
            sdl = "type Query { hello: String }"
        }
    }
}
