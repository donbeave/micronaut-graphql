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
package io.micronaut.graphql.generator.server;

import io.micronaut.graphql.generator.Fixtures;
import io.micronaut.graphql.generator.GeneratorMain;
import io.micronaut.graphql.generator.GraphQLSourceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerGeneratorTest {

    @TempDir
    Path directory;

    @Test
    void namesThatJavaDoesNotAccept() {
        generate("""
            type Query { a: record  b: var  c: class  d: String_  e: Nullable  f: List }
            type record { class: Int  getClass: Int  hashCode: Int  wait: Int  _: Int  class_: Int }
            type var { a: [var] }
            type class { a: class_ }
            type class_ { a: Int }
            type String_ { a: String }
            type Object { a: Int }
            type Integer { a: Int  b: Integer }
            type List { a: [Int!]!  b: [List] }
            type Nullable { a: Int  b: Introspected  c: GraphQLName }
            type Introspected { a: Int }
            type GraphQLName { default: Int }
            type java { a: java }
            input io { int: Int  org: org }
            enum org { default  this  values  _  default_ }
            """, Map.of(), Map.of(), Set.of());

        assertCompiles();
        assertTrue(source("record_").contains("@GraphQLName(\"record\")"), source("record_"));
        assertTrue(source("record_").contains("@GraphQLName(\"getClass\") @Nullable Integer getClass_"), source("record_"));
        assertTrue(source("org_").contains("@io.micronaut.graphql.annotation.GraphQLName(\"default\")"), source("org_"));
        assertTrue(Files.exists(output().resolve("class__.java")));
    }

    @Test
    void theJavaNamesDoNotDependOnTheOrderOfTheFields() {
        for (String fields : List.of("class: Int class_: String", "class_: String class: Int")) {
            generate("type Query { a: A } type A { " + fields + " }", Map.of(), Map.of(), Set.of());

            assertCompiles();
            assertTrue(source("A").contains("@Nullable String class_"), source("A"));
            assertTrue(source("A").contains("@GraphQLName(\"class\") @Nullable Integer class__"), source("A"));
        }
    }

    @Test
    void deprecationIsInTheJavadoc() {
        generate("""
            type Query { a: A  b(in: B): E }
            type A {
              "The old one"
              old: Int @deprecated(reason: "use */ new")
              bare: Int @deprecated
            }
            input B { old: Int @deprecated(reason: "gone") }
            enum E {
              "First"
              ONE @deprecated(reason: "use TWO")
              TWO
              default @deprecated
            }
            """, Map.of(), Map.of(), Set.of());

        assertCompiles();
        assertTrue(source("A").contains("@param old The old one\n *        Deprecated: use *&#47; new"), source("A"));
        assertTrue(source("A").contains("@param bare Deprecated: No longer supported"), source("A"));
        assertTrue(source("B").contains("@param old Deprecated: gone"), source("B"));
        assertTrue(source("E").contains("* First\n   * Deprecated: use TWO"), source("E"));
        assertTrue(source("E").contains("Deprecated: No longer supported"), source("E"));
    }

    @Test
    void aDollarInADescriptionStaysAsItIs() {
        generate("""
            type Query { a: A  b(in: B): E  u: U }
            "I $L $$ $T"
            interface I { "Price in $USD $$ $[" x: Int @deprecated(reason: "$S") }
            "A $L $$"
            type A implements I { "Price in $USD $$" x: Int }
            "B $N"
            input B { "$$ $W" x: Int }
            "E $["
            enum E { "$] $W" ONE }
            "U $$ $T"
            union U = A
            """, Map.of(), Map.of(), Set.of());

        assertCompiles();
        assertTrue(source("I").contains("I $L $$ $T"), source("I"));
        assertTrue(source("I").contains("* Price in $USD $$ $[\n   * Deprecated: $S"), source("I"));
        assertTrue(source("A").contains("A $L $$") && source("A").contains("@param x Price in $USD $$"), source("A"));
        assertTrue(source("B").contains("B $N") && source("B").contains("@param x $$ $W"), source("B"));
        assertTrue(source("E").contains("E $[") && source("E").contains("$] $W"), source("E"));
        assertTrue(source("U").contains("U $$ $T"), source("U"));
    }

    @Test
    void theTypesOfTheScalars() {
        generate("""
            scalar Id
            scalar Json
            scalar Bytes
            scalar Url
            type Query { a: A }
            type A { id: Id!  ids: [Id!]  json: Json!  bytes: Bytes  url: Url!  own: ID! }
            """, Map.of("Id", "long", "Json", "java.util.Map<String, java.lang.Object>", "Bytes", "byte[]",
            "Url", "java.net.URI", "ID", "java.util.UUID"), Map.of(), Set.of());

        assertCompiles();
        String source = source("A");
        assertTrue(source.contains("Long id"), source);
        assertTrue(source.contains("List<Long> ids"), source);
        assertTrue(source.contains("Map<String, Object> json"), source);
        assertTrue(source.contains("byte @Nullable [] bytes"), source);
        assertTrue(source.contains("URI url"), source);
        assertTrue(source.contains("UUID own"), source);
    }

    @Test
    void theScalarsOfTheClassPathYieldToTheConfiguredOnes() {
        Path schema = Fixtures.write(directory, "schema.graphqls",
            "scalar A scalar B type Query { t: T } type T { a: A  b: B }");

        ServerGenerator.generate(config(schema, Map.of("B", "java.net.URI"), Map.of(), Set.of()),
            Map.of("A", "java.time.Instant", "B", "java.time.LocalDate"));

        assertCompiles();
        assertTrue(source("T").contains("Instant a"), source("T"));
        assertTrue(source("T").contains("URI b"), source("T"));
    }

    @Test
    void aClassPathDescriptorThatNamesNoType() {
        Path schema = Fixtures.write(directory, "schema.graphqls", "scalar A type Query { t: T } type T { a: A  b: A }");

        String message = assertThrows(GraphQLSourceException.class,
            () -> ServerGenerator.generate(config(schema, Map.of(), Map.of(), Set.of()), Map.of("A", "not a type"))).getMessage();

        assertEquals(1, count(message, "The Java type of the scalar A is not a Java type: not a type"), message);
    }

    @Test
    void anInterfaceOrAUnionIsSealed() {
        generate("""
            type Query { node: Node  search: Result  other: Other }
            "Anything with an id."
            interface Node {
              "The id"
              id: ID!
              old: Int @deprecated(reason: "use */ id")
            }
            interface Named implements Node { id: ID!  old: Int  name: String }
            type Book implements Node & Named { id: ID!  old: Int  name: String! }
            type Pen implements Node { id: ID!  old: Int }
            union Result = Pen | Book
            union Other = Book
            """, Map.of(), Map.of(), Set.of());

        assertCompiles();
        assertTrue(source("Node").contains("public sealed interface Node permits Book, Named, Pen {"), source("Node"));
        assertTrue(source("Named").contains("public sealed interface Named extends Node permits Book {"), source("Named"));
        assertTrue(source("Result").contains("public sealed interface Result permits Book, Pen {"), source("Result"));
        assertTrue(source("Other").contains("public sealed interface Other permits Book {"), source("Other"));
        assertTrue(source("Book").contains(") implements Named, Node, Other, Result {"), source("Book"));
        assertTrue(source("Node").contains("Anything with an id."), source("Node"));
        assertTrue(source("Node").contains("The id"), source("Node"));
        assertTrue(source("Node").contains("Deprecated: use *&#47; id"), source("Node"));
        assertTrue(source("Named").contains("@Nullable String name();"), source("Named"));
    }

    @Test
    void aRecordWithNarrowerTypesImplementsItsInterface() {
        generate("""
            type Query { node: Node }
            interface Node {
              self: Node
              list: [Node!]
              nested: [[Node]!]
              union: [Result!]
              one: Result
              books: [Book]
              names: [String]
              sub: [Named!]!
            }
            interface Named implements Node {
              self: Named
              list: [Named!]
              nested: [[Named]!]
              union: [Book!]
              one: Book
              books: [Book]
              names: [String!]
              sub: [Named!]!
            }
            type Book implements Node & Named {
              self: Book!
              list: [Book!]!
              nested: [[Book!]!]
              union: [Book!]
              one: Book
              books: [Book!]
              names: [String!]!
              sub: [Book!]!
            }
            union Result = Book
            """, Map.of(), Map.of(), Set.of());

        assertCompiles();
        String node = source("Node");
        assertTrue(node.contains("List<? extends Node> list();"), node);
        assertTrue(node.contains("List<? extends Result> union();"), node);
        assertTrue(node.contains("List<? extends Named> sub();"), node);
        assertTrue(node.contains("List<@Nullable Book> books();"), node);
        assertTrue(node.contains("List<@Nullable String> names();"), node);
        assertTrue(source("Book").contains("List<Book> list"), source("Book"));
    }

    @Test
    void aFieldThatAResolverResolvesHasNoAccessor() {
        String sdl = """
            type Query { node: Node }
            interface Node { id: ID!  args(a: Int): Int  optional: Int  named: Int  inherited: Int  kept: Int }
            interface Sub implements Node { id: ID!  args(a: Int): Int  optional: Int  named: Int  inherited(a: Int): Int  kept: Int }
            type Book implements Node { id: ID!  args(a: Int): Int  optional(a: Int): Int  named: Int  inherited: Int  kept: Int }
            type Pen implements Node & Sub {
              id: ID!  args(a: Int): Int  optional: Int  named: Int  inherited(a: Int): Int  kept: Int
            }
            """;

        generate(sdl, Map.of(), Map.of(), Set.of("Book.named"));

        assertCompiles();
        String node = source("Node");
        assertTrue(node.contains("String id();"), node);
        assertTrue(node.contains("Integer kept();"), node);
        for (String omitted : List.of("args", "optional", "named", "inherited")) {
            assertFalse(node.contains(" " + omitted + "()"), node);
        }
        // the resolver field of one type does not concern an interface that it does not implement
        assertTrue(source("Sub").contains("Integer named();"), source("Sub"));
        assertTrue(source("Sub").contains("Integer optional();"), source("Sub"));
    }

    @Test
    void anInterfaceWithoutAccessorsOrTypes() {
        generate("""
            type Query { node: Node  lonely: Lonely  child: Child }
            interface Node { id(a: Int): ID }
            type Book implements Node { id(a: Int): ID }
            interface Lonely { id: ID! }
            interface Child implements Node { id(a: Int): ID }
            """, Map.of(), Map.of(), Set.of());

        assertCompiles();
        assertTrue(source("Node").contains("public sealed interface Node permits Book, Child {"), source("Node"));
        assertFalse(source("Node").contains("id()"), source("Node"));
        assertTrue(source("Child").contains("public non-sealed interface Child extends Node {"), source("Child"));
        assertTrue(source("Lonely").contains("public interface Lonely {"), source("Lonely"));
        assertTrue(source("Lonely").contains("String id();"), source("Lonely"));
    }

    @Test
    void anInterfaceWithATypeThatIsNotGeneratedIsNotSealed() {
        generate("""
            type Query implements Rooted { node: Node  search: Result  rooted: Rooted  id: ID }
            interface Node { id: ID! }
            interface Named implements Node { id: ID! }
            type Book implements Node & Named { id: ID! }
            type Money implements Node & Named { id: ID! }
            union Result = Book | Money
            interface Rooted { id: ID }
            type Pen implements Rooted { id: ID }
            """, Map.of(), Map.of("Money", "java.lang.Object"), Set.of());

        assertCompiles();
        for (String name : List.of("Node", "Named", "Result", "Rooted")) {
            assertFalse(source(name).contains("sealed"), source(name));
        }
        // the root type has no record, so its fields keep no accessor from being written
        assertTrue(source("Rooted").contains("@Nullable String id();"), source("Rooted"));
    }

    @Test
    void aMappedSubInterface() {
        generate("""
            type Query { node: Node }
            interface Node { id: ID! }
            interface Named implements Node { id: ID! }
            type Book implements Node & Named { id: ID! }
            """, Map.of(), Map.of("Named", "java.io.Serializable"), Set.of());

        assertCompiles();
        assertTrue(source("Node").contains("public interface Node {"), source("Node"));
        assertTrue(source("Book").contains(") implements Serializable, Node {"), source("Book"));

        generate("""
            type Query { node: Node }
            interface Node { id: ID! }
            interface Named implements Node { id: ID! }
            type Book implements Node & Named { id: ID! }
            """, Map.of(), Map.of("Node", "java.io.Serializable"), Set.of());

        assertCompiles();
        assertTrue(source("Named").contains("public sealed interface Named extends Serializable permits Book {"), source("Named"));
    }

    @Test
    void theNamesOfAccessorsAndComponentsAgree() {
        generate("""
            type Query { a: I  b: record  c: List  d: class }
            interface I { class: Int  hashCode: Int  equals: Int  list: [I]  other: List  self: record }
            interface record implements I { class: Int  hashCode: Int  equals: Int  list: [I]  other: List  self: record }
            type class implements I & record {
              class_: Int  class: Int  hashCode: Int  equals: Int  list: [class]  other: List  self: class
            }
            type List { a: Int }
            union Nullable = List
            """, Map.of(), Map.of(), Set.of());

        assertCompiles();
        for (String name : List.of("I", "record_", "class_")) {
            assertTrue(source(name).contains("class__"), source(name));
        }
        assertTrue(source("record_").contains("@GraphQLName(\"record\")"), source("record_"));
        assertTrue(source("record_").contains("public sealed interface record_ extends I permits class_ {"), source("record_"));
    }

    @Test
    void anImportDoesNotHideAPermittedType() {
        generate("""
            type Query { a: I }
            interface I { a: [Int] }
            type List implements I { a: [Int] }
            """, Map.of(), Map.of(), Set.of());

        assertCompiles();
        assertTrue(source("I").contains("permits example.List {"), source("I"));
    }

    @Test
    void theSourcesDoNotDependOnTheOrderOfTheDeclarations() {
        List<String> types = List.of(
            "type Query { a: I }",
            "interface I { class: Int  x: Int }",
            "interface J { x: Int }",
            "type B implements J & I { class: Int  x: Int  class_: Int }",
            "type A implements I & J { class: Int  x: Int }",
            "union U = B | A",
            "union T = A | B");

        generate(String.join("\n", types), Map.of(), Map.of(), Set.of());
        List<String> first = sources();
        generate(String.join("\n", types.reversed()).replace("J & I", "I & J").replace("B | A", "A | B"),
            Map.of(), Map.of(), Set.of());

        assertCompiles();
        assertEquals(first, sources());
    }

    private List<String> sources() {
        return Stream.of("I", "J", "A", "B", "U", "T").map(this::source).toList();
    }

    @Test
    void theRecordsImplementTheInterfacesOfTheApplication() {
        generate("""
            type Query { node: Node  search: Result }
            interface Node { id: ID! }
            interface Named implements Node { id: ID! }
            type Book implements Node & Named { id: ID! }
            union Result = Book
            """, Map.of(), Map.of("Node", "java.io.Serializable", "Named", "java.io.Serializable",
            "Result", "java.lang.Cloneable"), Set.of());

        assertCompiles();
        assertTrue(source("Book").contains(") implements Serializable, Cloneable {"), source("Book"));
        assertFalse(Files.exists(output().resolve("Node.java")));
        assertFalse(Files.exists(output().resolve("Result.java")));
    }

    @Test
    void optionsThatMatchNothing() {
        String message = problems("""
            type Query { a: A }
            type A { id: ID }
            input B { a: Int }
            """, Map.of("Typo", "java.net.URI", "A", "java.net.URI"), Map.of("Other", "app.Other", "ID", "app.Id"),
            Set.of("A.typo", "B.a", "id"));

        for (String expected : List.of(
            "The scalar Typo that is given a Java type is not in the schema",
            "The scalar A that is given a Java type is not in the schema",
            "The type mapping of Other matches no type of the schema other than a scalar",
            "The type mapping of ID matches no type of the schema other than a scalar",
            "The resolver field A.typo matches no field of an object type",
            "The resolver field B.a matches no field of an object type",
            "The resolver field id matches no field of an object type")) {
            assertTrue(message.contains(expected), message);
        }
    }

    @Test
    void aScalarWithoutAJavaTypeIsReportedOnce() {
        String message = problems("scalar Url type Query { a: A } type A { url: Url  other: Url }", Map.of(), Map.of(), Set.of());

        assertEquals(1, count(message, "The scalar Url has no Java type. Configure it in the scalars, or add it to "
            + "META-INF/micronaut/graphql/scalars.properties"), message);
    }

    @Test
    void aFieldOfARootType() {
        String sdl = "type Query { a: A } type A { query: Query }";

        String message = problems(sdl, Map.of(), Map.of(), Set.of());
        assertTrue(message.contains("The field query has the root type Query, which has no record. Map it to a class of the application"),
            message);

        generate(sdl, Map.of(), Map.of("Query", "java.lang.Object"), Set.of());
        assertCompiles();
    }

    @Test
    void moreFieldsThanARecordCanHave() {
        String fields = IntStream.range(0, 255).mapToObj(i -> "f" + i + ": Int").collect(Collectors.joining(" "));

        String message = problems("type Query { a: A  b(in: B): Int } type A { " + fields + " } input B { " + fields + " }",
            Map.of(), Map.of(), Set.of());

        assertTrue(message.contains("The record of A would have 255 components, more than the 254 that Java allows."
            + " Name some of its fields in the resolver fields"), message);
        assertTrue(message.contains("The record of B would have 255 components, more than the 254 that Java allows"), message);

        generate("type Query { a: A } type A { " + fields + " }", Map.of(), Map.of(), Set.of("A.f0"));
        assertCompiles();
    }

    @Test
    void aHandWrittenFileIsNotReplaced() throws Exception {
        Files.createDirectories(output());
        Fixtures.write(output(), "A.java", "package example; class A { }");

        String message = problems("type Query { a: A } type A { b: Int }", Map.of(), Map.of(), Set.of());

        assertTrue(message.contains("The generated type A would replace this file, which the server generator did not write"), message);
    }

    @Test
    void theFileOfARemovedTypeIsDeleted() {
        generate("type Query { a: A } type A { b: B } type B { c: Int }", Map.of(), Map.of(), Set.of());

        generate("type Query { a: A } type A { b: Int }", Map.of(), Map.of(), Set.of());

        assertFalse(Files.exists(output().resolve("B.java")));
        assertCompiles();
    }

    @Test
    void aResolverInterfacePerResolvedField() {
        generate("""
            type Query { a(id: ID!, filter: [String!]): A  default: Int }
            type Mutation { new(class: String, class_: Int, _: Int): Int }
            type Subscription { events(after: Int): U! }
            type A { plain: Int  b: B!  args(source: Int, source_: Int): [B]  equals(a: Int): Int  hashCode(a: Int): Int }
            type B { c(n: Int): Int }
            type C { a: Int }
            union U = A | C
            """, Map.of(), Map.of("B", "java.lang.Object"), Set.of("A.b"));

        assertCompiles();
        assertEquals(List.of("AArgsResolver.java", "ABResolver.java", "AEqualsResolver.java", "AHashCodeResolver.java",
            "BCResolver.java", "MutationNewResolver.java", "QueryAResolver.java", "QueryDefaultResolver.java",
            "SubscriptionEventsResolver.java"), resolvers());
        assertTrue(source("AArgsResolver").contains("@Field"), source("AArgsResolver"));
        assertTrue(source("AArgsResolver").contains("@Source A source, @Argument(\"source\") @Nullable Integer source__,"),
            source("AArgsResolver"));
        assertTrue(source("AEqualsResolver").contains("@Field(\n      \"equals\"\n  )") || source("AEqualsResolver").contains("@Field(\"equals\")"),
            source("AEqualsResolver"));
        assertTrue(source("BCResolver").contains("type = \"B\""), source("BCResolver"));
        assertTrue(source("BCResolver").contains("@Source Object source"), source("BCResolver"));
        assertTrue(source("MutationNewResolver").contains("@Argument(\"class\") @Nullable String class__"), source("MutationNewResolver"));
        assertTrue(source("QueryAResolver").contains("@Argument(\"id\") String id"), source("QueryAResolver"));
        assertTrue(source("SubscriptionEventsResolver").contains("Publisher<? extends U> events("), source("SubscriptionEventsResolver"));
    }

    @Test
    void publishersOfListsOfAbstractTypes() {
        generate("type Query { a: Int } type Subscription { l: [N!]! m: [[U]] } interface N { a: Int } type M implements N { a: Int } union U = M",
            Map.of(), Map.of(), Set.of());

        assertCompiles();
        assertTrue(source("SubscriptionLResolver").contains("Publisher<? extends List<? extends N>> l()"),
            source("SubscriptionLResolver"));
        assertTrue(source("SubscriptionMResolver").contains("Publisher<? extends List<? extends @Nullable List<? extends @Nullable U>>> m()"),
            source("SubscriptionMResolver"));
    }

    @Test
    void namesThatTheResolverInterfacesAlsoUse() {
        generate("""
            type Query { a(in: Argument): Field  b(n: Int): [Source]  c: Publisher  d: Mutation_  e: List }
            type Subscription { f: Publisher }
            type Field { a(n: Int): Subscription_  b(n: Int): Override }
            type Source { a(n: Int): Source }
            type Publisher { a: Int }
            type Mutation_ { a: Int }
            type Subscription_ { a: Int }
            type Override { a: Int }
            type List { a(n: [Int]): [List] }
            input Argument { a: Int }
            """, Map.of(), Map.of(), Set.of());

        assertCompiles();
    }

    @Test
    void theResolverInterfacesDoNotDependOnTheOrderOfDeclarations() {
        String query = "a(n: Int): A";
        String other = "b: B";
        String a = "type A { x(n: Int): Int  class(n: Int): Int  class_(n: Int): Int }";
        String b = "type B { y(n: Int): Int }";
        generate("type Query { " + query + " " + other + " } " + a + " " + b, Map.of(), Map.of(), Set.of());
        Map<String, String> first = resolvers().stream().collect(Collectors.toMap(name -> name, this::content));

        generate(b + " type A { class_(n: Int): Int  class(n: Int): Int  x(n: Int): Int } type Query { " + other + " " + query + " }",
            Map.of(), Map.of(), Set.of());

        assertEquals(first, resolvers().stream().collect(Collectors.toMap(name -> name, this::content)));
    }

    @Test
    void dollarSignsAndEndsOfCommentsInTheDescriptionsOfResolvers() {
        generate("""
            type Query {
              "Costs $1, $$2 and $L. */ {@code */} @see Other"
              a(
                "In $ */ %s"
                n: Int
                "Old" old: Int @deprecated(reason: "Costs $3 */")
              ): Int
              b(n: Int @deprecated): Int @deprecated(reason: "$4")
            }
            """, Map.of(), Map.of(), Set.of());

        assertCompiles();
        String source = source("QueryAResolver");
        assertTrue(source.contains("Costs $1, $$2 and $L. *&#47;"), source);
        assertTrue(source.contains("@param n In $ *&#47; %s"), source);
        assertTrue(source.contains("Deprecated: Costs $3 *&#47;"), source);
        assertTrue(source("QueryBResolver").contains("Deprecated: $4"), source("QueryBResolver"));
    }

    @Test
    void theNameOfAResolverInterfaceThatIsTaken() {
        String message = problems("""
            type Query { a(n: Int): Int  aB(n: Int): QueryAResolver }
            type QueryA { b(n: Int): Int }
            type QueryAResolver { a: Int }
            type QueryAResolve { r: Int }
            """, Map.of(), Map.of(), Set.of());

        assertTrue(message.contains("Two generated types would have the name QueryAResolver, one of them the resolver interface of Query.a."),
            message);
        assertTrue(message.contains("Two generated types would have the name QueryABResolver, one of them the resolver interface of QueryA.b."),
            message);
    }

    @Test
    void anArgumentOfAScalarWithoutAJavaType() {
        String message = problems("scalar Url type Query { a(url: Url): Int }", Map.of(), Map.of(), Set.of());

        assertTrue(message.contains("The scalar Url has no Java type"), message);
    }

    @Test
    void invalidConfiguration() {
        Path schema = directory.resolve("schema.graphqls");

        assertMessage("Invalid package name for the generated GraphQL server: a.class",
            () -> new ServerGeneratorConfig(List.of(schema), directory, "a.class", Map.of(), Map.of(), Set.of(), null));
        assertMessage("Invalid Java type for GraphQL scalar 'A': List<",
            () -> config(schema, Map.of("A", "List<"), Map.of(), Set.of()));
        for (String type : List.of("Money", "java.util.Map$Entry<String, String>", "java.util.List<Money>", "List<String>")) {
            assertMessage("Invalid Java type for GraphQL scalar 'A': " + type
                    + ". Expected the qualified name of each class that is not of java.lang, and a nested class as Outer.Inner",
                () -> config(schema, Map.of("A", type), Map.of(), Set.of()));
        }
        config(schema, Map.of("A", "java.util.Map<String, ? extends Number>", "B", "int[]", "C", "Thread.State"), Map.of(), Set.of());
        for (String type : List.of("app.A<String>", "Money", "app.Outer$Inner")) {
            assertMessage("Invalid Java class for GraphQL type 'A': " + type
                    + ". Expected the qualified name of a class, without type arguments, and a nested class as Outer.Inner",
                () -> config(schema, Map.of(), Map.of("A", type), Set.of()));
        }
    }

    @Test
    void theCommand() {
        Fixtures.write(directory, "schema/a.graphqls", "scalar Url type Query { a: A } type A { url: Url  b: B  c: Int }");
        Fixtures.write(directory, "more.graphqls", "type B { c: Int }");

        assertEquals(GeneratorMain.OK, run("generate-server", "--schema", directory.resolve("schema").toString(),
            "--schema", directory.resolve("more.graphqls").toString(), "--output-dir", directory.resolve("out").toString(),
            "--package", "example", "--scalar", "Url=java.net.URI", "--type-mapping", "B=java.lang.Object",
            "--resolver-field", "A.c"));

        assertTrue(source("A").contains("@Nullable URI url"), source("A"));
        assertTrue(source("A").contains("@Nullable Object b"), source("A"));
        assertFalse(source("A").contains("Integer c"), source("A"));
        assertFalse(Files.exists(output().resolve("B.java")));
        assertEquals(GeneratorMain.FAILURE, run("generate-server", "--schema", directory.resolve("schema").toString(),
            "--output-dir", directory.resolve("out").toString()));
    }

    @Test
    void theCommandRefusesWrongOptions() {
        for (String option : List.of("--operations", "--nullability", "--style", "--baseline")) {
            assertEquals(GeneratorMain.USAGE, run("generate-server", "--schema", "x", "--output-dir", "y", option, "z"));
        }
        for (String flag : List.of("--serdeable", "--fail-on-unmapped-scalars", "--allow-breaking", "--write-baseline")) {
            assertEquals(GeneratorMain.USAGE, run("generate-server", "--schema", "x", "--output-dir", "y", flag));
        }
        for (String option : List.of("--type-mapping", "--resolver-field")) {
            assertEquals(GeneratorMain.USAGE, run("generate-client", "--schema", "x", "--operations", "y", "--output-dir", "z",
                option, "A=B"));
        }
        assertEquals(GeneratorMain.USAGE, run("generate-server", "--output-dir", "y"));
        assertEquals(GeneratorMain.USAGE, run("generate-server", "--schema", "x"));
        assertEquals(GeneratorMain.USAGE, run("generate-server", "--schema", "x", "--output-dir", "y", "--type-mapping", "A"));
    }

    private void generate(String sdl, Map<String, String> scalars, Map<String, String> typeMappings, Set<String> resolverFields) {
        Path schema = Fixtures.write(directory, "schema.graphqls", sdl);
        ServerGenerator.generate(config(schema, scalars, typeMappings, resolverFields));
    }

    private String problems(String sdl, Map<String, String> scalars, Map<String, String> typeMappings, Set<String> resolverFields) {
        return assertThrows(GraphQLSourceException.class, () -> generate(sdl, scalars, typeMappings, resolverFields)).getMessage();
    }

    private ServerGeneratorConfig config(Path schema, Map<String, String> scalars, Map<String, String> typeMappings,
                                         Set<String> resolverFields) {
        return new ServerGeneratorConfig(List.of(schema), directory.resolve("out"), "example", scalars, typeMappings,
            resolverFields, directory);
    }

    private List<String> resolvers() {
        try (Stream<Path> files = Files.list(output())) {
            return files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith("Resolver.java")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String content(String fileName) {
        return Fixtures.read(output().resolve(fileName));
    }

    private Path output() {
        return directory.resolve("out/example");
    }

    private String source(String type) {
        return Fixtures.read(output().resolve(type + ".java"));
    }

    private void assertCompiles() {
        assertEquals(List.of(), Fixtures.compile(directory.resolve("out"), directory.resolve("classes")));
    }

    private static void assertMessage(String message, Runnable runnable) {
        assertEquals(message, assertThrows(IllegalArgumentException.class, runnable::run).getMessage());
    }

    private static int count(String text, String part) {
        return text.split(Pattern.quote(part), -1).length - 1;
    }

    private static int run(String... args) {
        PrintStream stream = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        return GeneratorMain.run(args, stream, stream);
    }
}
