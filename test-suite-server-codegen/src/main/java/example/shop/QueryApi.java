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
import example.shop.gql.model.BookFilter;
import example.shop.gql.model.Node;
import example.shop.gql.model.SearchResult;
import example.shop.gql.resolver.BookQueryResolver;
import example.shop.gql.resolver.BooksQueryResolver;
import example.shop.gql.resolver.CountQueryResolver;
import example.shop.gql.resolver.NodeQueryResolver;
import example.shop.gql.resolver.SearchQueryResolver;
import graphql.GraphqlErrorBuilder;
import graphql.execution.DataFetcherResult;
import io.micronaut.graphql.annotation.GraphQLApi;
import io.micronaut.graphql.annotation.Query;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.stream.Stream;

@GraphQLApi
class QueryApi implements BookQueryResolver, BooksQueryResolver, SearchQueryResolver, NodeQueryResolver,
    CountQueryResolver {

    private final Catalog catalog;

    QueryApi(Catalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public Book book(String id) {
        return catalog.book(id);
    }

    @Override
    public List<Book> books(@Nullable BookFilter filter, @Nullable Integer first) {
        return catalog.books.stream()
            .filter(book -> filter == null || filter.genre() == null || filter.genre() == book.genre())
            .limit(first == null ? Long.MAX_VALUE : first)
            .toList();
    }

    @Override
    public List<DataFetcherResult<SearchResult>> search(String text) {
        return Stream.<SearchResult>concat(catalog.books.stream(), catalog.authors.stream())
            .map(result -> {
                DataFetcherResult.Builder<SearchResult> builder = DataFetcherResult.<SearchResult>newResult().data(result);
                if (text.equals("stale")) {
                    builder.error(GraphqlErrorBuilder.newError().message("stale " + result.getClass().getSimpleName()).build());
                }
                return builder.build();
            })
            .toList();
    }

    @Override
    public @Nullable Node node(String id) {
        return Stream.<Node>concat(catalog.books.stream(), catalog.authors.stream())
            .filter(node -> node.id().equals(id))
            .findFirst()
            .orElse(null);
    }

    @Query("default")
    public String hello() {
        return "d";
    }

    @Override
    public CompletionStage<Integer> count() {
        return CompletableFuture.completedFuture(catalog.books.size());
    }
}
