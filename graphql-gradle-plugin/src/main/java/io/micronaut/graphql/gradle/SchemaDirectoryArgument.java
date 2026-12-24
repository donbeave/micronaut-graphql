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

import org.gradle.api.file.FileCollection;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.compile.CompileOptions;
import org.gradle.process.CommandLineArgumentProvider;

import java.io.File;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Tells the annotation processor the schema directory of the server, when the schema files of the server are one
 * directory. Otherwise the processor reads {@code src/main/resources/graphql}. The files are an input of the
 * compilation already. An option that the build sets itself, in the compiler arguments or with another
 * argument provider, is left alone.
 */
final class SchemaDirectoryArgument implements CommandLineArgumentProvider {

    private static final String OPTION = "-Amicronaut.graphql.schema.dir=";

    private final Provider<Boolean> enabled;
    private final FileCollection schemaFiles;
    private final File projectDirectory;
    private final CompileOptions options;

    SchemaDirectoryArgument(Provider<Boolean> enabled, FileCollection schemaFiles, File projectDirectory, CompileOptions options) {
        this.options = options;
        this.enabled = enabled;
        this.schemaFiles = schemaFiles;
        this.projectDirectory = projectDirectory;
    }

    /**
     * @return the directory passed to the processor, relative to the project directory, or an empty string
     */
    @Input
    public String getSchemaDirectory() {
        File directory = directory();
        return directory == null ? "" : projectDirectory.toPath().relativize(directory.toPath()).toString();
    }

    @Override
    public Iterable<String> asArguments() {
        File directory = directory();
        return directory == null || isSetByTheBuild() ? List.of() : List.of(OPTION + directory.getAbsolutePath());
    }

    // javac takes the last value of an option, and the arguments of the providers come after the other ones
    private boolean isSetByTheBuild() {
        Stream<String> provided = options.getCompilerArgumentProviders().stream()
            .filter(provider -> !(provider instanceof SchemaDirectoryArgument))
            .flatMap(provider -> StreamSupport.stream(provider.asArguments().spliterator(), false));
        return Stream.concat(options.getCompilerArgs().stream(), provided).anyMatch(argument -> argument.startsWith(OPTION));
    }

    private File directory() {
        if (!enabled.get()) {
            return null;
        }
        Set<File> files = schemaFiles.getFiles();
        if (files.size() != 1) {
            return null;
        }
        File file = files.iterator().next();
        return file.isDirectory() ? file.getAbsoluteFile() : null;
    }
}
