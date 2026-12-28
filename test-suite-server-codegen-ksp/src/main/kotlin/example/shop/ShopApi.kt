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
import example.shop.graphql.BookFilter
import example.shop.graphql.Genre
import example.shop.graphql.NewBook
import example.shop.graphql.Review
import io.micronaut.graphql.annotation.Field
import io.micronaut.graphql.annotation.GraphQLApi
import io.micronaut.graphql.annotation.Mutation
import io.micronaut.graphql.annotation.Query
import io.micronaut.graphql.annotation.Source

@GraphQLApi
class ShopApi(private val catalog: Catalog) {

    @Query
    fun book(id: String): Book? = catalog.books.firstOrNull { it.id() == id }

    @Query
    fun books(filter: BookFilter?, first: Int?): List<Book> = catalog.books
        .filter { filter?.genre() == null || filter.genre() == it.genre() }
        .take(first ?: Int.MAX_VALUE)

    @Query
    fun search(text: String): List<SearchResult> = catalog.books + catalog.author

    @Query
    fun node(id: String): Node? = if (catalog.author.id() == id) catalog.author else book(id)

    @Mutation
    fun addBook(input: NewBook): Book {
        val book = Book(
            "b${catalog.books.size + 1}", input.title(), input.class_(), input.genre() ?: Genre.SCIENCE,
            input.homepage(), Money(input.price().amount(), input.price().currency())
        )
        catalog.books.add(book)
        return book
    }

    @Field
    fun author(@Source book: Book): Author = catalog.author

    @Field
    fun reviews(@Source book: Book, last: Int?): List<Review> =
        listOf(Review(5, "good"), Review(4, null)).take(last ?: Int.MAX_VALUE)

    @Field
    fun books(@Source author: Author): List<Book> = catalog.books
}
