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

import example.shop.graphql.Book
import example.shop.graphql.Genre
import example.shop.graphql.MutationAddBookResolver
import example.shop.graphql.MutationDefaultResolver
import example.shop.graphql.MutationRetitleResolver
import example.shop.graphql.NewBook
import io.micronaut.graphql.annotation.GraphQLApi

@GraphQLApi
class MutationApi(private val catalog: Catalog) : MutationAddBookResolver, MutationDefaultResolver, MutationRetitleResolver {

    override fun addBook(input: NewBook): Book {
        val book = Book(
            "b${catalog.books.size + 1}", input.title(), input.class_(), input.genre() ?: Genre.SCIENCE,
            input.homepage(), Money(input.price().amount(), input.price().currency()), null
        )
        catalog.books.add(book)
        return book
    }

    override fun retitle(id: String, title: String): Book? {
        val index = catalog.books.indexOfFirst { it.id() == id }
        if (index < 0) {
            return null
        }
        val book = catalog.books[index]
        catalog.books[index] = Book(id, title, book.class_(), book.genre(), book.homepage(), book.price(), book.similar())
        return catalog.books[index]
    }

    // the field default has an argument class, neither of which Java can name so
    override fun default_(class_: String): String = class_
}
