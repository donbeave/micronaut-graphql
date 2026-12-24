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

import graphql.ExecutionResult;
import graphql.GraphQL;
import io.micronaut.context.annotation.Property;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@MicronautTest(startApplication = false)
@Property(name = "graphql.schema.inert-directives", value = "resolved")
class NamesTest {

    @Inject
    GraphQL graphQL;

    private String data(String query) {
        ExecutionResult result = graphQL.execute(query);
        assertEquals(List.of(), result.getErrors());
        return result.<Object>getData().toString();
    }

    private String first(String subscription) {
        Publisher<ExecutionResult> stream = graphQL.execute(subscription).getData();
        return Flux.from(stream).blockFirst().getData().toString();
    }

    @Test
    void fields() {
        assertEquals("{price={amount=10, display=ten, class=first, class_=second, hashCode=7, rate=1.5, flags=[[true]]}}",
            data("{ price { amount display class class_ hashCode rate flags } }"));
    }

    @Test
    void typesArgumentsAndEnumValues() {
        assertEquals("{shape={__typename=record, label=xA, area=2.0, tags=[tag], parent={label=parent}, "
                + "scaled={label=xA2.0null}, owner=owner of xA}}",
            data("{ shape(choice: {byId: \"x\"}, java: A) { __typename label area(unit: new_) "
                + "... on record { tags parent { label } scaled(source: 2) { label } owner } } }"));
        assertEquals("{string={shape={__typename=record, label=a word}, any={__typename=Price}}}",
            data("{ string(default: \"word\") { shape { __typename label } any { __typename } } }"));
    }

    @Test
    void rootTypesAsOutput() {
        assertEquals("{anything=[{__typename=record}, {__typename=Price}, {__typename=Root, price={class=first}}, "
                + "{__typename=List, label=list}, {__typename=Nullable, tags=[tag]}]}",
            data("{ anything { __typename ... on Root { price { class } } ... on List { label } ... on Nullable { tags } } }"));
        assertEquals("{saveAll={root={price={amount=10}}, price=null}}",
            data("mutation { saveAll { root { price { amount } } price { amount } } }"));
    }

    @Test
    void inputs() {
        assertEquals("{save={id=3 new_ true 2.5}}",
            data("mutation { save(defaults: {int: 3, unit: new, names: null, price: 2.5}) { id } }"));
    }

    @Test
    void subscriptions() {
        assertEquals("{ticks=4}", first("subscription { ticks(every: 4) }"));
        assertEquals("{new=new}", first("subscription { new }"));
    }
}
