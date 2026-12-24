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
package example.micronaut;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;
import io.micronaut.json.JsonMapper;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledInNativeImage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Which classes Jackson Databind reads from a {@code @JsonTypeInfo} type, which the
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
    void aSimpleNameLeavesTheOuterClassOut() throws Exception {
        assertInstanceOf(Simple.class, read(BySimpleName.class, "Simple"));
    }

    // Jackson Databind does not find permitted subclasses in a native image without reflection metadata
    @Test
    @DisabledInNativeImage
    void aSealedTypeNeedsNoList() throws Exception {
        assertEquals(new Permitted("1"), read(Sealed.class, "Book"));
    }

    @Test
    void permittedAndOtherImplementationsThatAListLeavesOut() throws Exception {
        assertThrows(Exception.class, () -> read(Partly.class, "Book"));
        assertThrows(Exception.class, () -> read(Open.class, "Book"));
    }

    @Test
    void aListOfAConcreteSubtypeCounts() throws Exception {
        assertInstanceOf(Leaf.class, read(Base.class, "Leaf"));
    }

    @Test
    void aNamedDeserializer() throws Exception {
        // a type id is still needed: the deserializer is only used if it reads none itself
        assertThrows(Exception.class, () -> read(Using.class, null));
        assertThrows(Exception.class, () -> read(As.class, null));
    }

    private <T> T read(Class<T> type, String typeName) throws Exception {
        String typeId = typeName == null ? "" : "\"__typename\":\"" + typeName + "\",";
        return mapper.readValue("{" + typeId + "\"id\":\"1\"}", type);
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @JsonSubTypes(@JsonSubTypes.Type(Nested.class))
    interface Named {
    }

    record Nested(String id) implements Named {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.SIMPLE_NAME, property = "__typename")
    @JsonSubTypes(@JsonSubTypes.Type(Simple.class))
    interface BySimpleName {
    }

    record Simple(String id) implements BySimpleName {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    sealed interface Sealed permits Permitted {
    }

    @JsonTypeName("Book")
    record Permitted(String id) implements Sealed {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @JsonSubTypes(@JsonSubTypes.Type(value = Listed.class, name = "Film"))
    sealed interface Partly permits Listed, Unlisted {
    }

    record Listed(String id) implements Partly {
    }

    @JsonTypeName("Book")
    record Unlisted(String id) implements Partly {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @JsonSubTypes(@JsonSubTypes.Type(value = OpenListed.class, name = "Film"))
    interface Open {
    }

    record OpenListed(String id) implements Open {
    }

    @JsonTypeName("Book")
    record OpenUnlisted(String id) implements Open {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @JsonSubTypes(@JsonSubTypes.Type(value = Middle.class, name = "Middle"))
    static class Base {
        public String id;
    }

    @JsonSubTypes(@JsonSubTypes.Type(value = Leaf.class, name = "Leaf"))
    static class Middle extends Base {
    }

    static class Leaf extends Middle {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @JsonDeserialize(using = Own.class)
    interface Using {
    }

    record UsingImpl(String id) implements Using {
    }

    static class Own extends ValueDeserializer<Using> {
        @Override
        public Using deserialize(JsonParser parser, DeserializationContext context) {
            parser.skipChildren();
            return new UsingImpl("own");
        }
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @JsonDeserialize(as = AsImpl.class)
    interface As {
    }

    record AsImpl(String id) implements As {
    }
}
