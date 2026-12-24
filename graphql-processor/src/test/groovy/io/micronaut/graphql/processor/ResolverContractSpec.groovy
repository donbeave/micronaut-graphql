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
package io.micronaut.graphql.processor

import io.micronaut.annotation.processing.test.AbstractTypeElementSpec
import io.micronaut.annotation.processing.test.JavaParser
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.GraphQLExecutor
import io.micronaut.graphql.GraphQLRequest
import spock.lang.TempDir

import javax.tools.JavaFileObject
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * A resolver contract: an interface or abstract class that carries the annotations of the resolver
 * methods, which the {@code @GraphQLApi} class that implements it does not repeat.
 */
class ResolverContractSpec extends AbstractTypeElementSpec {

    static final String HEAD = '''
        package test;
        import io.micronaut.core.annotation.Introspected;
        import io.micronaut.graphql.annotation.*;
        import org.jspecify.annotations.Nullable;
        import java.util.*;

        @Introspected record Book(String id, String title) {}
        '''

    static final String BOOKS = 'type Query { books(first: Int): [Book!]! }\ntype Book { id: ID! title: String! }\n'

    @TempDir
    Path tempDir

    void "a contract interface gives its implementation every resolver annotation"() {
        expect:
        execute('''
            type Query { books(first: Int): [Book!]!  book(id: ID!): Book  tenant: String! }
            type Mutation { addBook(title: String!): Book! }
            type Book { id: ID! title: String! shout(upper: Boolean): String! batched: String! }
            ''', '''
            interface ById<T> {
                @Query @Nullable T book(String id);
            }
            interface Contract extends ById<Book> {
                @Query List<Book> books(@Argument("first") @Nullable Integer limit);
                @Query String tenant(@ContextValue("tenant") @Nullable String value);
                @Mutation Book addBook(String title);
                @Field String shout(@Source Book book, @Nullable Boolean upper);
                @Field @Batched List<String> batched(@Source List<Book> books);
            }
            @GraphQLApi class Api implements Contract {
                public Book book(String id) { return new Book(id, "byId"); }
                public List<Book> books(@Nullable Integer limit) { return List.of(new Book("1", "limit=" + limit)); }
                public String tenant(@Nullable String value) { return "tenant=" + value; }
                public Book addBook(String title) { return new Book("2", title); }
                public String shout(Book book, @Nullable Boolean upper) { return book.title() + upper; }
                public List<String> batched(List<Book> books) { return books.stream().map(b -> "batched " + b.title()).toList(); }
            }
            ''', '{ books(first: 3) { shout(upper: true) batched } book(id: "7") { title } tenant }') == [
                books: [[shout: 'limit=3true', batched: 'batched limit=3']], book: [title: 'byId'], tenant: 'tenant=null']
    }

    void "an abstract class is a contract"() {
        expect:
        execute(BOOKS, '''
            abstract class Contract {
                @Query abstract List<Book> books(@Nullable Integer first);
            }
            @GraphQLApi class Api extends Contract {
                List<Book> books(@Nullable Integer first) { return List.of(new Book("1", "Dune")); }
            }
            ''', '{ books { title } }') == [books: [[title: 'Dune']]]
    }

    void "@GraphQLError of a contract applies to its implementation"() {
        expect:
        errors(BOOKS, '''
            interface Contract {
                @GraphQLError graphql.GraphQLError handle(IllegalStateException e);
            }
            @GraphQLApi class Api implements Contract {
                @Query public List<Book> books(@Nullable Integer first) { throw new IllegalStateException("boom"); }
                public graphql.GraphQLError handle(IllegalStateException e) {
                    return graphql.GraphqlErrorBuilder.newError().message("handled " + e.getMessage()).build();
                }
            }
            ''', '{ books { title } }') == ['handled boom']
    }

    void "@GraphQLId of a contract method and parameter applies to its implementation"() {
        expect:
        execute('', """
            interface Contract {
                @Query @GraphQLId String next(@GraphQLId String id);
            }
            @GraphQLApi class Api implements Contract {
                public String next(String id) { return id; }
            }
            """, '{ __type(name: "Query") { fields { type { name } args { type { name } } } } }') == [
                __type: [fields: [[type: [name: 'ID'], args: [[type: [name: 'ID']]]]]]]
    }

