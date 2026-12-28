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

import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQL;
import io.micronaut.context.ApplicationContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ShopTest {

    private ApplicationContext context;
    private GraphQL graphQL;

    @BeforeEach
    void start() {
        context = ApplicationContext.run();
        graphQL = context.getBean(GraphQL.class);
    }

    @AfterEach
    void stop() {
        context.close();
    }

    @Test
    void queries() {
        assertEquals("{book={title=Earthsea, class=novel, genre=FICTION, homepage=https://example.org/b1, price={amount=9.50}, "
                + "author={name=Ursula, books=[{id=b1}, {id=b2}]}, reviews=[{stars=5, text=good}]}}",
            data("{ book(id: \"b1\") { title class genre homepage price { amount } author { name books { id } } "
                + "reviews(last: 1) { stars text } } }"));
        assertEquals("{books=[{title=Physics, genre=default}]}",
            data("{ books(filter: {genre: default}) { title genre } }"));
        assertEquals("{search=[{__typename=Book, title=Earthsea}, {__typename=Book, title=Physics}, {__typename=Author, name=Ursula}]}",
            data("{ search(text: \"x\") { __typename ... on Book { title } ... on Author { name } } }"));
        assertEquals("{node={__typename=Author, id=a1}}", data("{ node(id: \"a1\") { __typename id } }"));
    }

    @Test
    void interfacesAndUnions() {
        assertEquals("{node={__typename=Book, summary=about Physics, similar=[{__typename=Book, id=b0}]}}",
            data("{ node(id: \"b2\") { __typename summary similar { __typename id } } }"));
        assertEquals("{person={__typename=Author, name=Ursula, summary=writes, similar=[]}}",
            data("{ person { __typename name summary similar { id } } }"));
        assertEquals("{creators=[{__typename=Author, id=a1}]}", data("{ creators { __typename ... on Author { id } } }"));
        assertEquals("{items=[{__typename=Review, stars=3}, {__typename=Money, amount=1}]}",
            data("{ items { __typename ... on Review { stars } ... on Money { amount } } }"));
        assertEquals("{similar=[{__typename=Book, id=b0}]}", data("{ similar(id: \"b2\") { __typename id } }"));
        assertEquals("{book={summary=about Earthsea}, a={__typename=Author}}",
            data("{ book(id: \"b1\") { summary } a: node(id: \"a1\") { __typename } }"));
        assertEquals("{a={label=> Earthsea}, b={label=Ursula}}",
            data("{ a: node(id: \"b1\") { label(prefix: \"> \") } b: node(id: \"a1\") { label } }"));
        assertEquals("{book=book Earthsea, author=person}", data("{ book: kind(id: \"b1\") author: kind(id: \"a1\") }"));
    }

    @Test
    void mutationWithLiterals() {
        assertEquals("{addBook={id=b3, class=essay, genre=default, homepage=https://example.org/b3, price={currency=EUR}}}",
            data("mutation { addBook(input: {title: \"A\", class: \"essay\", genre: default, homepage: \"https://example.org/b3\", "
                + "price: {amount: \"1\", currency: \"EUR\"}}) { id class genre homepage price { currency } } }"));
    }

    @Test
    void mutationWithVariables() {
        ExecutionResult result = graphQL.execute(ExecutionInput.newExecutionInput()
            .query("mutation($input: NewBook!) { addBook(input: $input) { class genre price { amount } } }")
            .variables(Map.of("input", Map.of("title", "B", "class", "poem", "price", Map.of("amount", "2", "currency", "EUR"))))
            .build());

        assertEquals(List.of(), result.getErrors());
        assertEquals("{addBook={class=poem, genre=FICTION, price={amount=2}}}", result.<Object>getData().toString());
    }

    @Test
    void argumentsOfACustomScalarAndKeywordNames() {
        assertEquals("{byHomepage={id=b1}}", data("{ byHomepage(url: \"https://example.org/b1\") { id } }"));
        assertEquals("{retitle={id=b2, title=Optics}}", data("mutation { retitle(id: \"b2\", title: \"Optics\") { id title } }"));
        assertEquals("{default=poem}", data("mutation { default(class: \"poem\") }"));
        assertEquals("{book={price={format=$9.50}}}", data("{ book(id: \"b1\") { price { format(symbol: \"$\") } } }"));
    }

    @Test
    void subscriptions() {
        assertEquals(List.of("{bookAdded={title=Physics}}"), events("subscription { bookAdded(genre: default) { title } }"));
        assertEquals(List.of("{changes={__typename=Author, id=a1}}", "{changes={__typename=Book, id=b1}}"),
            events("subscription { changes { __typename id } }"));
        assertEquals(List.of("{batches=[{id=b1}, {id=b2}]}"), events("subscription { batches { id } }"));
        assertEquals(List.of("{pages=[[{id=a1}]]}"), events("subscription { pages { id } }"));
    }

    private List<String> events(String subscription) {
        ExecutionResult result = graphQL.execute(subscription);
        assertEquals(List.of(), result.getErrors());
        return Flux.from(result.<Publisher<ExecutionResult>>getData())
            .map(event -> {
                assertEquals(List.of(), event.getErrors());
                return event.<Object>getData().toString();
            })
            .collectList()
            .block(Duration.ofSeconds(10));
    }

    private String data(String query) {
        ExecutionResult result = graphQL.execute(query);
        assertEquals(List.of(), result.getErrors());
        return result.<Object>getData().toString();
    }
}
