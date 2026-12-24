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
import io.micronaut.inject.BeanDefinition
import spock.lang.TempDir
import spock.lang.Unroll

import javax.tools.Diagnostic
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

class ClientPolymorphismSpec extends AbstractTypeElementSpec {

    static final String SCHEMA = '''
        type Query { node: Node thing: Thing things: [Thing!]! book: Book find(q: String): Node shelf: Shelf }
        type Shelf { item: Node }
        interface Node { id: ID! }
        type Book implements Node { id: ID! title: String related: [Thing!] }
        type Film implements Node { id: ID! minutes: Int }
        union Thing = Book | Film
        '''

    static final String INFO = '@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename") '

    static final String NAMED = INFO + '''
        @JsonSubTypes({@JsonSubTypes.Type(value = B.class, name = "Book"), @JsonSubTypes.Type(value = F.class, name = "Film")})
        @Serdeable sealed interface Named permits B, F {}
        @Serdeable record B(String id, @Nullable String title) implements Named {}
        @Serdeable record F(String id, @Nullable Integer minutes) implements Named {}
        '''

    static final String SEALED = INFO + '''
        @Serdeable sealed interface Named permits SB, SF {}
        @Serdeable @JsonTypeName("Book") record SB(String id) implements Named {}
        @Serdeable @JsonTypeName("Film") record SF(String id) implements Named {}
        '''

    static final String PARTIAL = '''
        @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename", defaultImpl = Other.class)
        @JsonSubTypes(@JsonSubTypes.Type(value = DB.class, name = "Book"))
        @Serdeable interface Named {}
        @Serdeable record DB(String id) implements Named {}
        @Serdeable record Other(String id) implements Named {}
        '''

    static final String NESTED = INFO + '''
        @Serdeable sealed interface Named permits SB, SF {}
        @Serdeable @JsonTypeName("Book") record SB(String id, java.util.@Nullable List<Named> related) implements Named {}
        @Serdeable @JsonTypeName("Film") record SF(String id) implements Named {}
        '''

    static final String PREPARED = "io.micronaut.graphql.client.interceptor.PreparedOperation"

    @TempDir
    Path clientDir

    JavaParser lastParser

    boolean serde = true

    void setup() {
        Files.writeString(clientDir.resolve("schema.graphqls"), SCHEMA)
    }

    @Unroll
    void "a result that can be read compiles without a warning: #description"() {
        when:
        build(types, method)

        then:
        warnings() == []

        where:
        description                        | types   | method
        "listed subtypes"                  | NAMED   | '@GraphQLOperation("{ node { __typename id ... on Book { title } ... on Film { minutes } } }") @Nullable Named named();'
        "permitted subtypes"               | SEALED  | '@GraphQLOperation("{ node { __typename id } }") @Nullable Named named();'
        "a list of a union"                | NAMED   | '@GraphQLOperation("{ things { __typename ... on Book { id title } ... on Film { id minutes } } }") java.util.List<Named> things();'
        "__typename from each fragment"    | SEALED  | '@GraphQLOperation("{ thing { ... on Book { __typename id } ... on Film { __typename id } } }") @Nullable Named thing();'
        "a named fragment"                 | SEALED  | '@GraphQLOperation("{ node { ...N } } fragment N on Node { __typename id }") @Nullable Named named();'
        "an object type with its subtype"  | SEALED  | '@GraphQLOperation("{ book { __typename id } }") @Nullable Named book();'
        "a deduced subtype"                | '@JsonTypeInfo(use = JsonTypeInfo.Id.DEDUCTION) @Serdeable sealed interface Named permits X {} @Serdeable record X(String id) implements Named {}' | '@GraphQLOperation("{ node { id } }") @Nullable Named named();'
    }

