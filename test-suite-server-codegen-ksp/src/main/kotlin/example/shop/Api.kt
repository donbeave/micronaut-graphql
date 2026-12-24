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

import example.shop.gql.model.Author
import example.shop.gql.model.Book
import example.shop.gql.model.BookFilter
import example.shop.gql.model.BookPatch
import example.shop.gql.model.BookRef
import example.shop.gql.model.Genre
import example.shop.gql.model.NewBook
import example.shop.gql.model.Node
import example.shop.gql.model.Review
import example.shop.gql.model.SearchResult
import example.shop.gql.resolver.AddBookMutationResolver
import example.shop.gql.resolver.AuthorResolver
import example.shop.gql.resolver.BookAddedSubscriptionResolver
import example.shop.gql.resolver.BookQueryResolver
import example.shop.gql.resolver.BookResolver
import example.shop.gql.resolver.BooksQueryResolver
import example.shop.gql.resolver.CountQueryResolver
import example.shop.gql.resolver.FindBookMutationResolver
import example.shop.gql.resolver.NodeQueryResolver
import example.shop.gql.resolver.SearchQueryResolver
import example.shop.gql.resolver.UpdateBookMutationResolver
import graphql.GraphQLError
import graphql.execution.DataFetcherResult
import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.annotation.GraphQLApi
import io.micronaut.graphql.annotation.Query
import jakarta.inject.Singleton
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

@Singleton
class Catalog {
    val authors = mutableListOf(Author("a1", "Ursula"))
    val books = mutableListOf(
        Book("b1", "Earthsea", 200, Genre.FICTION, URI.create("https://example.org/b1"), "first"),
        Book("b2", "Physics", null, Genre.default_, null, null)
    )

    fun book(id: String): Book = requireNotNull(books.firstOrNull { it.id == id }) { "No book $id" }
}

@GraphQLApi
class QueryApi(private val catalog: Catalog) : BookQueryResolver, BooksQueryResolver, SearchQueryResolver,
    NodeQueryResolver, CountQueryResolver {

    override fun book(id: String): Book = catalog.book(id)

    override fun books(filter: BookFilter?, first: Int?): List<Book> = catalog.books
        .filter { filter?.genre == null || filter.genre == it.genre }
        .take(first ?: Int.MAX_VALUE)

    override fun search(text: String): List<DataFetcherResult<SearchResult>> = (catalog.books + catalog.authors).map {
        val result = DataFetcherResult.newResult<SearchResult>().data(it)
        if (text == "stale") {
            result.error(GraphQLError.newError().message("stale ${it.javaClass.simpleName}").build())
        }
        result.build()
    }

    override fun node(id: String): Node? = (catalog.books + catalog.authors).firstOrNull { it.id() == id }

    @Query("default")
    fun hello(): String = "d"

    override fun count(): CompletionStage<Int> = CompletableFuture.completedFuture(catalog.books.size)
}

@GraphQLApi
class CommandApi(private val catalog: Catalog) : AddBookMutationResolver, UpdateBookMutationResolver,
    FindBookMutationResolver, BookAddedSubscriptionResolver {

    override fun addBook(input: NewBook): Book {
        val book = Book("b" + (catalog.books.size + 1), input.title, input.pages, input.genre ?: Genre.SCIENCE, input.homepage, null)
        catalog.books.add(book)
        return book
    }

    override fun updateBook(id: String, patch: BookPatch): Book {
        val book = catalog.book(id)
        return Book(book.id, book.title, patch.pages.orElse(book.pages), book.genre, book.homepage, book.default_)
    }

    override fun findBook(by: BookRef): Book? = catalog.books.firstOrNull { it.id == by.id || it.title == by.title }

    override fun bookAdded(new_: Boolean?): Publisher<Book> = Flux.fromIterable(catalog.books)
}

@GraphQLApi
class TypeApi(private val catalog: Catalog) : BookResolver, AuthorResolver {

    override fun author(sources: List<Book>): Map<Book, Author> = sources.associateWith { catalog.authors.first() }

    override fun reviews(source: Book, last: Int?, environment: DataFetchingEnvironment): List<Review> =
        listOf(Review(5, "good of ${source.id}"), Review(4, environment.field.name))

    override fun books(sources: List<Author>): CompletionStage<Map<Author, List<DataFetcherResult<Book>>>> {
        val books = catalog.books.map { DataFetcherResult.newResult<Book>().data(it).build() }
        return CompletableFuture.completedFuture(sources.associateWith { books })
    }
}
