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
import example.shop.graphql.AuthorBooksResolver;
import example.shop.graphql.AuthorLabelResolver;
import example.shop.graphql.Book;
import example.shop.graphql.BookAuthorResolver;
import example.shop.graphql.BookLabelResolver;
import example.shop.graphql.BookReviewsResolver;
import example.shop.graphql.BookSummaryResolver;
import example.shop.graphql.MoneyFormatResolver;
import example.shop.graphql.Review;
import io.micronaut.graphql.annotation.GraphQLApi;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

// one bean can implement the resolver interfaces of several types
@GraphQLApi
class TypeApi implements BookAuthorResolver, BookSummaryResolver, BookLabelResolver, BookReviewsResolver,
    AuthorLabelResolver, AuthorBooksResolver, MoneyFormatResolver {

    private final Catalog catalog;

    TypeApi(Catalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public Author author(Book source) {
        return catalog.author;
    }

    @Override
    public String summary(Book source) {
        return "about " + source.title();
    }

    @Override
    public String label(Book source, @Nullable String prefix) {
        return Objects.toString(prefix, "") + source.title();
    }

    @Override
    public String label(Author source, @Nullable String prefix) {
        return Objects.toString(prefix, "") + source.name();
    }

    @Override
    public List<Review> reviews(Book source, @Nullable Integer last) {
        return Stream.of(new Review(5, "good"), new Review(4, null)).limit(last == null ? Long.MAX_VALUE : last).toList();
    }

    @Override
    public List<Book> books(Author source) {
        return catalog.books;
    }

    // of a class of the application, which a type mapping names
    @Override
    public String format(Money source, String symbol) {
        return symbol + source.amount();
    }
}
