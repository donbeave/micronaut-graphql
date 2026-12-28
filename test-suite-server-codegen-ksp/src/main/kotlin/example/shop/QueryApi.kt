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
import example.shop.graphql.Item
import example.shop.graphql.Node
import example.shop.graphql.Person
import example.shop.graphql.QueryBookResolver
import example.shop.graphql.QueryBooksResolver
import example.shop.graphql.QueryByHomepageResolver
import example.shop.graphql.QueryCreatorsResolver
import example.shop.graphql.QueryItemsResolver
import example.shop.graphql.QueryKindResolver
import example.shop.graphql.QueryNodeResolver
import example.shop.graphql.QueryPersonResolver
import example.shop.graphql.QuerySearchResolver
import example.shop.graphql.QuerySimilarResolver
import example.shop.graphql.Review
import example.shop.graphql.SearchResult
import io.micronaut.graphql.annotation.GraphQLApi
import java.net.URI

// the methods take their annotations from the generated interfaces
@GraphQLApi
class QueryApi(private val catalog: Catalog) : QueryBookResolver, QueryBooksResolver, QueryByHomepageResolver, QuerySearchResolver,
    QueryNodeResolver, QueryPersonResolver, QueryCreatorsResolver, QueryItemsResolver, QuerySimilarResolver, QueryKindResolver {

    override fun book(id: String): Book? = catalog.books.firstOrNull { it.id() == id }

    override fun books(filter: BookFilter?, first: Int?): List<Book> = catalog.books
        .filter { filter?.genre() == null || filter.genre() == it.genre() }
        .take(first ?: Int.MAX_VALUE)

    override fun byHomepage(url: URI): Book? = catalog.books.firstOrNull { it.homepage() == url }

    override fun search(text: String): List<SearchResult> = catalog.books + catalog.author

    override fun node(id: String): Node? = if (catalog.author.id() == id) catalog.author else book(id)

    override fun person(): Person? = catalog.author

    // a list of a narrower type than the List<? extends Creator> of the interface
    override fun creators(): List<Author> = listOf(catalog.author)

    override fun items(): List<Item> = listOf(Review(3, null), Money("1", "EUR"))

    // through the accessor of the interface
    override fun similar(id: String): List<Node> = node(id)?.similar().orEmpty()

    // no else branch, as the interface is sealed
    override fun kind(id: String): String? = when (val node = node(id)) {
        is Book -> "book ${node.title()}"
        is Person -> "person"
        null -> null
    }
}
