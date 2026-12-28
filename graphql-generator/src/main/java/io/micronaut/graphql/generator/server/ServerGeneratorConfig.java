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

import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.generator.JavaTypeSyntax;
import io.micronaut.sourcegen.model.TypeDef;
import org.jspecify.annotations.Nullable;

import javax.lang.model.SourceVersion;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The configuration of the {@link ServerGenerator}.
 *
 * @param schemaSources   the SDL files and directories
 * @param outputDirectory the directory to write the Java sources to
 * @param packageName     the package of the generated types
 * @param scalars         the Java types of scalars, by scalar name, overriding the descriptors of the class path and the
 *                        types of the built-in scalars
 * @param typeMappings    the qualified names of the application's own classes, by the name of the type that each stands for
 * @param resolverFields  the fields without arguments that a resolver resolves, as {@code Type.field}
 * @param baseDir         the directory to show paths relative to in problems, or {@code null}
 * @since 6.0.0
 */
@Internal
public record ServerGeneratorConfig(
    List<Path> schemaSources,
    Path outputDirectory,
    String packageName,
    Map<String, String> scalars,
    Map<String, String> typeMappings,
    Set<String> resolverFields,
    @Nullable Path baseDir
) {

    /**
     * The package used when none is configured.
     */
    public static final String DEFAULT_PACKAGE = "graphql.server";

    /**
     * Copies the collections, and checks the names.
     */
    public ServerGeneratorConfig {
        schemaSources = List.copyOf(schemaSources);
        scalars = Map.copyOf(scalars);
        typeMappings = Map.copyOf(typeMappings);
        resolverFields = Set.copyOf(resolverFields);
        if (!SourceVersion.isName(packageName)) {
            throw new IllegalArgumentException("Invalid package name for the generated GraphQL server: " + packageName);
        }
        scalars.forEach((scalar, type) -> {
            if (!JavaTypeSyntax.isType(type)) {
                throw new IllegalArgumentException("Invalid Java type for GraphQL scalar '" + scalar + "': " + type);
            }
            if (!Stream.of(type.split("[^\\w$.]+")).allMatch(ServerGeneratorConfig::isResolvable)) {
                throw new IllegalArgumentException("Invalid Java type for GraphQL scalar '" + scalar + "': " + type
                    + ". Expected the qualified name of each class that is not of java.lang, and a nested class as Outer.Inner");
            }
        });
        typeMappings.forEach((name, type) -> {
            // unqualified, it would be looked for in the generated package, and a binary name is not one in a source
            if (!SourceVersion.isName(type) || type.indexOf('.') < 0 || type.indexOf('$') >= 0) {
                throw new IllegalArgumentException("Invalid Java class for GraphQL type '" + name + "': " + type
                    + ". Expected the qualified name of a class, without type arguments, and a nested class as Outer.Inner");
            }
        });
    }

    // unqualified, a class would be looked for in the generated package, and a binary name is not one in a source
    private static boolean isResolvable(String name) {
        return name.indexOf('$') < 0 && (name.isEmpty() || name.indexOf('.') >= 0 || name.equals("extends") || name.equals("super")
            || JavaTypeSyntax.parse(name) instanceof TypeDef.Primitive || !JavaTypeSyntax.qualify(name).equals(name));
    }
}