    void "@GraphQLFormatLocale of a contract applies to its implementation"() {
        expect:
        execute('type Query { double(amount: String!): String! }', """
            interface Contract {
                @Query("double") @GraphQLScalar("String") @io.micronaut.core.convert.format.Format("#,##0.00") @GraphQLFormatLocale("de-DE")
                java.math.BigDecimal twice(
                    @GraphQLScalar("String") @io.micronaut.core.convert.format.Format("#,##0.00") @GraphQLFormatLocale("de-DE")
                    java.math.BigDecimal amount);
            }
            @GraphQLApi class Api implements Contract {
                public java.math.BigDecimal twice(java.math.BigDecimal amount) { return amount.add(amount); }
            }
            """, '{ double(amount: "1.234,50") }') == [double: '2.469,00']
    }

    // @GraphQLScalar may also sit on a type, which @Inherited would pass to every subclass
    void "@GraphQLScalar of a contract method does not apply to its implementation"() {
        expect:
        execute('', """
            interface Contract {
                @Query @GraphQLScalar("String") int count();
            }
            @GraphQLApi class Api implements Contract {
                public int count() { return 7; }
            }
            """, '{ __type(name: "Query") { fields { type { ofType { name } } } } }') == [
                __type: [fields: [[type: [ofType: [name: 'Int']]]]]]
    }

    // the annotation is internal, for the input classes of MicroProfile GraphQL
    void "@GraphQLInputDefault of an interface does not apply to the input class that implements it"() {
        expect:
        execute('', """
            interface Sized {
                @GraphQLInputDefault("5") @Nullable Integer size();
            }
            @Introspected record Filter(@Nullable Integer size) implements Sized {}
            @GraphQLApi class Api {
                @Query public String search(Filter filter) { return "" + filter.size(); }
            }
            """, '{ __schema { types { inputFields { name defaultValue } } } }')
                .__schema.types*.inputFields.findAll().flatten() == [[name: 'size', defaultValue: null]]
    }

    void "an abstract @GraphQLApi class or interface binds nothing of its own"() {
        expect:
        execute(BOOKS, '''
            @GraphQLApi interface Contract {
                @Query List<Book> books(@Nullable Integer first);
            }
            @GraphQLApi class Api implements Contract {
                public List<Book> books(@Nullable Integer first) { return List.of(new Book("1", "Dune")); }
            }
            ''', '{ books { title } }') == [books: [[title: 'Dune']]]
    }

    void "a concrete @GraphQLApi class binds the methods of its abstract @GraphQLApi superclass once"() {
        expect:
        execute(BOOKS, '''
            @GraphQLApi abstract class Base {
                @Query public List<Book> books(@Nullable Integer first) { return List.of(new Book("1", "Dune")); }
            }
            @GraphQLApi class Api extends Base {}
            ''', '{ books { title } }') == [books: [[title: 'Dune']]]
    }

    private Map execute(String schema, String source, String query) {
        def result = run(schema, source, query)
        assert result.errors.empty
        return result.getData()
    }

    private List<String> errors(String schema, String source, String query) {
        return run(schema, source, query).errors*.message
    }

    private def run(String schema, String source, String query) {
        Path schemaDir = Files.createDirectories(tempDir.resolve("graphql"))
        if (schema) {
            Files.writeString(schemaDir.resolve("schema.graphqls"), schema)
        }
        Path classes = compile(schemaDir, HEAD + source)
        def loader = new URLClassLoader([classes.toUri().toURL()] as URL[], getClass().classLoader)
        ApplicationContext context = ApplicationContext.builder().classLoader(loader).start()
        try {
            return context.getBean(GraphQLExecutor)
                    .execute(GraphQLRequest.builder(query).build())
                    .toCompletableFuture()
                    .get(10, TimeUnit.SECONDS)
        } finally {
            context.close()
        }
    }

    private Path compile(Path schemaDir, String source) {
        Path output = Files.createDirectories(tempDir.resolve("classes"))
        String dir = schemaDir.toString()
        JavaParser parser = new JavaParser() {
            @Override
            protected Set<String> getCompilerOptions() {
                Set<String> options = new LinkedHashSet<>(super.getCompilerOptions())
                options << "-A${GraphQLApiVisitor.SCHEMA_DIR_OPTION}=${dir}".toString()
                options << "-Amicronaut.graphql.module=test"
                if (!schemaDir.toFile().list()) {
                    options << "-Amicronaut.graphql.schema.mode=code-first"
                }
                return options
            }
        }
        parser.withCloseable {
            for (JavaFileObject file : parser.generate('test.Api', source)) {
                String path = file.toUri().path.replaceFirst('^/[A-Z_]+/', '')
                InputStream content
                try {
                    content = file.openInputStream()
                } catch (FileNotFoundException ignored) {
                    // a file that was opened for writing but not written
                    continue
                }
                Path target = output.resolve(path)
                Files.createDirectories(target.parent)
                content.withCloseable { Files.copy(it, target) }
            }
        }
        return output
    }
}
