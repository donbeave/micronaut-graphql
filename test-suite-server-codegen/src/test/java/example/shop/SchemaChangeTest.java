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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledInNativeImage;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Generates and compiles the application again for a changed schema, with its classes as they are.
 */
@DisabledInNativeImage
class SchemaChangeTest {

    @TempDir
    Path directory;

    @Test
    void unchanged() throws Exception {
        assertEquals(List.of(), errors("", ""));
    }

    @Test
    void removedRootField() throws Exception {
        assertError("    kind(id: ID!): String\n", "", "QueryApi.java", "cannot find symbol");
    }

    @Test
    void removedFieldWithArguments() throws Exception {
        assertError("    reviews(last: Int = 3): [Review!]!\n", "", "TypeApi.java", "cannot find symbol");
    }

    @Test
    void removedFieldOfARecord() throws Exception {
        assertError("    text: String\n", "", "QueryApi.java", "constructor Review");
    }

    @Test
    void changedResultType() throws Exception {
        assertError("kind(id: ID!): String", "kind(id: ID!): Int", "The field Query.kind has the type Int in the schema");
    }

    @Test
    void addedArgument() throws Exception {
        assertError("kind(id: ID!): String", "kind(id: ID!, short: Boolean): String", "No resolver method resolves the field Query.kind");
    }

    @Test
    void changedArgumentType() throws Exception {
        assertError("search(text: String!)", "search(text: Int!)", "No resolver method resolves the field Query.search");
    }

    @Test
    void swappedArgumentsOfTheSameType() throws Exception {
        assertError("retitle(id: ID!, title: String!)", "retitle(title: String!, id: ID!)", "The parameter id of example.shop.MutationApi.retitle");
    }

    @Test
    void addedField() throws Exception {
        assertError("    kind(id: ID!): String\n", "    kind(id: ID!): String\n    count: Int!\n", "No resolver method resolves the field Query.count");
    }

    private void assertError(String from, String to, String... expected) throws Exception {
        List<String> errors = errors(from, to);
        assertTrue(errors.stream().anyMatch(error -> Stream.of(expected).allMatch(error::contains)), errors.toString());
    }

    /**
     * @return the errors of the compiler, for the schema with one text replaced by another
     */
    private List<String> errors(String from, String to) throws Exception {
        String sdl = Files.readString(Path.of("src/main/resources/graphql/schema.graphqls"));
        assertTrue(sdl.contains(from), from);
        Path schema = Files.createDirectories(directory.resolve("schema"));
        Files.writeString(schema.resolve("schema.graphqls"), sdl.replace(from, to));
        Path generated = directory.resolve("generated");
        List<String> generate = new ArrayList<>(List.of("-cp", System.getProperty("generator.path"),
            "io.micronaut.graphql.generator.GeneratorMain", "generate-server", "--schema", schema.toString(),
            "--output-dir", generated.toString()));
        generate.addAll(List.of(System.getProperty("generator.options").split(" ")));
        String output = run("java", generate);
        assertTrue(output.contains("Generated "), output);
        // a process of its own: the processor must see neither the classes nor the resources of the test
        List<String> arguments = new ArrayList<>(List.of("-d", directory.resolve("classes").toString(), "-parameters",
            "-classpath", System.getProperty("main.classpath"), "-processorpath", System.getProperty("processor.path"),
            "-Amicronaut.graphql.schema.dir=" + schema));
        for (Path sources : List.of(Path.of("src/main/java"), generated)) {
            try (Stream<Path> files = Files.walk(sources)) {
                files.filter(file -> file.toString().endsWith(".java")).map(Path::toString).forEach(arguments::add);
            }
        }
        // each error with the lines of its details
        return Stream.of(run("javac", arguments).split("(?m)^(?=\\S.*(?:error|warning): )"))
            .filter(message -> message.lines().findFirst().orElse("").contains("error: "))
            .toList();
    }

    private static String run(String tool, List<String> arguments) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", tool).toString()));
        command.addAll(arguments);
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        process.waitFor();
        return output;
    }
}
