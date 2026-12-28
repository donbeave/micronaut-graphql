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
import example.shop.graphql.Item;
import example.shop.graphql.Node;
import example.shop.graphql.Person;
import example.shop.graphql.QueryBookResolver;
import example.shop.graphql.QueryBooksResolver;
import example.shop.graphql.QueryByHomepageResolver;
import example.shop.graphql.QueryCreatorsResolver;
import example.shop.graphql.QueryItemsResolver;
import example.shop.graphql.QueryKindResolver;
import example.shop.graphql.QueryNodeResolver;
import example.shop.graphql.QueryPersonResolver;
import example.shop.graphql.QuerySearchResolver;
import example.shop.graphql.QuerySimilarResolver;
import example.shop.graphql.Review;
import example.shop.graphql.SearchResult;
import io.micronaut.graphql.annotation.GraphQLApi;
import java.net.URI;
import java.util.List;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

// the methods take their annotations from the generated interfaces
@GraphQLApi
class QueryApi implements QueryBookResolver, QueryBooksResolver, QueryByHomepageResolver, QuerySearchResolver, QueryNodeResolver,
    QueryPersonResolver, QueryCreatorsResolver, QueryItemsResolver, QuerySimilarResolver, QueryKindResolver {

    private final Catalog catalog;

    QueryApi(Catalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public @Nullable Book book(String id) {
        return catalog.books.stream().filter(book -> book.id().equals(id)).findFirst().orElse(null);
    }

    @Override
    public List<Book> books(@Nullable BookFilter filter, @Nullable Integer first) {
        return catalog.books.stream()
            .filter(book -> filter == null || filter.genre() == null || filter.genre() == book.genre())
            .limit(first == null ? Long.MAX_VALUE : first)
            .toList();
    }

    @Override
    public @Nullable Book byHomepage(URI url) {
        return catalog.books.stream().filter(book -> url.equals(book.homepage())).findFirst().orElse(null);
    }

    @Override
    public List<SearchResult> search(String text) {
        return Stream.<SearchResult>concat(catalog.books.stream(), Stream.of(catalog.author)).toList();
    }

    @Override
    public @Nullable Node node(String id) {
        return catalog.author.id().equals(id) ? catalog.author : book(id);
    }

    @Override
    public @Nullable Person person() {
        return catalog.author;
    }

    // a list of a narrower type than the List<? extends Creator> of the interface
    @Override
    public List<Author> creators() {
        return List.of(catalog.author);
    }

    @Override
    public List<Item> items() {
        return List.of(new Review(3, null), new Money("1", "EUR"));
    }

    // through the accessor of the interface
    @Override
    public List<Node> similar(String id) {
        Node node = node(id);
        return node == null || node.similar() == null ? List.of() : List.copyOf(node.similar());
    }

    // no default branch, as the interface is sealed
    @Override
    public @Nullable String kind(String id) {
        return switch (node(id)) {
            case Book book -> "book " + book.title();
            case Person person -> "person";
            case null -> null;
        };
    }
}
