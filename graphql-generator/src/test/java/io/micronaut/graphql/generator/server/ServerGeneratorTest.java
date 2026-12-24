package io.micronaut.graphql.generator.server;

import io.micronaut.graphql.generator.Fixtures;
import io.micronaut.graphql.generator.GoldenFiles;
import io.micronaut.graphql.generator.GraphQLSourceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerGeneratorTest {

    private static final Path SOURCES = GoldenFiles.DIRECTORY.resolve("server");

    @TempDir
    Path dir;

    @Test
    void shop() {
        ServerGenerator.Result result = ServerGenerator.generate(new ServerGeneratorConfig(
            List.of(SOURCES.resolve("shop.graphqls")), dir.resolve("out"), "example.shop.gql", Map.of("Url", "java.net.URI"),
            Set.of("Book.author", "Author.books"), Set.of(), Set.of("BookPatch.*"), null));

        assertEquals(List.of(), result.warnings());
        GoldenFiles.assertMatches("server/shop", dir.resolve("out"));
        assertCompiles();
    }

    @Test
    void namesAndRenamedRootTypes() {
        ServerGenerator.Result result = ServerGenerator.generate(new ServerGeneratorConfig(
            List.of(SOURCES.resolve("names.graphqls")), dir.resolve("out"), "example.names",
            Map.of("Money", "java.math.BigDecimal", "Price.display", "java.lang.String"),
            Set.of(), Set.of("resolved"), Set.of("Defaults.price", "Defaults.names"), null));

        assertEquals(List.of(
            "The Java type of the interface Ranked lacks the field rank, which the Java type of AlwaysRanked.rank cannot implement",
            "The Java type of the interface Sized lacks the field size, which the Java type of record.size cannot implement"),
            result.warnings());
        GoldenFiles.assertMatches("server/names", dir.resolve("out"));
        assertCompiles();
    }

    @Test
    void unknownScalar() {
        assertProblems("""
            type Query { a: A }
            type A { price: Money! old: Money }
            scalar Money
            """, Map.of(), Set.of(), Set.of(), Set.of(),
            "schema.graphqls:2:10: The scalar Money of A.price has no Java type. Configure one for Money in the scalars");
    }

    @Test
    void optionsThatMatchNothing() {
        assertProblems("""
            type Query { a: A }
            type A { b(input: In): Int }
            input In { required: Int! }
            """, Map.of(), Set.of("A.b", "A.c", "Query.a", "In.*"), Set.of("nope"), Set.of("In.required", "A.*"),
            "The resolver field A.c matches no field of an object type",
            "The resolver field In.* matches no field of an object type",
            "The resolver field Query.a matches no field of an object type",
            "The InputValue field A.* matches no nullable field of an input object",
            "The InputValue field In.required matches no nullable field of an input object",
            "The schema does not define the directive @nope of resolver fields");
    }

    @Test
    void tooManyFields() {
        String fields = IntStream.range(0, 128).mapToObj(i -> "f" + i + ": Float!").collect(Collectors.joining(" "));
        assertProblems("type Query { a: A }\ntype A { " + fields + " }", Map.of(), Set.of(), Set.of(), Set.of(),
            "schema.graphqls:2:1: The record of A would need 256 constructor parameter slots, more than the 254 the JVM allows"
                + " (two for a long or a double). Name some of its fields in the resolver fields");
    }

    @Test
    void namesThatDifferOnlyInCase() {
        GraphQLSourceException e = assertThrows(GraphQLSourceException.class, () -> generate("""
            type Query { a: Book b: BOOK }
            type Book { id: ID }
            type BOOK { id: ID }
            """, Map.of(), Set.of(), Set.of(), Set.of()));

        assertTrue(e.getMessage().contains("The generated types BOOK and Book differ only in case"), e.getMessage());
    }

    @Test
    void invalidOptions() {
        assertInvalid("Invalid Java type of the scalar Url: URI. Expected a primitive, or the qualified name of a class without type arguments",
            Map.of("Url", "URI"), Set.of());
        assertInvalid("Invalid Java type of the scalar Json: java.util.Map<String, Object>. Expected a primitive, or the qualified name of"
            + " a class without type arguments", Map.of("Json", "java.util.Map<String, Object>"), Set.of());
        assertInvalid("Invalid resolver field, expected <Type>.<field> or <Type>.*: Book", Map.of(), Set.of("Book"));
    }

    @Test
    void deletesTheFilesOfRemovedTypesAndKeepsOthers() {
        generate("type Query { a: A } type A { id: ID }", Map.of(), Set.of(), Set.of(), Set.of());
        Path model = dir.resolve("out/example/model");
        Path own = Fixtures.write(model, "Own.java", "package example.model;\n");
        assertTrue(Files.exists(model.resolve("A.java")));

        generate("type Query { b: B } type B { id: ID }", Map.of(), Set.of(), Set.of(), Set.of());

        assertTrue(Files.notExists(model.resolve("A.java")));
        assertTrue(Files.exists(model.resolve("B.java")));
        assertTrue(Files.exists(own));
    }

    private void assertInvalid(String message, Map<String, String> scalars, Set<String> resolverFields) {
        assertEquals(message, assertThrows(IllegalArgumentException.class, () ->
            generate("type Query { a: Int }", scalars, resolverFields, Set.of(), Set.of())).getMessage());
    }

    private void assertProblems(String schema, Map<String, String> scalars, Set<String> resolverFields,
                                Set<String> resolverDirectives, Set<String> inputValueFields, String... problems) {
        GraphQLSourceException e = assertThrows(GraphQLSourceException.class,
            () -> generate(schema, scalars, resolverFields, resolverDirectives, inputValueFields));
        assertEquals(List.of(problems), e.getProblems().stream().map(Object::toString).toList());
        assertTrue(Files.notExists(dir.resolve("out")));
    }

    private void generate(String schema, Map<String, String> scalars, Set<String> resolverFields,
                          Set<String> resolverDirectives, Set<String> inputValueFields) {
        ServerGenerator.generate(new ServerGeneratorConfig(List.of(Fixtures.write(dir, "schema.graphqls", schema)),
            dir.resolve("out"), "example", scalars, resolverFields, resolverDirectives, inputValueFields, dir));
    }

    private void assertCompiles() {
        assertEquals(List.of(), Fixtures.compile(dir.resolve("out"), dir.resolve("classes")));
    }
}
