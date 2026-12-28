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
package io.micronaut.graphql.maven;

import org.apache.maven.plugin.MojoExecution;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * The file of an output directory that lists the sources that one execution of a generation goal generated there, so that
 * executions that share the directory delete only their own.
 */
final class GeneratedList {

    private static final String SUFFIX = ".files";

    private final Path directory;
    private final String prefix;
    private final Path file;

    GeneratedList(Path outputDirectory, String generator, @Nullable MojoExecution execution) {
        String id = execution == null ? null : execution.getExecutionId();
        this.directory = outputDirectory.toAbsolutePath().normalize();
        this.prefix = prefix(generator);
        this.file = directory.resolve(name(generator, id == null || id.isBlank() ? "default" : id));
    }

    /**
     * @param generator   the name of the generator, such as {@code client}
     * @param executionId the id of an execution
     * @return the name of the file that lists the sources the execution generated: the readable part of the id
     * and a digest of the whole id, lowercase, so that ids that differ only in case or in characters a file
     * name cannot hold get files of their own, also on a case-insensitive file system
     */
    static String name(String generator, String executionId) {
        return prefix(generator) + AbstractGraphQLMojo.executionName(executionId) + SUFFIX;
    }

    private static String prefix(String generator) {
        return ".micronaut-graphql-" + generator + "-";
    }

    /**
     * @return the sources this execution generated before
     */
    List<Path> read() {
        return read(file);
    }

    /**
     * @return the sources that the other executions of the same goal list
     */
    List<Path> otherExecutions() {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(other -> {
                    String name = other.getFileName().toString();
                    return name.startsWith(prefix) && name.endsWith(SUFFIX) && !other.getFileName().equals(file.getFileName());
                })
                .flatMap(other -> read(other).stream())
                .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to list " + directory + ": " + e.getMessage(), e);
        }
    }

    void write(List<Path> files) {
        try {
            Files.write(file, files.stream()
                .map(source -> directory.relativize(source.toAbsolutePath().normalize()).toString().replace('\\', '/'))
                .sorted()
                .toList());
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to write " + file + ": " + e.getMessage(), e);
        }
    }

    void delete() {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to delete " + file + ": " + e.getMessage(), e);
        }
    }

    private List<Path> read(Path list) {
        if (!Files.isRegularFile(list)) {
            return List.of();
        }
        try {
            return Files.readAllLines(list).stream()
                .filter(line -> !line.isBlank())
                .map(directory::resolve)
                .map(Path::normalize)
                .filter(source -> source.startsWith(directory))
                .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to read " + list + ": " + e.getMessage(), e);
        }
    }
}
