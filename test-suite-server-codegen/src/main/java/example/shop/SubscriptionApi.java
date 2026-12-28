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
import example.shop.graphql.Genre;
import example.shop.graphql.Node;
import example.shop.graphql.SubscriptionBatchesResolver;
import example.shop.graphql.SubscriptionBookAddedResolver;
import example.shop.graphql.SubscriptionChangesResolver;
import example.shop.graphql.SubscriptionPagesResolver;
import io.micronaut.graphql.annotation.GraphQLApi;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

import java.util.List;

@GraphQLApi
class SubscriptionApi implements SubscriptionBookAddedResolver, SubscriptionChangesResolver,
    SubscriptionBatchesResolver, SubscriptionPagesResolver {

    private final Catalog catalog;

    SubscriptionApi(Catalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public Publisher<Book> bookAdded(@Nullable Genre genre) {
        return Flux.fromIterable(catalog.books).filter(book -> genre == null || genre == book.genre());
    }

    @Override
    public Publisher<Node> changes() {
        return Flux.just(catalog.author, catalog.books.get(0));
    }

    // publishers of lists of a narrower type than that of the interface
    @Override
    public Publisher<List<Book>> batches() {
        return Flux.just(catalog.books);
    }

    @Override
    public Publisher<List<List<Author>>> pages() {
        return Flux.just(List.of(List.of(catalog.author)));
    }
}
