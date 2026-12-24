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
import io.micronaut.context.ApplicationContext;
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

    private String data(String query) {
        ExecutionResult result = graphQL.execute(query);
        assertEquals(List.of(), result.getErrors());
        return result.<Object>getData().toString();
    }

    @Test
    void queries() {
        assertEquals("{book={title=Earthsea, genre=FICTION, homepage=https://example.org/b1, default=first, "
                + "author={name=Ursula}, reviews=[{stars=5, text=good of b1}, {stars=4, text=null}]}}",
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
        Publisher<ExecutionResult> stream = graphQL.execute("subscription { bookAdded(new: true) { id } }").getData();
        assertEquals(Map.of("bookAdded", Map.of("id", "b1")), Flux.from(stream).blockFirst().getData());
    }

    @Test
    void errors() {
        assertEquals("Exception while fetching data (/book) : No book nope",
            graphQL.execute("{ book(id: \"nope\") { id } }").getErrors().getFirst().getMessage().replaceAll("^.*?(Exception)", "$1"));
        assertEquals(1, graphQL.execute("mutation { findBook(by: {id: \"b1\", title: \"x\"}) { id } }").getErrors().size());
    }
}
