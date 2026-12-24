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

import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.GraphQLError;
import io.micronaut.context.ApplicationContext;
import io.micronaut.graphql.GraphQLExecutor;
import io.micronaut.graphql.GraphQLRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SchemaFirstServerTest {

    private ApplicationContext context;
    private GraphQLExecutor graphQL;

    @BeforeEach
    void start() {
        context = ApplicationContext.run();
        graphQL = context.getBean(GraphQLExecutor.class);
    }

    @AfterEach
    void stop() {
        context.close();
    }

    // the executor, unlike the GraphQL bean alone, sets the data loaders that batched resolvers need
    private ExecutionResult execute(String query) {
        return graphQL.execute(GraphQLRequest.builder(query).build()).toCompletableFuture().join();
    }

    private String data(String query) {
        ExecutionResult result = execute(query);
        assertEquals(List.of(), result.getErrors());
        return result.<Object>getData().toString();
    }

    @Test
    void queries() {
        assertEquals("{book={title=Earthsea, genre=FICTION, homepage=https://example.org/b1, default=first, "
                + "author={name=Ursula}, reviews=[{stars=5, text=good of b1}, {stars=4, text=reviews}]}}",
            data("{ book(id: \"b1\") { title genre homepage default author { name } reviews { stars text } } }"));
        assertEquals("{books=[{title=Physics, genre=default}], default=d, count=2}",
            data("{ books(filter: {genre: default}) { title genre } default count }"));
        assertEquals("{search=[{__typename=Book, title=Earthsea}, {__typename=Book, title=Physics}, {__typename=Author, name=Ursula}]}",
            data("{ search(text: \"x\") { __typename ... on Book { title } ... on Author { name } } }"));
        assertEquals("{node={id=a1, books=[{id=b1}, {id=b2}]}}",
            data("{ node(id: \"a1\") { id ... on Author { books { id } } } }"));
    }

    @Test
    void mutationsAndSubscription() {
        assertEquals("{findBook={id=b1}}", data("mutation { findBook(by: {title: \"Earthsea\"}) { id } }"));
        assertEquals("{updateBook={pages=200}}", data("mutation { updateBook(id: \"b1\", patch: {title: \"t\"}) { pages } }"));
        assertEquals("{updateBook={pages=null}}", data("mutation { updateBook(id: \"b1\", patch: {pages: null}) { pages } }"));
        assertEquals("{a={genre=FICTION}, b={genre=SCIENCE}}", data("mutation { "
            + "a: addBook(input: {title: \"A\", authorId: \"a1\"}) { genre } "
            + "b: addBook(input: {title: \"B\", authorId: \"a1\", genre: null}) { genre } }"));
        Publisher<ExecutionResult> stream = execute("subscription { bookAdded(new: true) { id } }").getData();
        assertEquals(Map.of("bookAdded", Map.of("id", "b1")), Flux.from(stream).blockFirst().getData());
    }

    @Test
    void errorsBesideData() {
        ExecutionResult result = execute("{ search(text: \"stale\") { ... on Author { books { title } } } }");

        assertEquals("{search=[{}, {}, {books=[{title=Earthsea}, {title=Physics}]}]}", result.<Object>getData().toString());
        assertEquals(List.of("stale Book", "stale Book", "stale Author"),
            result.getErrors().stream().map(GraphQLError::getMessage).toList());
    }

    @Test
    void errors() {
        // the executor keeps the message of an exception from the client
        GraphQLError error = execute("{ book(id: \"nope\") { id } }").getErrors().getFirst();
        assertEquals("Internal server error", error.getMessage());
        assertEquals(List.of("book"), error.getPath());
        // the GraphQL bean alone gives it, so the exception is the one of the resolver
        error = context.getBean(GraphQL.class).execute("{ book(id: \"nope\") { id } }").getErrors().getFirst();
        assertEquals("Exception while fetching data (/book) : No book nope", error.getMessage());
        error = execute("mutation { findBook(by: {id: \"b1\", title: \"x\"}) { id } }").getErrors().getFirst();
        assertEquals("Validation error (WrongType@[findBook]) : Exactly one key must be specified for OneOf type 'BookRef'.", error.getMessage());
    }
}
