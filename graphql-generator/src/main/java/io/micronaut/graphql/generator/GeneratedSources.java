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
package io.micronaut.graphql.generator;

import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.generator.model.SourceFile;
import org.jspecify.annotations.Nullable;

import javax.lang.model.SourceVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The files that a generator writes, told apart from other files by a marker on their first line.
 *
 * @param marker    the first line of the generated files
 * @param generator the name of the generator in messages, such as {@code client}
 * @param advice    what to do about a file that a generation would replace
 * @since 6.0.0
 */
@Internal
public record GeneratedSources(String marker, String generator, String advice) {

    /**
     * Writes the files that an emitter returned, deleting those that an earlier generation wrote to their packages.
     *
     * <p>The files of a subpackage that has no file any more stay, as another generation may own it. A caller that knows
     * the files of the earlier generation deletes them with {@link #clean(Collection, Collection)}.</p>
     *
     * @param outputDirectory the output directory
     * @param packageName     the package of the generation. The files are in it or in its subpackages
     * @param style           the name of the emitter
     * @param sources         the files
     * @param baseDir         the directory to show paths relative to, or {@code null}
     * @return the files, sorted by package and name
     */
    public List<Path> write(Path outputDirectory, String packageName, String style, List<SourceFile> sources,
                            @Nullable Path baseDir) {
        Map<String, Map<String, String>> packages = new TreeMap<>();
        // also when it has no file any more
        packages.put(packageName, new TreeMap<>());
        List<Problem> problems = new ArrayList<>();
        for (SourceFile source : sources) {
            if (!isPackage(source.packageName(), packageName) || !isFileName(source.fileName())) {
                problems.add(new Problem(null, 0, 0, "The " + generator + " style " + style + " generates '" + source.fileName()
                    + "' in the package '" + source.packageName() + "', which is not the name of a file of the package "
                    + packageName + " or a subpackage"));
            } else if (packages.computeIfAbsent(source.packageName(), name -> new TreeMap<>())
                    .put(source.fileName(), source.content()) != null) {
                problems.add(new Problem(null, 0, 0, "The " + generator + " style " + style + " generates " + source.fileName()
                    + " of the package " + source.packageName() + " twice"));
            }
        }
        // two such packages are one directory on a case-insensitive file system
        Map<String, String> byFoldedName = new HashMap<>();
        for (String name : packages.keySet()) {
            String other = byFoldedName.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
            if (other != null) {
                problems.add(new Problem(null, 0, 0, "The packages " + other + " and " + name + " of the " + generator + " style "
                    + style + " differ only in case, which a case-insensitive file system does not tell apart"));
            }
        }
        failOnProblems(problems);
        packages.forEach((name, contents) ->
            problems.addAll(conflicts(contents.keySet(), directory(outputDirectory, name), baseDir)));
        failOnProblems(problems);
        try {
            List<Path> files = new ArrayList<>();
            for (Map.Entry<String, Map<String, String>> entry : packages.entrySet()) {
                files.addAll(write(directory(outputDirectory, entry.getKey()), entry.getValue()));
            }
            return files;
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to write the GraphQL " + generator + " sources to " + outputDirectory
                + ": " + e.getMessage(), e);
        }
    }

    private static boolean isPackage(String name, String parent) {
        return SourceVersion.isName(name) && (name.equals(parent) || name.startsWith(parent + "."));
    }

    private static boolean isFileName(String name) {
        Path directory = Path.of("package");
        Path file = directory.resolve(name).normalize();
        return directory.equals(file.getParent()) && file.getFileName().toString().equals(name);
    }

    private static Path directory(Path outputDirectory, String packageName) {
        return outputDirectory.resolve(packageName.replace('.', '/'));
    }

    private List<Path> write(Path packageDirectory, Map<String, String> contents) throws IOException {
        // only this package: another generation may share the output directory. Before the files are
        // written, as on a case-insensitive file system one may have the name of a stale file
        delete(generatedFiles(packageDirectory, false).stream()
            .filter(file -> !contents.containsKey(file.getFileName().toString()))
            .toList());
        if (contents.isEmpty()) {
            return List.of();
        }
        Files.createDirectories(packageDirectory);
        List<Path> files = new ArrayList<>();
        for (Map.Entry<String, String> entry : contents.entrySet()) {
            Path file = packageDirectory.resolve(entry.getKey());
            String content = entry.getValue().startsWith(marker) ? entry.getValue() : marker + "\n" + entry.getValue();
            writeIfChanged(file, content.getBytes(StandardCharsets.UTF_8));
            files.add(file);
        }
        return files;
    }

    /**
     * @param outputDirectory the output directory
     * @param keep            the files to keep
     * @return the deleted files
     */
    public List<Path> clean(Path outputDirectory, Collection<Path> keep) {
        try {
            Set<Path> kept = real(keep);
            return delete(generatedFiles(outputDirectory, true).stream()
                .filter(file -> !kept.contains(real(file)))
                .toList());
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to delete the GraphQL " + generator + " sources of " + outputDirectory
                + ": " + e.getMessage(), e);
        }
    }

    /**
     * @param files the files that a previous generation wrote
     * @param keep  the files to keep
     * @return the deleted files
     */
    public List<Path> clean(Collection<Path> files, Collection<Path> keep) {
        try {
            Set<Path> kept = real(keep);
            return delete(files.stream()
                .filter(file -> !kept.contains(real(file)))
                .filter(file -> Files.isRegularFile(file) && isGenerated(file))
                .toList());
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to delete the GraphQL " + generator + " sources " + files + ": " + e.getMessage(), e);
        }
    }

    private List<Problem> conflicts(Set<String> fileNames, Path packageDirectory, @Nullable Path baseDir) {
        List<Problem> conflicts = new ArrayList<>();
        // types whose names differ only in case would be written to one file on a case-insensitive file system
        Map<String, String> byFoldedName = new HashMap<>();
        for (String fileName : fileNames) {
            String other = byFoldedName.putIfAbsent(fileName.toLowerCase(Locale.ROOT), fileName);
            if (other != null) {
                conflicts.add(new Problem(SourceFiles.displayName(packageDirectory.resolve(fileName), baseDir), 0, 0,
                    "The generated types " + stripJava(other) + " and " + stripJava(fileName)
                        + " differ only in case, which a case-insensitive file system does not tell apart:"
                        + " rename one of the operations or types"));
            }
        }
        // a file the generator did not write, such as a hand-written class of the same package, is never replaced
        for (String fileName : fileNames) {
            Path file = packageDirectory.resolve(fileName);
            if (Files.exists(file) && !isGenerated(file)) {
                conflicts.add(new Problem(SourceFiles.displayName(file, baseDir), 0, 0,
                    "The generated type " + stripJava(fileName) + " would replace this file, which the " + generator
                        + " generator did not write: " + advice));
            }
        }
        return conflicts;
    }

    private void failOnProblems(List<Problem> problems) {
        if (!problems.isEmpty()) {
            throw new GraphQLSourceException("Unable to generate the GraphQL " + generator + ":", problems);
        }
    }

    private static Set<Path> real(Collection<Path> files) {
        Set<Path> real = new HashSet<>();
        for (Path file : files) {
            real.add(real(file));
        }
        return real;
    }

    /**
     * @return the path of a file as the file system has it, so that two paths that differ in case are the same
     * where the file system does not tell them apart
     */
    private static Path real(Path file) {
        try {
            return file.toRealPath();
        } catch (IOException e) {
            return file.toAbsolutePath().normalize();
        }
    }

    private List<Path> generatedFiles(Path directory, boolean recursive) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> walk = recursive ? Files.walk(directory) : Files.list(directory)) {
            return walk.filter(file -> Files.isRegularFile(file) && isGenerated(file))
                .toList();
        }
    }

    private static List<Path> delete(List<Path> files) throws IOException {
        for (Path file : files) {
            Files.delete(file);
        }
        return files;
    }

    private boolean isGenerated(Path file) {
        byte[] expected = marker.getBytes(StandardCharsets.UTF_8);
        try (InputStream in = Files.newInputStream(file)) {
            byte[] start = in.readNBytes(expected.length + 1);
            return start.length >= expected.length && Arrays.equals(expected, 0, expected.length, start, 0, expected.length)
                && (start.length == expected.length || start[expected.length] == '\n' || start[expected.length] == '\r');
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Writes a file, unless it has the content already: one written again would have the module compiled again.
     */
    private static void writeIfChanged(Path file, byte[] content) throws IOException {
        if (!Files.exists(file) || !Arrays.equals(content, Files.readAllBytes(file))) {
            Files.write(file, content);
        }
    }

    private static String stripJava(String fileName) {
        return fileName.endsWith(".java") ? fileName.substring(0, fileName.length() - 5) : fileName;
    }
}
