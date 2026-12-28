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
import io.micronaut.graphql.generator.GoldenFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The sources of the server generator, byte for byte.
 */
class ServerGoldenFilesTest {

    private static final Path SOURCES = GoldenFiles.DIRECTORY.resolve("server");

    @TempDir
    Path dir;

    @Test
    void typesAndResolverInterfaces() {
        ServerGenerator.generate(new ServerGeneratorConfig(List.of(SOURCES.resolve("schema.graphqls")), dir.resolve("out"),
            "example.server", Map.of("Date", "java.time.LocalDate"),
            Map.of("Node", "java.io.Serializable", "SearchResult", "java.lang.Cloneable"),
            Set.of("Author.books"), null));

        GoldenFiles.assertMatches("server/records", dir.resolve("out"));
        assertEquals(List.of(), Fixtures.compile(dir.resolve("out"), dir.resolve("classes")));
    }
}
