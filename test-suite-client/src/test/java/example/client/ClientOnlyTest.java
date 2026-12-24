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
package example.client;

import example.client.async.AsyncStoreClient;
import example.client.generated.BookEdit;
import example.client.generated.EditBookMutation;
import example.client.generated.FindBookQuery;
import example.client.generated.GeneratedStoreClient;
import example.client.generated.ShelfQuery;
import example.client.publisher.PublisherStoreClient;
import example.client.responses.ResponseStoreClient;
import io.micronaut.core.reflect.ClassUtils;
import io.micronaut.graphql.InputValue;
import io.micronaut.graphql.client.GraphQLClientException;
import io.micronaut.graphql.client.GraphQLResponse;
import io.micronaut.json.JsonMapper;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The client in an application without the GraphQL server module, against a stub service.
 */
@MicronautTest
class ClientOnlyTest {

    @Inject
    StoreClient client;

    @Inject
    StoreClient.Sse sseClient;

    @Inject
    GeneratedStoreClient generated;

    @Inject
    AsyncStoreClient async;

    @Inject
    PublisherStoreClient publisher;

    @Inject
    ResponseStoreClient responses;

    @Inject
    RootClientFilter filter;

    @Inject
    JsonMapper jsonMapper;

    @Test
    void theServerModuleIsNotOnTheClasspath() {
        ClassLoader classLoader = getClass().getClassLoader();
        assertFalse(ClassUtils.isPresent("io.micronaut.graphql.GraphQLController", classLoader));
        assertFalse(ClassUtils.isPresent("io.micronaut.graphql.GraphQLResponseBodyReader", classLoader));
        List<String> serverEntries = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
            .filter(entry -> entry.matches(".*[/\\\\]micronaut-graphql-\\d[^/\\\\]*\\.jar")
                || entry.contains(File.separator + "graphql" + File.separator + "build" + File.separator + "classes")
                || entry.contains(File.separator + "graphql" + File.separator + "build" + File.separator + "libs"))
            .toList();
        assertEquals(List.of(), serverEntries);
        assertTrue(ClassUtils.isPresent("io.micronaut.graphql.client.annotation.GraphQLClient", classLoader));
    }

    @Test
    void aQueryReadsAGraphQLResponse() {
        assertEquals(new Book("1", "Excession", List.of("sf")), client.book("1"));
        assertNull(client.book("42"));
    }

    @Test
    void theTypeNameThatAUnionIsReadByIsAddedToTheDocument() {
        assertEquals(List.of(new Item.BookItem("Excession"), new Item.FilmItem(90)), client.items());
    }

    @Test
    void aMutationSendsAnInputObject() {
        assertEquals(new Book("3", "Matter", List.of("culture")), client.addBook(new BookInput("Matter", List.of("culture"), null)));
    }

    @Test
    void anOmittedInputFieldIsLeftOut() {
        assertEquals("{}", client.updateBook("1", new StoreClient.BookPatch(InputValue.omitted(), InputValue.omitted())));
        assertEquals("{\"title\":\"Matter\"}", client.updateBook("1", new StoreClient.BookPatch(InputValue.of("Matter"), InputValue.omitted())));
    }

    @Test
    void theRecordsOfTheGeneratorSendWhatIsSetAndTheNulls() {
        BookEdit mustOnly = new BookEdit(1, InputValue.omitted(), InputValue.omitted(), InputValue.omitted());
        assertEquals("{\"edit\":{\"must\":1}}", client.editBook(mustOnly, InputValue.omitted()));

        BookEdit nested = new BookEdit(2, InputValue.of("Matter"), InputValue.nullValue(), InputValue.of(mustOnly));
        assertEquals("{\"edit\":{\"must\":2,\"title\":\"Matter\",\"tags\":null,\"next\":{\"must\":1}},\"note\":null}",
            client.editBook(nested, InputValue.nullValue()));
    }

