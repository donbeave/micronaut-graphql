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
package io.micronaut.graphql.gradle;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Checks the output directory that a generation task owns.
 */
final class OutputDirectories {

    private OutputDirectories() {
    }

    /**
     * @return why the generation cannot write to the output directory, or an empty string
     */
    static String overlap(String generator, File output, File base, Stream<File> schemaFiles, Stream<File> operationFiles) {
        if (contains(output, base)) {
            return message(generator, output, "be or contain the project directory", base);
        }
        return Stream.of(
                overlaps(generator, output, sourceDirectories(new File(base, "src")), "overlap the source directory"),
                overlaps(generator, output, schemaFiles, "overlap schema input"),
                overlaps(generator, output, operationFiles, "overlap operation input"))
            .flatMap(Function.identity())
            .findFirst()
            .orElse("");
    }

    /**
     * @return why the server cannot share its output directory with the client, or an empty string
     */
    static String overlapWithClient(File output, File client) {
        return overlaps("server", output, Stream.of(client), "overlap the client outputDirectory")
            .findFirst()
            .orElse("");
    }

    private static Stream<String> overlaps(String generator, File output, Stream<File> files, String what) {
        return files
            .filter(file -> contains(output, file) || contains(file, output))
            .map(file -> message(generator, output, what, file));
    }

    private static String message(String generator, File output, String what, File file) {
        return "GraphQL " + generator + " outputDirectory (" + output + ") must not " + what + " (" + file + ")";
    }

    /**
     * @return the directory, and those of the source sets and their languages in it, such as
     * {@code src/main/java}, as each may be a symbolic link to a directory elsewhere; links deeper in it
     * are not looked for, which would take a walk over all the sources in each build
     */
    private static Stream<File> sourceDirectories(File src) {
        return Stream.concat(Stream.of(src), directories(src).flatMap(set -> Stream.concat(Stream.of(set), directories(set))));
    }

    private static Stream<File> directories(File parent) {
        File[] directories = parent.listFiles(File::isDirectory);
        return directories == null ? Stream.empty() : Arrays.stream(directories);
    }

    /**
     * @return whether the directory is or contains the file, by the paths given or by those that they lead to
     * through symbolic links
     */
    private static boolean contains(File directory, File file) {
        return path(file).startsWith(path(directory)) || realPath(file).startsWith(realPath(directory));
    }

    private static Path path(File file) {
        return file.toPath().toAbsolutePath().normalize();
    }

    /**
     * @return the path without symbolic links; what does not exist yet is taken as it is
     */
    private static Path realPath(File file) {
        Path path = path(file);
        Path existing = path;
        while (existing != null && !Files.exists(existing)) {
            existing = existing.getParent();
        }
        if (existing == null) {
            return path;
        }
        try {
            return existing.toRealPath().resolve(existing.relativize(path));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
