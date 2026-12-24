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
import org.junit.jupiter.api.io.TempDir;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compiles the module again without one of its resolvers.
 */
class MissingResolverTest {

    @TempDir
    Path classes;

    @Test
    void allResolvers() throws IOException {
        assertEquals(List.of(), errors("none"));
    }

    @Test
    void anInterfaceThatNothingImplementsFailsTheBuild() throws IOException {
        List<String> errors = errors("TypeApi.java");

        assertEquals(3, errors.size(), errors.toString());
        for (String field : List.of("Author.books", "Book.author", "Book.reviews")) {
            assertTrue(errors.stream().anyMatch(error -> error.contains("resolves the field " + field)), errors.toString());
        }
    }

    private List<String> errors(String without) throws IOException {
        List<Path> sources = new ArrayList<>();
        for (String directory : List.of("src/main/java", System.getProperty("generated.sources"))) {
            try (Stream<Path> files = Files.walk(Path.of(directory))) {
                files.filter(file -> file.toString().endsWith(".java") && !file.endsWith(without)).forEach(sources::add);
            }
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager files = compiler.getStandardFileManager(diagnostics, null, null)) {
            compiler.getTask(null, files, diagnostics, List.of("-d", classes.toString(),
                "-classpath", System.getProperty("java.class.path"), "-processorpath", System.getProperty("processor.path"),
                "-Amicronaut.graphql.schema.dir=" + Path.of("src/main/resources/graphql").toAbsolutePath()),
                null, files.getJavaFileObjectsFromPaths(sources)).call();
        }
        return diagnostics.getDiagnostics().stream()
            .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
            .map(diagnostic -> diagnostic.getMessage(Locale.ROOT))
            .toList();
    }
}
