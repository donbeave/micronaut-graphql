package io.micronaut.graphql.generator.server;

import io.micronaut.graphql.generator.model.FieldModel;
import io.micronaut.graphql.generator.model.GeneratorModel;
import io.micronaut.graphql.generator.model.NullabilityMode;
import io.micronaut.graphql.generator.model.ServerModel;
import io.micronaut.graphql.generator.model.ServerModel.AbstractModel;
import io.micronaut.graphql.generator.model.ServerModel.ObjectModel;
import io.micronaut.graphql.generator.model.SourceFile;
import io.micronaut.graphql.generator.model.TypeRef;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceGenServerEmitterTest {

    private final SourceGenServerEmitter emitter = new SourceGenServerEmitter();

    @Test
    void writesASealedInterfaceAndTheRecordThatImplementsIt() {
        FieldModel id = new FieldModel("id", "id", new TypeRef.ClassRef("java.lang.String", false, false), null);
        Map<String, String> files = emitter.emit(model(new ServerModel(
                List.of(new ObjectModel("Book", "Book", null, List.of(id), List.of("example.Node"))),
                List.of(new AbstractModel("Node", "Node", null, false, List.of(id), List.of(), List.of("Book"))), List.of()))).stream()
            .collect(Collectors.toMap(SourceFile::fileName, SourceFile::content));

        assertEquals(3, files.size());
        assertTrue(files.get("Node.java").contains("public sealed interface Node permits Book {\n  String id();"), files.get("Node.java"));
        assertTrue(files.get("Book.java").contains("public record Book(\n    String id\n) implements Node {"), files.get("Book.java"));
        assertTrue(files.get("package-info.java").contains("@NullMarked"));
    }

    @Test
    void needsTheServerPartOfTheModel() {
        assertThrows(IllegalArgumentException.class, () -> emitter.emit(model(null)));
    }

    private static GeneratorModel model(ServerModel server) {
        return new GeneratorModel("example", false, NullabilityMode.JSPECIFY, List.of(), List.of(), null, server);
    }
}