    @Unroll
    void "a property that reads the subtype and is not selected fails the build: #description"() {
        when:
        build(types, method)

        then:
        def e = thrown(RuntimeException)
        e.message.contains(message)
        e.message.contains("reads the class of a value from the property __typename, which the operation of PolyClient.named does not always select for " + types_missing)

        where:
        description | types | method | message | types_missing
        "skipped" | SEALED | '@GraphQLOperation("query ($a: Boolean!) { node { __typename @include(if: $a) id } }") @Nullable Named named(boolean a);' | "The field Query.node" | "Book, Film"
        "a field written in a fragment" | SEALED + '@Serdeable record Shelf(@Nullable Named item) {}' | '@GraphQLOperation("{ shelf { ...S } } fragment S on Shelf { item { id } }") @Nullable Shelf named();' | "The field Shelf.item" | "Book, Film"
    }

    @Unroll
    void "__typename is added where the result cannot be read without it: #description"() {
        when:
        def operation = compile(types, returnType, document)

        then:
        operation.stringValue(PREPARED, "document").get() == sent
        operation.stringValue(PREPARED, "sha256").get() == sha256(sent)

        where:
        description << [
            "listed subtypes", "no spaces", "a list of a union", "a type that lacks it", "beside a spread fragment",
            "comments, tabs and CRLF", "CR line ends", "characters outside the basic plane", "a block string of several lines",
            "nested in a list of a subtype", "nested in a concrete class", "only the chosen operation"
        ]
        types << [
            NAMED, SEALED, SEALED, SEALED, SEALED,
            SEALED, SEALED, SEALED, SEALED,
            NESTED, SEALED + '@Serdeable record Shelf(@Nullable Named item) {}', SEALED
        ]
        returnType << [
            "Named", "Named", "java.util.List<Named>", "Named", "Named",
            "Named", "Named", "Named", "Named",
            "java.util.List<Named>", "Shelf", "Named"
        ]
        document << [
            "{ node { id ... on Book { title } ... on Film { minutes } } }",
            "{node{id}}",
            "{ things { ... on Book { id } ... on Film { id } } }",
            "{ thing { ... on Book { __typename id } ... on Film { id } } }",
            "{ node { ...N } }\nfragment N on Node { id }\n",
            "# the node {\r\nquery {\r\n\tnode # {\r\n\t{\r\n\t\tid # keep\r\n\t}\r\n}\r\n",
            "query {\r  node {\r    id\r  }\r}\r",
            '{ find(q: "\uD83D\uDE00\uD83D\uDE00") { id } }',
            '{ find(q: """\n\uD83D\uDE00\n""") { id } }',
            "{ things { ... on Book { id related { ... on Book { id } ... on Film { id } } } ... on Film { id } } }",
            "{ shelf { item { id } } }",
            "query A { node { id } }\nquery B { node { id } }"
        ]
        sent << [
            "{ node { __typename id ... on Book { title } ... on Film { minutes } } }",
            "{node{__typename id}}",
            "{ things { __typename ... on Book { id } ... on Film { id } } }",
            "{ thing { __typename ... on Book { __typename id } ... on Film { id } } }",
            "{ node { __typename ...N } }\nfragment N on Node { id }\n",
            "# the node {\r\nquery {\r\n\tnode # {\r\n\t{ __typename\r\n\t\tid # keep\r\n\t}\r\n}\r\n",
            "query {\r  node { __typename\r    id\r  }\r}\r",
            '{ find(q: "\uD83D\uDE00\uD83D\uDE00") { __typename id } }',
            '{ find(q: """\n\uD83D\uDE00\n""") { __typename id } }',
            "{ things { __typename ... on Book { id related { __typename ... on Book { id } ... on Film { id } } } ... on Film { id } } }",
            "{ shelf { item { __typename id } } }",
            "query A { node { __typename id } }\nquery B { node { id } }"
        ]
    }

