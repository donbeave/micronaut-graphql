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
import example.shop.graphql.AuthorBooksResolver
import example.shop.graphql.AuthorLabelResolver
import example.shop.graphql.Book
import example.shop.graphql.BookAuthorResolver
import example.shop.graphql.BookLabelResolver
import example.shop.graphql.BookReviewsResolver
import example.shop.graphql.BookSummaryResolver
import example.shop.graphql.MoneyFormatResolver
import example.shop.graphql.Review
import io.micronaut.graphql.annotation.GraphQLApi

// one bean can implement the resolver interfaces of several types
@GraphQLApi
class TypeApi(private val catalog: Catalog) : BookAuthorResolver, BookSummaryResolver, BookLabelResolver, BookReviewsResolver,
    AuthorLabelResolver, AuthorBooksResolver, MoneyFormatResolver {

    override fun author(source: Book): Author = catalog.author

    override fun summary(source: Book): String = "about ${source.title()}"

    override fun label(source: Book, prefix: String?): String = prefix.orEmpty() + source.title()

    override fun label(source: Author, prefix: String?): String = prefix.orEmpty() + source.name()

    override fun reviews(source: Book, last: Int?): List<Review> =
        listOf(Review(5, "good"), Review(4, null)).take(last ?: Int.MAX_VALUE)

    override fun books(source: Author): List<Book> = catalog.books

    // of a class of the application, which a type mapping names
    override fun format(source: Money, symbol: String): String = symbol + source.amount
}
