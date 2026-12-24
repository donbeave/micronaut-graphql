package io.micronaut.graphql.generator.client;

import io.micronaut.graphql.generator.Fixtures;
import io.micronaut.graphql.generator.GoldenFiles;
import io.micronaut.graphql.generator.model.NullabilityMode;
import io.micronaut.graphql.generator.model.SourceEmitter;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.RecordComponent;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The model has what a style with a class per fragment needs, which the default style does not have: the classes
 * that {@link FragmentClassesEmitter} writes read the responses of their operations.
 */
class FragmentClassesTest {

    private static final Path SOURCES = GoldenFiles.DIRECTORY.resolve("client");

    @TempDir
    Path dir;

    @BeforeEach
    void generate() throws Exception {
        Path services = dir.resolve("spi");
        Fixtures.write(services, "META-INF/services/" + SourceEmitter.class.getName(), FragmentClassesEmitter.class.getName() + "\n");
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        try (URLClassLoader loader = new URLClassLoader(new URL[] {services.toUri().toURL()}, previous)) {
            Thread.currentThread().setContextClassLoader(loader);
            ClientGenerator.generate(new ClientGeneratorConfig(
                List.of(SOURCES.resolve("schema.graphqls")), List.of(SOURCES.resolve("fragments.graphql")),
                dir.resolve("out"), "example.client", false, Map.of("Long", "long"), null, NullabilityMode.JSPECIFY, true,
                "fragment-classes", false, null));
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
        assertEquals(List.of(), Fixtures.compile(dir.resolve("out"), dir.resolve("classes")));
    }

    @Test
    void sources() {
        GoldenFiles.assertMatches("client/fragment-classes", dir.resolve("out"));
    }

    @Test
    void aFragmentInAFragmentHasItsOwnClass() throws Exception {
        // the author has the id of the operation and the name of the fragment, each in the class that selects it
        assertEquals("NestedFragmentQuery[book=Book[author=Author[id=2], "
                + "asBookParts=BookParts[title=Dune, author=Author[asAuthorParts=AuthorParts[name=Frank]]]]]",
            read("NestedFragmentQuery", Map.of("book", Map.of("title", "Dune", "author", Map.of("id", "2", "name", "Frank")))));
    }

    @Test
    void anObjectOfAUnionHasTheFragmentsOfItsType() throws Exception {
        assertEquals("UnionOfFragmentsQuery[search=["
                + "Search[__typename=Book, issue=null, asBookHit=BookHit[title=Dune, pages=412], asAuthorParts=null], "
                + "Search[__typename=Author, issue=null, asBookHit=null, asAuthorParts=AuthorParts[name=Frank]], "
                + "Search[__typename=Magazine, issue=7, asBookHit=null, asAuthorParts=null]]]",
            read("UnionOfFragmentsQuery", Map.of("search", List.of(
                Map.of("__typename", "Book", "title", "Dune", "pages", 412L),
                Map.of("__typename", "Author", "name", "Frank"),
                Map.of("__typename", "Magazine", "issue", 7)))));
    }

    /**
     * A field that is selected both under a condition and without one has one nullability in the operation: that of the
     * response, where one selection is enough. The class of the fragment has its own, as other operations spread it too.
     */
    @Test
    void aFieldSelectedWithAndWithoutAConditionIsThereWhateverTheCondition() throws Exception {
        // neither $a nor $b: the fragments still bring the pages and the id of the author
        assertEquals("ConditionsQuery[book=Book[id=1, pages=412, title=Dune, words=null, author=Author[name=null], "
                + "asAlwaysPages=AlwaysPages[pages=412], asSometimesTitle=SometimesTitle[title=Dune], asWords=null, "
                + "asAlwaysAuthor=AlwaysAuthor[author=Author[id=2]]]]",
            read("ConditionsQuery", Map.of("book", Map.of("id", "1", "pages", 412L, "title", "Dune", "author", Map.of("id", "2")))));
        // both
        assertEquals("ConditionsQuery[book=Book[id=1, pages=412, title=Dune, words=9, author=Author[name=Frank], "
                + "asAlwaysPages=AlwaysPages[pages=412], asSometimesTitle=SometimesTitle[title=Dune], asWords=Words[count=412, words=9], "
                + "asAlwaysAuthor=AlwaysAuthor[author=Author[id=2]]]]",
            read("ConditionsQuery", Map.of("book", Map.of("id", "1", "pages", 412L, "title", "Dune", "words", 9L, "count", 412L,
                "author", Map.of("id", "2", "name", "Frank")))));
        // a primitive: never null, although the operation selects the pages under @include
        assertEquals(long.class, component("ConditionsQuery$Book", "pages"));
    }

    @Test
    void aConditionalSpreadIsThereIfAnotherFragmentAlwaysSpreadsIt() throws Exception {
        assertEquals("NestedSpreadQuery[book=Book[asWords=Words[count=412, words=9], "
                + "asWordsAndTitle=WordsAndTitle[title=Dune, asWords=Words[count=412, words=9]]]]",
            read("NestedSpreadQuery", Map.of("book", Map.of("title", "Dune", "count", 412L, "words", 9L))));
        assertEquals(List.of(), nullableComponents("NestedSpreadQuery$Book"));
        assertEquals(List.of("asDetails"), nullableComponents("NullableFragmentQuery$Book"));
    }

    @Test
    void aFragmentOfNullableFieldsIsNullIfTheObjectHasNoneOfThem() throws Exception {
        assertEquals("NullableFragmentQuery[book=Book[id=1, asDetails=null]]",
            read("NullableFragmentQuery", Map.of("book", Map.of("id", "1"))));
        Map<String, Object> book = new HashMap<>(Map.of("id", "1"));
        book.put("words", null);
        book.put("kind", null);
        assertEquals("NullableFragmentQuery[book=Book[id=1, asDetails=Details[words=null, kind=null]]]",
            read("NullableFragmentQuery", Map.of("book", book)));
    }

    @Test
    void aFragmentCanHaveTheNameOfANestedType() throws Exception {
        assertEquals("SameNameQuery[book=Book[id=1, asBook=Book[title=Dune]]]",
            read("SameNameQuery", Map.of("book", Map.of("id", "1", "title", "Dune"))));
        assertEquals("example.client.Book", component("SameNameQuery$Book", "asBook").getName());
    }

    private List<String> nullableComponents(String type) throws Exception {
        try (URLClassLoader loader = loader()) {
            return Arrays.stream(loader.loadClass("example.client." + type).getRecordComponents())
                .filter(component -> component.getAnnotatedType().isAnnotationPresent(Nullable.class))
                .map(RecordComponent::getName).toList();
        }
    }

    private String read(String type, Map<String, Object> data) throws Exception {
        try (URLClassLoader loader = loader()) {
            return loader.loadClass("example.client." + type).getMethod("from", Map.class).invoke(null, data).toString();
        }
    }

    private Class<?> component(String type, String name) throws Exception {
        try (URLClassLoader loader = loader()) {
            return loader.loadClass("example.client." + type).getMethod(name).getReturnType();
        }
    }

    private URLClassLoader loader() throws Exception {
        return new URLClassLoader(new URL[] {dir.resolve("classes").toUri().toURL()}, getClass().getClassLoader());
    }
}