    @Unroll
    void "a document that needs nothing is sent byte for byte as written: #description"() {
        when:
        def operation = compile(types, "Named", document)

        then:
        operation.stringValue(PREPARED, "document").get() == document
        operation.stringValue(PREPARED, "sha256").get() == sha256(document)

        where:
        description           | types   | document
        "already selected"    | SEALED  | "# c\r\n{  node{ __typename,id }  }\n\n"
        "from a fragment"     | SEALED  | "{ node { ...N } } fragment N on Node { __typename id }"
        "a defaultImpl"       | PARTIAL | "{ node { id } }"
        "a deduced subtype"   | '@JsonTypeInfo(use = JsonTypeInfo.Id.DEDUCTION) @Serdeable sealed interface Named permits X {} @Serdeable record X(String id) implements Named {}' | "{ node { id } }"
        "a concrete class"    | '@Serdeable record Named(String id) {}' | "{ node { id } }"
    }

    @Unroll
    void "another field cannot take the alias __typename: #document"() {
        when:
        compile(SEALED, "Named", document)

        then:
        def e = thrown(RuntimeException)
        e.message.contains("The operation of PolyClient.named gives the field id the alias __typename, which is the name of the type of an object in a response. Use another alias")

        where:
        document << [
            "{ node { __typename: id } }",
            "{ node { ... on Book { __typename: id } } }",
            "{ node { ...N } } fragment N on Node { __typename: id }"
        ]
    }

    void "a property other than __typename is not added"() {
        when:
        compile(SEALED.replace('property = "__typename"', 'property = "id"'), "Named", "{ node { __typename } }")

        then:
        def e = thrown(RuntimeException)
        e.message.contains("does not always select for Book, Film. Select id")
    }

    void "with a defaultImpl, a missing __typename is a warning"() {
        when:
        build(PARTIAL, '@GraphQLOperation("{ node { id } }") @Nullable Named named();')

        then:
        warnings().size() == 1
        warnings()[0].contains("which the operation of PolyClient.named does not always select for Book, so such a value is read as test.Other")
    }

    void "a possible type without a subtype is a warning, unless there is a defaultImpl"() {
        given:
        String only = INFO + '''
            @Serdeable sealed interface Named permits SB {}
            @Serdeable @JsonTypeName("Book") record SB(String id) implements Named {}
            '''

        when:
        build(only, '@GraphQLOperation("{ node { __typename id } }") @Nullable Named named();')

        then:
        warnings().size() == 1
        warnings()[0].startsWith("The field Query.node can be the type Film in the schema, but test.Named, which the return type of PolyClient.named is, has no subtype of that name")

        when:
        build(PARTIAL, '@GraphQLOperation("{ node { __typename id } }") @Nullable Named named();')

        then:
        warnings() == []
    }

    void "a subtype named for no object type of the schema is a warning"() {
        when:
        build(SEALED, '@GraphQLOperation("{ book { __typename id } }") @Nullable Named book();')

        then:
        warnings() == []

        when:
        build(INFO + '''
            @Serdeable sealed interface Named permits SB, SM {}
            @Serdeable @JsonTypeName("Book") record SB(String id) implements Named {}
            @Serdeable record SM(String id) implements Named {}
            ''', '@GraphQLOperation("{ book { __typename id } }") @Nullable Named book();')

        then:
        warnings() == ["The field Query.book is read into test.Named in the schema, but the schema has no object type SM, which is the name of its subtype test.SM"]
    }

    void "a non-null property of a subtype is selected on its own type"() {
        when:
        build(INFO + '''
            @Serdeable sealed interface Named permits SB, SF {}
            @Serdeable @JsonTypeName("Book") record SB(String id) implements Named {}
            @Serdeable @JsonTypeName("Film") record SF(String id, int minutes) implements Named {}
            ''', '@GraphQLOperation("{ node { __typename id ... on Book { minutes: title } } }") @Nullable Named named();')

        then:
        def e = thrown(RuntimeException)
        e.message.contains("The property minutes of test.SF is not selected: the operation of PolyClient.named selects no field minutes of Film, only __typename, id.")
    }

