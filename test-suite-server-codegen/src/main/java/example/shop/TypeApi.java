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
import graphql.execution.DataFetcherResult;
import graphql.schema.DataFetchingEnvironment;
import io.micronaut.graphql.annotation.GraphQLApi;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.stream.Collectors;

@GraphQLApi
class TypeApi implements BookResolver, AuthorResolver {

    private final Catalog catalog;

    TypeApi(Catalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public Map<Book, Author> author(List<Book> sources) {
        return sources.stream().collect(Collectors.toMap(Function.identity(), book -> catalog.authors.getFirst()));
    }

    @Override
    public List<Review> reviews(Book source, @Nullable Integer last, DataFetchingEnvironment environment) {
        return List.of(new Review(5, "good of " + source.id()), new Review(4, environment.getField().getName()));
    }

    @Override
    public CompletionStage<Map<Author, List<DataFetcherResult<Book>>>> books(List<Author> sources) {
        List<DataFetcherResult<Book>> books = catalog.books.stream()
            .map(book -> DataFetcherResult.<Book>newResult().data(book).build())
            .toList();
        return CompletableFuture.completedFuture(sources.stream().collect(Collectors.toMap(Function.identity(), author -> books)));
    }
}
