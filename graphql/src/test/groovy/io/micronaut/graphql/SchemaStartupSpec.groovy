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

import graphql.GraphQL
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Prototype
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.context.exceptions.ConfigurationException
import io.micronaut.graphql.annotation.GraphQLApi
import io.micronaut.graphql.annotation.Query
import io.micronaut.inject.qualifiers.Qualifiers
import io.micronaut.runtime.context.scope.Refreshable
import jakarta.inject.Named
import jakarta.inject.Singleton
import spock.lang.Specification

class SchemaStartupSpec extends Specification {

    static final String SPEC = "SchemaStartupSpec"
    static final List<String> BUILT = Collections.synchronizedList([])

    void setup() {
        BUILT.clear()
    }

    void "a GraphQL bean that cannot be built fails the start"() {
        when:
        ApplicationContext.run(["spec.name": SPEC, "spec.broken": "true"]).close()

        then:
        def e = thrown(BeanInstantiationException)
        e.message.contains("broken schema")
    }

    void "each singleton and refreshable GraphQL bean is built once, at the start"() {
        when:
        ApplicationContext context = ApplicationContext.run(["spec.name": SPEC])

        then:
        BUILT.sort(false) == ["first", "refreshable", "second"]

        when:
        context.getProxyTargetBean(GraphQL, Qualifiers.byName("refreshable")).graphQLSchema
        context.getBean(GraphQL, Qualifiers.byName("first"))

        then:
        BUILT.size() == 3

        cleanup:
        context.close()
    }

    void "a disabled endpoint builds no schema at the start"() {
        when:
        ApplicationContext context = ApplicationContext.run(["spec.name": SPEC, "spec.broken": "true", "graphql.enabled": "false"])

        then:
        BUILT.empty

        cleanup:
        context.close()
    }

    void "a context without GraphQL starts"() {
        when:
        ApplicationContext context = ApplicationContext.run()

        then:
        !context.containsBean(GraphQL)

        cleanup:
        context.close()
    }

    void "resolver beans without a schema do not fail the start"() {
        when:
        ApplicationContext context = ApplicationContext.run(["spec.name": "SchemaStartupSpecNoSchema"])

        then:
        noExceptionThrown()

        cleanup:
        context?.close()
    }

    private static GraphQL graphQL(String name) {
        BUILT.add(name)
        def registry = new SchemaParser().parse("type Query { hello: String }")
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
    static class Schemas {

        @Singleton
        @Named("first")
        GraphQL first() {
            graphQL("first")
        }

        @Singleton
        @Named("second")
        GraphQL second() {
            graphQL("second")
        }

        @Refreshable
        @Named("refreshable")
        GraphQL refreshable() {
            graphQL("refreshable")
        }

        // built for each injection, so building it at the start would only throw it away
        @Prototype
        @Named("prototype")
        GraphQL prototype() {
            graphQL("prototype")
        }

        @Singleton
        @Named("broken")
        @Requires(property = "spec.broken", value = "true")
        GraphQL broken() {
            throw new ConfigurationException("broken schema")
        }
    }
}
