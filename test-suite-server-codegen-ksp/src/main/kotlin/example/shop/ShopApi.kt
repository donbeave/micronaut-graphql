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
import example.shop.graphql.Creator
import example.shop.graphql.Genre
import example.shop.graphql.Item
import example.shop.graphql.NewBook
import example.shop.graphql.Node
import example.shop.graphql.Person
import example.shop.graphql.SearchResult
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

    @Query
    fun person(): Person? = catalog.author

    @Query
    fun creators(): List<Creator> = listOf(catalog.author)

    @Query
    fun items(): List<Item> = listOf(Review(3, null), Money("1", "EUR"))

    // through the accessor of the interface
    @Query
    fun similar(id: String): List<Node> = node(id)?.similar().orEmpty()

    // no else branch, as the interface is sealed
    @Query
    fun kind(id: String): String? = when (val node = node(id)) {
        is Book -> "book ${node.title()}"
        is Person -> "person"
        null -> null
    }

    @Mutation
    fun addBook(input: NewBook): Book {
        val book = Book(
            "b${catalog.books.size + 1}", input.title(), input.class_(), input.genre() ?: Genre.SCIENCE,
            input.homepage(), Money(input.price().amount(), input.price().currency()), null
        )
        catalog.books.add(book)
        return book
    }

    @Field
    fun author(@Source book: Book): Author = catalog.author

    @Field
    fun summary(@Source book: Book): String = "about ${book.title()}"

    @Field
    fun label(@Source book: Book, prefix: String?): String = prefix.orEmpty() + book.title()

    @Field
    fun label(@Source author: Author, prefix: String?): String = prefix.orEmpty() + author.name()

    @Field
    fun reviews(@Source book: Book, last: Int?): List<Review> =
        listOf(Review(5, "good"), Review(4, null)).take(last ?: Int.MAX_VALUE)

    @Field
    fun books(@Source author: Author): List<Book> = catalog.books
}
