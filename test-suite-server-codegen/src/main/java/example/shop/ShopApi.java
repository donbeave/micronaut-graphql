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

import example.shop.graphql.Author;
import example.shop.graphql.Book;
import example.shop.graphql.BookFilter;
import example.shop.graphql.Creator;
import example.shop.graphql.Genre;
import example.shop.graphql.Item;
import example.shop.graphql.NewBook;
import example.shop.graphql.Node;
import example.shop.graphql.Person;
import example.shop.graphql.SearchResult;
import example.shop.graphql.Review;
import io.micronaut.graphql.annotation.Field;
import io.micronaut.graphql.annotation.GraphQLApi;
import io.micronaut.graphql.annotation.Mutation;
import io.micronaut.graphql.annotation.Query;
import io.micronaut.graphql.annotation.Source;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

@GraphQLApi
class ShopApi {

    private final Catalog catalog;

    ShopApi(Catalog catalog) {
        this.catalog = catalog;
    }

    @Query
    @Nullable Book book(String id) {
        return catalog.books.stream().filter(book -> book.id().equals(id)).findFirst().orElse(null);
    }

    @Query
    List<Book> books(@Nullable BookFilter filter, @Nullable Integer first) {
        return catalog.books.stream()
            .filter(book -> filter == null || filter.genre() == null || filter.genre() == book.genre())
            .limit(first == null ? Long.MAX_VALUE : first)
            .toList();
    }

    @Query
    List<SearchResult> search(String text) {
        return Stream.<SearchResult>concat(catalog.books.stream(), Stream.of(catalog.author)).toList();
    }

    @Query
    @Nullable Node node(String id) {
        return catalog.author.id().equals(id) ? catalog.author : book(id);
    }

    @Query
    @Nullable Person person() {
        return catalog.author;
    }

    @Query
    List<Creator> creators() {
        return List.of(catalog.author);
    }

    @Query
    List<Item> items() {
        return List.of(new Review(3, null), new Money("1", "EUR"));
    }

    // through the accessor of the interface
    @Query
    List<Node> similar(String id) {
        Node node = node(id);
        return node == null || node.similar() == null ? List.of() : List.copyOf(node.similar());
    }

    // no default branch, as the interface is sealed
    @Query
    @Nullable String kind(String id) {
        return switch (node(id)) {
            case Book book -> "book " + book.title();
            case Person person -> "person";
            case null -> null;
        };
    }

    @Mutation
    Book addBook(NewBook input) {
        Book book = new Book("b" + (catalog.books.size() + 1), input.title(), input.class_(),
            input.genre() == null ? Genre.SCIENCE : input.genre(), input.homepage(),
            new Money(input.price().amount(), input.price().currency()), null);
        catalog.books.add(book);
        return book;
    }

    @Field
    Author author(@Source Book book) {
        return catalog.author;
    }

    @Field
    String summary(@Source Book book) {
        return "about " + book.title();
    }

    @Field
    String label(@Source Book book, @Nullable String prefix) {
        return Objects.toString(prefix, "") + book.title();
    }

    @Field
    String label(@Source Author author, @Nullable String prefix) {
        return Objects.toString(prefix, "") + author.name();
    }

    @Field
    List<Review> reviews(@Source Book book, @Nullable Integer last) {
        return Stream.of(new Review(5, "good"), new Review(4, null)).limit(last == null ? Long.MAX_VALUE : last).toList();
    }

    @Field
    List<Book> books(@Source Author author) {
        return catalog.books;
    }
}
