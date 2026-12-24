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

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import io.micronaut.core.type.Argument;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Deserializer;
import io.micronaut.serde.annotation.Serdeable;
import io.micronaut.json.JsonMapper;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Which classes Micronaut Serialization reads from a {@code @JsonTypeInfo} type, which the
 * checks of the client processor rely on.
 */
@MicronautTest
class SubtypeResolutionTest {

    @Inject
    JsonMapper mapper;

    @Test
    void aNestedClassIsNamedWithItsOuterClass() throws Exception {
        assertInstanceOf(Nested.class, read(Named.class, "SubtypeResolutionTest$Nested"));
        assertThrows(Exception.class, () -> read(Named.class, "Nested"));
    }

    @Test
    void aSealedTypeNeedsNoList() throws Exception {
        assertEquals(new Permitted("1"), read(Sealed.class, "Book"));
    }

    @Test
    void permittedAndOtherImplementationsThatAListLeavesOut() throws Exception {
        assertEquals(new Unlisted("1"), read(Partly.class, "Book"));
        assertEquals(new OpenUnlisted("1"), read(Open.class, "Book"));
    }

    @Test
    void aListOfAConcreteSubtypeCounts() throws Exception {
        assertInstanceOf(Leaf.class, read(Base.class, "Leaf"));
    }

    @Test
    void aNamedDeserializer() throws Exception {
        assertEquals(new UsingImpl("own"), read(Using.class, null));
        assertEquals(new AsImpl("1"), read(As.class, null));
    }

    private <T> T read(Class<T> type, String typeName) throws Exception {
        String typeId = typeName == null ? "" : "\"__typename\":\"" + typeName + "\",";
        return mapper.readValue("{" + typeId + "\"id\":\"1\"}", type);
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @JsonSubTypes(@JsonSubTypes.Type(Nested.class))
    @Serdeable interface Named {
    }

    @Serdeable record Nested(String id) implements Named {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @Serdeable sealed interface Sealed permits Permitted {
    }

    @Serdeable @JsonTypeName("Book")
    record Permitted(String id) implements Sealed {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @JsonSubTypes(@JsonSubTypes.Type(value = Listed.class, name = "Film"))
    @Serdeable sealed interface Partly permits Listed, Unlisted {
    }

    @Serdeable record Listed(String id) implements Partly {
    }

    @Serdeable @JsonTypeName("Book")
    record Unlisted(String id) implements Partly {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @JsonSubTypes(@JsonSubTypes.Type(value = OpenListed.class, name = "Film"))
    @Serdeable interface Open {
    }

    @Serdeable record OpenListed(String id) implements Open {
    }

    @Serdeable @JsonTypeName("Book")
    record OpenUnlisted(String id) implements Open {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @JsonSubTypes(@JsonSubTypes.Type(value = Middle.class, name = "Middle"))
    @Serdeable static class Base {
        public String id;
    }

    @JsonSubTypes(@JsonSubTypes.Type(value = Leaf.class, name = "Leaf"))
    @Serdeable static class Middle extends Base {
    }

    @Serdeable static class Leaf extends Middle {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @Serdeable.Deserializable(using = Own.class)
    @Serdeable interface Using {
    }

    @Serdeable record UsingImpl(String id) implements Using {
    }

    @Singleton
    static class Own implements Deserializer<Using> {
        @Override
        public Using deserialize(Decoder decoder, DecoderContext context, Argument<? super Using> type) throws IOException {
            decoder.skipValue();
            return new UsingImpl("own");
        }
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @Serdeable.Deserializable(as = AsImpl.class)
    @Serdeable interface As {
    }

    @Serdeable record AsImpl(String id) implements As {
    }
}