    void "a nullable property of a subtype that is not selected is a warning"() {
        when:
        build(NAMED, '@GraphQLOperation("{ node { __typename id ... on Book { title } } }") @Nullable Named named();')

        then:
        noExceptionThrown()
        lastParser.diagnosticCollector.diagnostics.any {
            it.getMessage(Locale.ROOT).startsWith("The property minutes of test.F is not selected")
        }
    }

    void "the type of a property of a subtype is checked against its own type"() {
        when:
        build(NAMED.replace("Integer minutes", "Boolean minutes"),
            '@GraphQLOperation("{ node { __typename id ... on Book { title } ... on Film { minutes } } }") @Nullable Named named();')

        then:
        def e = thrown(RuntimeException)
        e.message.contains("The field Film.minutes has the type Int in the schema, but the property minutes of F is java.lang.Boolean")
    }

    void "an interface without @JsonTypeInfo is a warning"() {
        when:
        build('@Serdeable interface Named {}', '@GraphQLOperation("{ node { id } }") @Nullable Named named();')

        then:
        warnings() == ["The field Query.node is the interface Node in the schema, but the return type of PolyClient.named is test.Named, an interface without a @JsonTypeInfo that names a property, so the client may not know which class to read"]
    }

    @Unroll
    void "a type whose deserializer replaces the @JsonTypeInfo is not checked: #setting"() {
        when:
        build(INFO + setting + ''' @Serdeable interface Named {}
            @Serdeable record Impl(String id) implements Named {}
            class Own implements io.micronaut.serde.Deserializer<Named> {
                public Named deserialize(io.micronaut.serde.Decoder decoder, DecoderContext context,
                                         io.micronaut.core.type.Argument<? super Named> type) throws java.io.IOException {
                    return null;
                }
            }
            ''', '@GraphQLOperation("{ node { id } }") @Nullable Named named();')

        then:
        warnings() == []

        where:
        setting << ['@Serdeable.Deserializable(using = Own.class)', '@Serdeable.Deserializable(as = Impl.class)']
    }

    void "a nested class without a name is named with its outer class"() {
        when:
        build(INFO + '''
            @JsonSubTypes(@JsonSubTypes.Type(Outer.Book.class))
            @Serdeable interface Named {}
            class Outer {
                @Serdeable record Book(String id) implements Named {}
            }
            ''', '@GraphQLOperation("{ book { __typename id } }") @Nullable Named book();')

        then:
        warnings() == ['The field Query.book is read into test.Named in the schema, but the schema has no object type Outer$Book, which is the name of its subtype test.Outer$Book']
    }

    void "by SIMPLE_NAME a nested class is named without its outer class"() {
        given:
        serde = false

        when:
        build('''@JsonTypeInfo(use = JsonTypeInfo.Id.SIMPLE_NAME, property = "__typename")
            @JsonSubTypes(@JsonSubTypes.Type(Outer.Book.class))
            interface Named {}
            class Outer {
                record Book(String id) implements Named {}
            }
            ''', '@GraphQLOperation("{ book { __typename id } }") @Nullable Named book();')

        then:
        warnings() == []
    }

    void "the subtypes that a concrete subtype lists are known"() {
        when:
        build(INFO + '''
            @Serdeable sealed interface Named permits SB {}
            @Serdeable @JsonTypeName("Book") @JsonSubTypes(@JsonSubTypes.Type(value = SF.class, name = "Film"))
            non-sealed class SB implements Named {}
            @Serdeable class SF extends SB {}
            ''', '@GraphQLOperation("{ node { __typename id } }") @Nullable Named named();')

        then:
        warnings() == []
    }

    void "Micronaut Serialization finds implementations that are not listed"() {
        when:
        build(INFO + '''
            @JsonSubTypes(@JsonSubTypes.Type(value = SB.class, name = "Book"))
            @Serdeable interface Named {}
            @Serdeable record SB(String id) implements Named {}
            ''', '@GraphQLOperation("{ node { __typename id } }") @Nullable Named named();')

        then:
        warnings() == []
    }

