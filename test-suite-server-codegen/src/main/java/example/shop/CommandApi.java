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
package example.shop;

import example.shop.gql.model.Book;
import example.shop.gql.model.BookPatch;
import example.shop.gql.model.BookRef;
import example.shop.gql.model.Genre;
import example.shop.gql.model.NewBook;
import example.shop.gql.resolver.AddBookMutationResolver;
import example.shop.gql.resolver.BookAddedSubscriptionResolver;
import example.shop.gql.resolver.FindBookMutationResolver;
import example.shop.gql.resolver.UpdateBookMutationResolver;
import io.micronaut.graphql.InputValue;
import io.micronaut.graphql.annotation.GraphQLApi;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

@GraphQLApi
class CommandApi implements AddBookMutationResolver, UpdateBookMutationResolver, FindBookMutationResolver,
    BookAddedSubscriptionResolver {

    private final Catalog catalog;

    CommandApi(Catalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public Book addBook(NewBook input) {
        Genre genre = input.genre() == null ? Genre.SCIENCE : input.genre();
        Book book = new Book("b" + (catalog.books.size() + 1), input.title(), input.pages(), genre, input.homepage(), null);
        catalog.books.add(book);
        return book;
    }

    @Override
    public Book updateBook(String id, BookPatch patch) {
        Book book = catalog.book(id);
        Integer pages = patch.pages().orElse(book.pages());
        return new Book(book.id(), book.title(), pages, book.genre(), book.homepage(), book.default_());
    }

    @Override
    public @Nullable Book findBook(BookRef by) {
        return catalog.books.stream()
            .filter(book -> book.id().equals(by.id()) || book.title().equals(by.title()))
            .findFirst()
            .orElse(null);
    }

    @Override
    public Publisher<Book> bookAdded(@Nullable Boolean new_) {
        return Flux.fromIterable(catalog.books);
    }
}
