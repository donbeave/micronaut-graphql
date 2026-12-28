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

import example.shop.graphql.Author
import example.shop.graphql.Book
import example.shop.graphql.Genre
import jakarta.inject.Singleton
import java.net.URI

@Singleton
class Catalog {
    val author = Author("a1", "Ursula", listOf(), "writes")
    val books = mutableListOf(
        Book("b1", "Earthsea", "novel", Genre.FICTION, URI.create("https://example.org/b1"), Money("9.50", "EUR"), null),
        Book("b2", "Physics", null, Genre.default_, null, Money("20", "EUR"),
            listOf(Book("b0", "Draft", null, Genre.SCIENCE, null, Money("0", "EUR"), null)))
    )
}