    @Unroll
    void "a permitted subtype that @JsonSubTypes leaves out, serde: #serialization"() {
        given:
        serde = serialization
        String annotation = serialization ? '@Serdeable ' : ''

        when:
        build(INFO + '@JsonSubTypes(@JsonSubTypes.Type(value = SB.class, name = "Book")) '
            + annotation + 'sealed interface Named permits SB, SF {} '
            + annotation + 'record SB(String id) implements Named {} '
            + annotation + '@JsonTypeName("Film") record SF(String id) implements Named {}',
            '@GraphQLOperation("{ node { __typename id } }") @Nullable Named named();')

        then:
        warnings().size() == count
        warnings().every { it.contains("can be the type Film in the schema") }

        where:
        serialization | count
        true          | 0
        false         | 1
    }

    void "another field under the alias __typename fails the build"() {
        when:
        build(SEALED, '@GraphQLOperation("{ node { __typename: id } }") @Nullable Named named();')

        then:
        def e = thrown(RuntimeException)
        e.message.contains("reads the class of a value from the property __typename, but the operation of PolyClient.named gives that key to the field id. Select __typename without an alias")

        when:
        build(PARTIAL, '@GraphQLOperation("{ node { __typename: id } }") @Nullable Named named();')

        then:
        warnings().size() == 1
        warnings()[0].endsWith("gives that key to the field id")
    }

    void "a defaultImpl of Void reads an unknown value as null"() {
        when:
        build(PARTIAL.replace("defaultImpl = Other.class", "defaultImpl = Void.class"), '@GraphQLOperation("{ node { id } }") @Nullable Named named();')

        then:
        warnings().size() == 1
        warnings()[0].endsWith("so such a value is read as null")
    }

    private List<String> warnings() {
        lastParser.diagnosticCollector.diagnostics
            .findAll { it.kind == Diagnostic.Kind.WARNING && it.getMessage(Locale.ROOT).contains(" in the schema, but ") }
            .collect { it.getMessage(Locale.ROOT) }
    }

    @Override
    protected JavaParser newJavaParser() {
        lastParser = new JavaParser() {
            @Override
            protected Set<String> getCompilerOptions() {
                Set<String> options = new LinkedHashSet<>(super.getCompilerOptions())
                options << "-A" + GraphQLClientVisitor.CLIENT_DIR_OPTION + "=" + clientDir
                if (!serde) {
                    // without Micronaut Serialization on the class path, the client reads with Jackson Databind
                    options << "-classpath" << System.getProperty("java.class.path").split(File.pathSeparator)
                        .findAll { !it.contains("micronaut-serde") }.join(File.pathSeparator)
                }
                return options
            }
        }
        return lastParser
    }

    private def compile(String types, String returnType, String document) {
        Files.writeString(clientDir.resolve("op.graphql"), document)
        String operationName = document.startsWith("query A") ? ', operationName = "A"' : ""
        String nullable = returnType.startsWith("java.") ? "" : "@Nullable "
        build(types, "@GraphQLOperation(documentName = \"op\"$operationName) $nullable$returnType named();")
            .getRequiredMethod("named")
    }

    private static String sha256(String text) {
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes("UTF-8")))
    }

    private BeanDefinition<?> build(String types, String method) {
        buildBeanDefinition('test.PolyClient$Intercepted', '''
            package test;

            import com.fasterxml.jackson.annotation.*;
            import io.micronaut.graphql.client.annotation.*;
            ''' + (serde ? 'import io.micronaut.serde.annotation.Serdeable;' : '') + '''
            import org.jspecify.annotations.Nullable;
            ''' + types + '''
            @GraphQLClient("https://example.com")
            interface PolyClient {
                ''' + method + '''
            }
            ''')
    }
}
