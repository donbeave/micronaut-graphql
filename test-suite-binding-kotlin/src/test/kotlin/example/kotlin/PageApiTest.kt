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
package example.kotlin

import graphql.GraphQL
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import jakarta.inject.Inject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@MicronautTest
class PageApiTest {

    @Inject
    lateinit var graphQL: GraphQL

    @Test
    fun aConnectionOfTheAnnotationsLibraryHasItsEdgesAndPageInfo() {
        val result = graphQL.execute("{ eventPage { edges { cursor node { name } } pageInfo { hasNextPage endCursor } } }")

        assertEquals(emptyList<Any>(), result.errors)
        assertEquals(
            mapOf(
                "eventPage" to mapOf(
                    "edges" to listOf(
                        mapOf("cursor" to "launch", "node" to mapOf("name" to "launch")),
                        mapOf("cursor" to "party", "node" to mapOf("name" to "party"))
                    ),
                    "pageInfo" to mapOf("hasNextPage" to true, "endCursor" to "party")
                )
            ),
            result.getData<Any>()
        )
    }
}
