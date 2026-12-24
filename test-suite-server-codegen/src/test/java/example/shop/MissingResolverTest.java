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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compiles the module again without one of its resolvers. A native image has no compiler.
 */
@DisabledInNativeImage
class MissingResolverTest {

    @TempDir
    Path classes;

    @Test
    void allResolvers() throws Exception {
        assertEquals(List.of(), errors("none"));
    }

    @Test
    void anInterfaceThatNothingImplementsFailsTheBuild() throws Exception {
        List<String> errors = errors("TypeApi.java");

        assertEquals(3, errors.size(), errors.toString());
        for (String field : List.of("Author.books", "Book.author", "Book.reviews")) {
            assertTrue(errors.stream().anyMatch(error -> error.contains("resolves the field " + field)), errors.toString());
        }
    }

    private List<String> errors(String without) throws Exception {
        List<Path> sources = new ArrayList<>();
        for (String directory : List.of("src/main/java", System.getProperty("generated.sources"))) {
            try (Stream<Path> files = Files.walk(Path.of(directory))) {
                files.filter(file -> file.toString().endsWith(".java") && !file.endsWith(without)).forEach(sources::add);
            }
        }
        // a process of its own: the processor must see neither the Micronaut classes nor the resolvers of the test
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "javac").toString(),
            "-d", classes.toString(), "-classpath", System.getProperty("main.classpath"),
            "-processorpath", System.getProperty("processor.path"),
            "-Amicronaut.graphql.schema.dir=" + Path.of("src/main/resources/graphql").toAbsolutePath()));
        sources.forEach(source -> command.add(source.toString()));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        List<String> errors = output.lines().filter(line -> line.contains("error: ")).toList();
        assertEquals(errors.isEmpty(), process.waitFor() == 0, output);
        return errors;
    }
}
