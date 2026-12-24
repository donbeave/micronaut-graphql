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
import example.shop.gql.model.Review;
import example.shop.gql.resolver.AuthorResolver;
import example.shop.gql.resolver.BookResolver;
import io.micronaut.graphql.annotation.GraphQLApi;
import org.jspecify.annotations.Nullable;

import java.util.List;

@GraphQLApi
class TypeApi implements BookResolver, AuthorResolver {

    private final Catalog catalog;

    TypeApi(Catalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public Author author(Book source) {
        return catalog.authors.getFirst();
    }

    @Override
    public List<Review> reviews(Book source, @Nullable Integer last) {
        return List.of(new Review(5, "good of " + source.id()), new Review(4, null));
    }

    @Override
    public List<Book> books(Author source) {
        return catalog.books;
    }
}
