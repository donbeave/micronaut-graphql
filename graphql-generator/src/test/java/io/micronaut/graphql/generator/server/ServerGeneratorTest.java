package io.micronaut.graphql.generator.server;

import io.micronaut.graphql.generator.Fixtures;
import io.micronaut.graphql.generator.GoldenFiles;
import io.micronaut.graphql.generator.GraphQLSourceException;
import io.micronaut.graphql.generator.server.ServerGeneratorConfig.ResolverOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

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
            Map.of(), "", Set.of("Book.author", "Author.books"), Set.of(), Set.of("BookPatch.*"), Map.of(), "records", null));

        assertEquals(List.of(), result.warnings());
        GoldenFiles.assertMatches("server/shop", dir.resolve("out"));
        assertCompiles();
    }

    @Test
    void namesAndRenamedRootTypes() {
        ServerGenerator.Result result = ServerGenerator.generate(new ServerGeneratorConfig(
            List.of(SOURCES.resolve("names.graphqls")), dir.resolve("out"), "example.names",
            Map.of("Money", "java.math.BigDecimal", "Price.display", "java.lang.String"),
            Map.of(), "", Set.of(), Set.of("resolved"), Set.of("Defaults.price", "Defaults.names"), Map.of(), "records", null));

        assertEquals(List.of(
            "The Java type of the interface Ranked lacks the field rank, which the Java type of AlwaysRanked.rank cannot implement",
            "The Java type of the interface Sized lacks the field size, which the Java type of record.size cannot implement"),
            result.warnings());
        GoldenFiles.assertMatches("server/names", dir.resolve("out"));
        assertCompiles();
    }

    @Test
    void ownClassesAndSuffix() {
        // a class of the application implements the interface of the schema, as does the generated record of Author
        Path own = dir.resolve("out/example/own");
        Fixtures.write(own, "Node.java", "package example.own;\npublic interface Node { }\n");
        Fixtures.write(own, "Types.java", "package example.own;\npublic final class Types {\n    private Types() { }\n"
            + "    public static class Book implements Node { }\n    public enum Genre { A }\n}\n");
        generateMapped(Map.of("Node", "example.own.Node", "Book", "example.own.Types.Book", "Genre", "example.own.Types.Genre",
            "Hit", "java.lang.Object"), "Dto");

        assertEquals(Set.of("AuthorDto.java", "NewBookDto.java", "ShelfDto.java", "ThingDto.java", "package-info.java"), modelFiles());
        String author = Fixtures.read(dir.resolve("out/example/model/AuthorDto.java"));
        assertTrue(author.contains("@GraphQLName(\"Author\")"), author);
        assertTrue(author.contains(") implements Node, ThingDto {"), author);
        assertTrue(author.contains("List<Types.Book> books"), author);
        String input = Fixtures.read(dir.resolve("out/example/model/NewBookDto.java"));
        assertTrue(input.contains("Types.Genre genre"), input);
        String resolver = Fixtures.read(dir.resolve("out/example/resolver/BookResolver.java"));
        assertTrue(resolver.contains("String title(@Source Types.Book source, @Argument(\"short\") @Nullable Boolean short_)"), resolver);
        assertCompiles();
    }

    @Test
    void ownClassOfASealedInterface() {
        GraphQLSourceException e = assertThrows(GraphQLSourceException.class, () ->
            generateMapped(Map.of("Book", "example.own.Book", "Nope", "example.own.Nope", "Query", "example.own.Query"), ""));

        assertEquals(List.of(
            "schema.graphqls:5:1: The generated interface of Hit is sealed, so example.own.Book, the class of Book, cannot implement it."
                + " Add a --type-mapping of Hit as well",
            "schema.graphqls:2:1: The generated interface of Node is sealed, so example.own.Book, the class of Book, cannot implement it."
                + " Add a --type-mapping of Node as well",
            "--type-mapping Nope matches no type of the schema that has a Java type. A root type has one only if a field"
                + " or a union uses it, and that of a scalar needs --scalar",
            "--type-mapping Query matches no type of the schema that has a Java type. A root type has one only if a field"
                + " or a union uses it, and that of a scalar needs --scalar"),
            e.getProblems().stream().map(Object::toString).toList());
    }

    @Test
    void interfaceThatOnlyExtendsAnOwnOne() {
        Fixtures.write(dir.resolve("out/example/own"), "Node.java", "package example.own;\npublic interface Node { }\n");
        Path schema = Fixtures.write(dir, "schema.graphqls", """
            type Query { node: Node }
            interface Node { id: ID! }
            interface Titled implements Node { id: ID! title: String }
            """);
        ServerGenerator.generate(new ServerGeneratorConfig(List.of(schema), dir.resolve("out"), "example", Map.of(),
            Map.of("Node", "example.own.Node"), "", Set.of(), Set.of(), Set.of(), Map.of(), "records", dir));

        String titled = Fixtures.read(dir.resolve("out/example/model/Titled.java"));
        assertTrue(titled.contains("public interface Titled extends Node {"), titled);
        assertCompiles();
    }

    @Test
    void ownClassOfARootType() {
        Fixtures.write(dir.resolve("out/example/own"), "Root.java", "package example.own;\npublic record Root() { }\n");
        Path schema = Fixtures.write(dir, "schema.graphqls", "type Query { all: All } type All { query: Query! count: Int! }");
        ServerGenerator.generate(new ServerGeneratorConfig(List.of(schema), dir.resolve("out"), "example", Map.of("Int", "Integer"),
            Map.of("Query", "example.own.Root"), "", Set.of(), Set.of(), Set.of(), Map.of(), "records", dir));

        String all = Fixtures.read(dir.resolve("out/example/model/All.java"));
        assertTrue(all.contains("Root query,\n    Integer count"), all);
        assertCompiles();
    }

    @Test
    void scalarsOfDescriptorsOnTheClasspath() throws Exception {
        Fixtures.write(dir, "cp/META-INF/micronaut/graphql/scalars.properties", "java.net.URI=Url\n");
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.resolve("cp").toUri().toURL()}, previous)) {
            thread.setContextClassLoader(loader);
            generate("type Query { a: A } type A { url: Url! } scalar Url", Map.of(), Set.of(), Set.of(), Set.of());
        } finally {
            thread.setContextClassLoader(previous);
        }

        String type = Fixtures.read(dir.resolve("out/example/model/A.java"));
        assertTrue(type.contains("import java.net.URI;"), type);
        assertCompiles();
    }

    @Test
    void signatures() {
        ServerGenerator.generate(signatures(SOURCES.resolve("signatures.graphqls"), Map.of(
            ResolverOption.ASYNC, Map.of("*", true, "Query.one", false, "Book.*", false, "Book.tags", true),
            ResolverOption.PARTIAL_ERRORS, Map.of("Book.*", true, "Query.all", true),
            ResolverOption.BATCHED, Map.of("Book.*", true, "Book.chapter", false),
            ResolverOption.ENVIRONMENT, Map.of("Query.*", true, "Query.all", false, "Book.chapter", true, "Subscription.added", true),
            ResolverOption.HAND_WRITTEN, Map.of("Query.own", true, "Book.own", true))));

        GoldenFiles.assertMatches("server/signatures", dir.resolve("out"));
        assertCompiles();
    }

    @Test
    void resolverOptionsThatMatchNothingOrCannotBeCombined() {
        Path schema = Fixtures.write(dir, "schema.graphqls", """
            type Query { a: A }
            type A { b(last: Int): Int c: Int d: Int kept: Int }
            type Subscription { s: Int }
            type E { f: Int }
            interface Node { id: ID }
            """);
        GraphQLSourceException e = assertThrows(GraphQLSourceException.class, () -> ServerGenerator.generate(signatures(schema, Map.of(
            ResolverOption.ASYNC, Map.of("Subscription.s", true, "A.nope", false),
            ResolverOption.BATCHED, Map.of("A.*", true, "A.c", true, "Query.a", false, "E.f", true),
            ResolverOption.PARTIAL_ERRORS, Map.of("Subscription.s", true),
            ResolverOption.ENVIRONMENT, Map.of("A.c", true, "A.d", true, "Node.id", true, "Node.*", true),
            ResolverOption.HAND_WRITTEN, Map.of("A.d", true)))));

        assertEquals(List.of(
            "schema.graphqls:2:10: --batched applies to A.b, which has arguments, and a @Batched method takes none. Add --batched A.b=false",
            "schema.graphqls:2:28: --batched and --environment both apply to A.c, and a @Batched method takes no DataFetchingEnvironment."
                + " Add --batched A.c=false or --environment A.c=false",
            "schema.graphqls:4:10: --batched applies to E.f, and the record of E has no component, so all its objects are equal,"
                + " and a data loader tells them apart by equals. Add --batched E.f=false",
            "--async A.nope matches no field with a generated resolver method, other than of a subscription, which returns a publisher",
            "--async Subscription.s matches no field with a generated resolver method, other than of a subscription, which returns a publisher",
            "--partial-errors Subscription.s matches no field with a generated resolver method, other than of a subscription",
            "--batched Query.a matches no field of an object type with a generated resolver method",
            "--environment A.d matches no field with a generated resolver method",
            "--environment Node.* matches no field with a generated resolver method. Patterns name object types, not interfaces",
            "--environment Node.id matches no field with a generated resolver method. Patterns name object types, not interfaces"),
            e.getProblems().stream().map(Object::toString).toList());
    }

    @Test
    void aScalarMappingOfAnArgumentOfAHandWrittenFieldMatchesNothing() {
        Path schema = Fixtures.write(dir, "schema.graphqls", "type Query { a(id: ID): Int b: Int }\n");

        GraphQLSourceException e = assertThrows(GraphQLSourceException.class, () -> ServerGenerator.generate(
            new ServerGeneratorConfig(List.of(schema), dir.resolve("out"), "example", Map.of("Query.a.id", "java.util.UUID"),
                Map.of(), "", Set.of(), Set.of(), Set.of(), Map.of(ResolverOption.HAND_WRITTEN, Map.of("Query.a", true)),
                "records", dir)));

        assertTrue(e.getMessage().contains("--scalar Query.a.id matches no scalar of the schema"), e.getMessage());
    }

    @Test
    void contradictingResolverOptions() {
        Map<ResolverOption, List<String>> values = Map.of(ResolverOption.ASYNC, List.of("*", "*=false"));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> ServerGeneratorConfig.parseResolverOptions(values));

        assertEquals("Contradicting values of --async for *", e.getMessage());
    }

    private ServerGeneratorConfig signatures(Path schema, Map<ResolverOption, Map<String, Boolean>> options) {
        return new ServerGeneratorConfig(List.of(schema), dir.resolve("out"), "example", Map.of(), Map.of(), "",
            Set.of(), Set.of(), Set.of(), options, "records", dir);
    }

    private void generateMapped(Map<String, String> typeMappings, String suffix) {
        Path schema = Fixtures.write(dir, "schema.graphqls", """
            type Query { node: Node hit: Hit thing: Thing add(book: NewBook!): Book }
            interface Node { id: ID! }
            type Book implements Node { id: ID! genre: Genre! title(short: Boolean): String! }
            type Author implements Node { id: ID! books: [Book!]! }
            union Hit = Book | Author
            union Thing = Author | Shelf
            type Shelf { hit: Hit! node: Node }
            input NewBook { genre: Genre! }
            enum Genre { A }
            """);
        ServerGenerator.generate(new ServerGeneratorConfig(List.of(schema), dir.resolve("out"), "example", Map.of(), typeMappings,
            suffix, Set.of(), Set.of(), Set.of(), Map.of(), "records", dir));
    }

    private Set<String> modelFiles() {
        try (Stream<Path> files = Files.list(dir.resolve("out/example/model"))) {
            return files.map(file -> file.getFileName().toString()).collect(Collectors.toSet());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void unknownScalar() {
        assertProblems("""
            type Query { a: A }
            type A { price: Money! old: Money }
            scalar Money
            """, Map.of(), Set.of(), Set.of(), Set.of(),
            "schema.graphqls:2:10: The scalar Money of A.price has no Java type. Set one with --scalar Money=<class>");
    }

    @Test
    void recordsThatNeedEachOther() {
        String schema = """
            type Query { shelf: Shelf }
            type Shelf { first: Book! }
            type Book { id: ID! author: Author! }
            type Author { best: Work! }
            union Work = Book | Essay
            type Essay { author: Author! }
            type Tree { parent: Tree! }
            """;
        assertProblems(schema, Map.of(), Set.of(), Set.of(), Set.of(),
            "schema.graphqls:4:15: No record of Author can be created, as its non-null fields need another one: Author.best -> Book.author"
                + " -> Author. Name one of these fields with --resolver-field, or make it nullable",
            "schema.graphqls:7:13: No record of Tree can be created, as its non-null fields need another one: Tree.parent -> Tree."
                + " Name one of these fields with --resolver-field, or make it nullable");

        generate(schema, Map.of(), Set.of("Author.best", "Tree.parent"), Set.of(), Set.of());
        assertCompiles();
    }

    @Test
    void recordsThatCanEndACycle() {
        generate("""
            type Query { book: Book }
            type Book { author: Author! similar: [Book!]! next: Book }
            type Author { best: Work! }
            union Work = Book | Essay
            type Essay { title: String! }
            """, Map.of(), Set.of(), Set.of(), Set.of());

        assertCompiles();
    }

    @Test
    void optionsThatMatchNothing() {
        assertProblems("""
            type Query { a: A }
            type A { b(input: In): Int a: A c: Int! }
            input In { required: Int! }
            """, Map.of("A.a", "int", "Url", "java.net.URI", "A.c", "int"), Set.of("A.b", "A.d", "Query.a", "In.*"), Set.of("nope", "deprecated"), Set.of("In.required", "A.*"),
            "--resolver-field A.d matches no field of an object type",
            "--resolver-field In.* matches no field of an object type",
            "--resolver-field Query.a matches no field of an object type",
            "--input-value-field A.* matches no nullable field of an input object",
            "--input-value-field In.required matches no nullable field of an input object",
            "--resolver-directive deprecated matches no field of an object type",
            "--resolver-directive nope matches no field of an object type",
            "--scalar A.a matches no scalar of the schema, and no field or argument of the generated sources whose type is a scalar",
            "--scalar Url matches no scalar of the schema, and no field or argument of the generated sources whose type is a scalar");
    }

    @Test
    void tooManyFields() {
        String fields = IntStream.range(0, 128).mapToObj(i -> "f" + i + ": Float!").collect(Collectors.joining(" "));
        assertProblems("type Query { a: A }\ntype A { " + fields + " }", Map.of(), Set.of(), Set.of(), Set.of(),
            "schema.graphqls:2:1: The record of A would need 256 constructor parameter slots, more than the 254 the JVM allows"
                + " (two for a long or a double). Name some of its fields with --resolver-field");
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
        assertInvalid("Invalid Java type of --scalar Url: URI. Expected a primitive, or the qualified name of a class without type arguments",
            Map.of("Url", "URI"), Set.of());
        assertInvalid("Invalid Java type of --scalar Json: java.util.Map<String, Object>. Expected a primitive, or the qualified name of"
            + " a class without type arguments", Map.of("Json", "java.util.Map<String, Object>"), Set.of());
        assertInvalid("Invalid --resolver-field, expected <Type>.<field> or <Type>.*: Book", Map.of(), Set.of("Book"));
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

    @Test
    void resolverInterfacesOfOneName() {
        assertProblems("""
            type Query { book: Book }
            type Book { id(short: Boolean): ID }
            type BookQuery { id(short: Boolean): ID }
            """, Map.of(), Set.of(), Set.of(), Set.of(),
            "The resolver interfaces of the type BookQuery and Query.book would both have the name BookQueryResolver."
                + " Rename one of them in the schema");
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
            dir.resolve("out"), "example", scalars, Map.of(), "", resolverFields, resolverDirectives, inputValueFields, Map.of(), "records", dir));
    }

    private void assertCompiles() {
        assertEquals(List.of(), Fixtures.compile(dir.resolve("out"), dir.resolve("classes")));
    }
}