    // as a plain HTTP client would send them, with the mapper of the application
    @Test
    void theVariablesRecordOfTheGeneratorLeavesOutWhatIsOmitted() throws IOException {
        BookEdit mustOnly = new BookEdit(1, InputValue.omitted(), InputValue.nullValue(), InputValue.omitted());

        assertEquals("{\"edit\":{\"must\":1,\"tags\":null}}",
            jsonMapper.writeValueAsString(new EditBookMutation.Variables(mustOnly, InputValue.omitted())));
    }

    @Test
    void theGeneratedInterfaceRunsItsOperations() {
        FindBookQuery.Book found = generated.findBook("1");
        assertEquals(new FindBookQuery.Book("1", "Excession", List.of("sf")), found);
        assertNull(generated.findBook("42"));

        assertEquals("Matter", generated.addBook(new example.client.generated.BookInput("Matter", List.of("culture"), InputValue.omitted()))
            .title());

        ShelfQuery shelf = generated.shelf("7", "8");
        assertEquals("7", shelf.first().title());
        assertNull(shelf.second());

        assertEquals("{\"edit\":{\"must\":1}}",
            generated.editBook(new BookEdit(1, InputValue.omitted(), InputValue.omitted(), InputValue.omitted()), InputValue.omitted()));

        assertEquals(List.of(1, 2, 3), Flux.from(generated.ticks(3)).collectList().block(Duration.ofSeconds(10)));
    }

    @Test
    void theGeneratedInterfaceWithStagesRunsItsOperations() {
        assertEquals("Excession", async.findBook("1").toCompletableFuture().join().title());
        assertNull(async.findBook("42").toCompletableFuture().join());
    }

    @Test
    void theGeneratedInterfaceWithPublishersRunsItsOperations() {
        assertEquals("Excession", Flux.from(publisher.findBook("1")).blockFirst(Duration.ofSeconds(10)).title());
        assertNull(Flux.from(publisher.findBook("42")).blockFirst(Duration.ofSeconds(10)));
        assertEquals(List.of(1, 2, 3), Flux.from(publisher.ticks(3)).collectList().block(Duration.ofSeconds(10)));
    }

    @Test
    void theGeneratedInterfaceWithResponsesKeepsTheDataBesideTheErrors() {
        GraphQLResponse<example.client.responses.ShelfQuery> shelf = responses.shelf("7", "timeout");

        assertEquals("Excession", shelf.data().first().title());
        assertNull(shelf.data().second());
        assertEquals("Timeout", shelf.errors().get(0).message());
        assertEquals(List.of(1, 2), Flux.from(responses.ticks(2)).map(GraphQLResponse::data).collectList().block(Duration.ofSeconds(10)));
    }

    @Test
    void aVariableWithADefaultIsNotSentWhenItIsNull() {
        assertEquals("{}", generated.recent(null));
        assertEquals("{\"limit\":3}", generated.recent(3));
    }

    // a generated interface takes no annotation of a binding
    @Test
    void aFilterOfTheServiceIdSeesTheGeneratedClient() {
        int before = filter.requests();

        generated.findBook("1");
        // the handshake of the WebSocket does not pass the filter
        Flux.from(generated.ticks(1)).blockLast(Duration.ofSeconds(10));

        assertEquals(before + 1, filter.requests());
    }

    @Test
    void errorsAreRead() {
        GraphQLClientException failed = assertThrows(GraphQLClientException.class, client::fail);
        assertEquals("Boom", failed.getErrors().get(0).message());

        GraphQLClientException notExecuted = assertThrows(GraphQLClientException.class, () -> client.book("bad"));
        assertEquals("The id is not valid", notExecuted.getErrors().get(0).message());
        GraphQLResponse<Book> response = client.bookResponse("bad");
        assertNull(response.data());
        assertEquals("The id is not valid", response.errors().get(0).message());
    }

    @Test
    void aSubscriptionRunsOverServerSentEvents() {
        assertEquals(List.of(1, 2, 3), sseClient.ticks(3).collectList().block(Duration.ofSeconds(10)));
    }

    @Test
    void aSubscriptionRunsOverAWebSocket() {
        assertEquals(List.of(1, 2, 3), client.ticks(3).collectList().block(Duration.ofSeconds(10)));
    }
}
