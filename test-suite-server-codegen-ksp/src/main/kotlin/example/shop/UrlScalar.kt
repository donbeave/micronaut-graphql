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
package example.shop

import graphql.GraphQLContext
import graphql.execution.CoercedVariables
import graphql.language.StringValue
import graphql.language.Value
import graphql.schema.Coercing
import graphql.schema.GraphQLScalarType
import io.micronaut.graphql.binding.GraphQLScalarProvider
import jakarta.inject.Singleton
import java.net.URI
import java.util.Locale

@Singleton
class UrlScalar : GraphQLScalarProvider {

    override fun getScalars(): Collection<GraphQLScalarType> = listOf(
        GraphQLScalarType.newScalar().name("Url").coercing(object : Coercing<URI, String> {
            override fun serialize(value: Any, context: GraphQLContext, locale: Locale): String = value.toString()

            override fun parseValue(input: Any, context: GraphQLContext, locale: Locale): URI = URI.create(input.toString())

            override fun parseLiteral(input: Value<*>, variables: CoercedVariables, context: GraphQLContext, locale: Locale): URI =
                URI.create((input as StringValue).value!!)
        }).build()
    )
}
