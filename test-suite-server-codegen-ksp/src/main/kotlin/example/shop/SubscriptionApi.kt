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
package example.shop

import example.shop.graphql.Author
import example.shop.graphql.Book
import example.shop.graphql.Genre
import example.shop.graphql.Node
import example.shop.graphql.SubscriptionBatchesResolver
import example.shop.graphql.SubscriptionBookAddedResolver
import example.shop.graphql.SubscriptionChangesResolver
import example.shop.graphql.SubscriptionPagesResolver
import io.micronaut.graphql.annotation.GraphQLApi
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux

@GraphQLApi
class SubscriptionApi(private val catalog: Catalog) : SubscriptionBookAddedResolver, SubscriptionChangesResolver,
    SubscriptionBatchesResolver, SubscriptionPagesResolver {

    override fun bookAdded(genre: Genre?): Publisher<Book> =
        Flux.fromIterable(catalog.books).filter { genre == null || genre == it.genre() }

    override fun changes(): Publisher<Node> = Flux.just<Node>(catalog.author, catalog.books.first())

    // publishers of lists of a narrower type than that of the interface
    override fun batches(): Publisher<List<Book>> = Flux.just<List<Book>>(catalog.books)

    override fun pages(): Publisher<List<List<Author>>> = Flux.just<List<List<Author>>>(listOf(listOf(catalog.author)))
}
