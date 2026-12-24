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
package example.names.app;

import example.names.model.Anything;
import example.names.model.Choice;
import example.names.model.Defaults;
import example.names.model.Price;
import example.names.model.Query;
import example.names.model.Root;
import example.names.model.Saved;
import example.names.model.Shape;
import example.names.model.String__;
import example.names.model.Unit;
import example.names.model.java_;
import example.names.model.record_;
import example.names.resolver.AnythingQueryResolver;
import example.names.resolver.NewSubscriptionResolver;
import example.names.resolver.PriceQueryResolver;
import example.names.resolver.RecordResolver;
import example.names.resolver.SaveAllMutationResolver;
import example.names.resolver.SaveMutationResolver;
import example.names.resolver.ShapeQueryResolver;
import example.names.resolver.StringQueryResolver;
import example.names.resolver.TicksSubscriptionResolver;
import io.micronaut.graphql.annotation.GraphQLApi;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.util.List;

@GraphQLApi
class NamesApi implements PriceQueryResolver, ShapeQueryResolver, AnythingQueryResolver, StringQueryResolver,
    SaveMutationResolver, SaveAllMutationResolver, TicksSubscriptionResolver, NewSubscriptionResolver, RecordResolver {

    private static final record_ PARENT = new record_("parent", 1, null, null);
    private static final Price PRICE = new Price(BigDecimal.TEN, "ten", "first", "second", 7, 1.5, List.of(List.of(true)));

    @Override
    public Price price() {
        return PRICE;
    }

    @Override
    public Shape shape(@Nullable Choice choice, @Nullable java_ java) {
        return new record_(choice.byId() + java, 2, List.of("tag"), PARENT);
    }

    @Override
    public List<Anything> anything() {
        return List.of(PARENT, PRICE, new Root(),
            new example.names.model.List(3, null, "list"),
            new example.names.model.Nullable(null, List.of("tag"), null));
    }

    @Override
    public String__ string(@Nullable String default_) {
        return new String__(new record_("a " + default_, 1, null, null), PRICE);
    }

    @Override
    public Query save(Defaults defaults) {
        return new Query(defaults.int_() + " " + defaults.unit() + " " + defaults.names().isNull() + " " + defaults.price().get());
    }

    @Override
    public Saved saveAll() {
        return new Saved(new Root(), null);
    }

    @Override
    public Publisher<Integer> ticks(int every) {
        return Flux.just(every);
    }

    @Override
    public Publisher<String> new_() {
        return Flux.just("new");
    }

    @Override
    public double area(record_ source, @Nullable Unit unit) {
        return unit == Unit.new__ ? source.size() : 0;
    }

    @Override
    public record_ scaled(record_ source__, double source, @Nullable Double source_) {
        return new record_(source__.label() + source + source_, 0, null, null);
    }

    @Override
    public String owner(record_ source) {
        return "owner of " + source.label();
    }
}
