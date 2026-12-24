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

import example.shop.gql.model.Author;
import example.shop.gql.model.Book;
import example.shop.gql.model.Genre;
import jakarta.inject.Singleton;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

@Singleton
class Catalog {
    final List<Author> authors = new ArrayList<>(List.of(new Author("a1", "Ursula")));
    final List<Book> books = new ArrayList<>(List.of(
        new Book("b1", "Earthsea", 200, Genre.FICTION, URI.create("https://example.org/b1"), "first"),
        new Book("b2", "Physics", null, Genre.default_, null, null)));

    Book book(String id) {
        return books.stream().filter(book -> book.id().equals(id)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("No book " + id));
    }
}
