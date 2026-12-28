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

import example.shop.graphql.Book;
import example.shop.graphql.Genre;
import example.shop.graphql.MutationAddBookResolver;
import example.shop.graphql.MutationDefaultResolver;
import example.shop.graphql.MutationRetitleResolver;
import example.shop.graphql.NewBook;
import org.jspecify.annotations.Nullable;
import io.micronaut.graphql.annotation.GraphQLApi;

@GraphQLApi
class MutationApi implements MutationAddBookResolver, MutationDefaultResolver, MutationRetitleResolver {

    private final Catalog catalog;

    MutationApi(Catalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public Book addBook(NewBook input) {
        Book book = new Book("b" + (catalog.books.size() + 1), input.title(), input.class_(),
            input.genre() == null ? Genre.SCIENCE : input.genre(), input.homepage(),
            new Money(input.price().amount(), input.price().currency()), null);
        catalog.books.add(book);
        return book;
    }

    @Override
    public @Nullable Book retitle(String id, String title) {
        for (int i = 0; i < catalog.books.size(); i++) {
            Book book = catalog.books.get(i);
            if (book.id().equals(id)) {
                Book retitled = new Book(id, title, book.class_(), book.genre(), book.homepage(), book.price(), book.similar());
                catalog.books.set(i, retitled);
                return retitled;
            }
        }
        return null;
    }

    // the field default has an argument class, neither of which Java can name so
    @Override
    public String default_(String class_) {
        return class_;
    }
}
