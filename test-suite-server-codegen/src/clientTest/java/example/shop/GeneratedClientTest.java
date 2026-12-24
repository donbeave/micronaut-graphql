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

import example.shop.client.AddBookMutation;
import example.shop.client.BookFilter;
import example.shop.client.BookPatch;
import example.shop.client.BookRef;
import example.shop.client.Genre;
import example.shop.client.NewBook;
import example.shop.client.ShopClient;
import example.shop.client.TotalsQuery;
import io.micronaut.graphql.InputValue;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The server and the client interface that are generated from one schema, in different packages, over HTTP.
 */
@MicronautTest
class GeneratedClientTest {

    @Inject
    ShopClient client;

    @Test
    void namesThatJavaDoesNotAccept() {
        var shelf = client.shelf(InputValue.of(new BookFilter(InputValue.omitted(), InputValue.of(Genre.default_))));

        assertEquals(1, shelf.size());
        assertEquals("Physics", shelf.getFirst().title());
        assertEquals(Genre.default_, shelf.getFirst().genre());

        TotalsQuery totals = client.totals();
        assertEquals("d", totals.default_());
    }

    @Test
    void valuesOfTheSchema() {
        var shelf = client.shelf(InputValue.omitted());

        assertEquals(URI.create("https://example.org/b1"), shelf.getFirst().homepage());
        assertEquals("first", shelf.getFirst().default_());
        assertEquals("Ursula", client.search("x").getLast().name());
        assertEquals("b1", client.findBook(new BookRef(null, "Earthsea")).id());
    }

    @Test
    void inputValuesOfBothSides() {
        // the server tells a value that is left out from a null
        assertEquals(200, client.updateBook("b1", new BookPatch(InputValue.of("t"), InputValue.omitted())).pages());
        assertNull(client.updateBook("b1", new BookPatch(InputValue.omitted(), InputValue.nullValue())).pages());

        // a variable that is left out takes the default of the schema
        AddBookMutation.AddBook added = client.addBook(
            new NewBook("A", InputValue.omitted(), InputValue.omitted(), "a1", InputValue.omitted()));
        assertEquals(Genre.FICTION, added.genre());
    }
}
