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

import io.micronaut.core.annotation.Experimental;
import io.micronaut.graphql.generator.JavaNames;
import io.micronaut.graphql.generator.model.SourceEmitter;
import org.jspecify.annotations.Nullable;

import javax.lang.model.SourceVersion;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The configuration of the {@link ServerGenerator}.
 *
 * @param schemaSources      the SDL files and directories
 * @param outputDirectory    the directory to write the Java sources to
 * @param packageName        the package of the generation: the types are in its subpackage {@code model}, and
 *                           the interfaces of the resolvers in {@code resolver}
 * @param scalars            the Java types of scalars, by scalar name, {@code Type.field} or
 *                           {@code Type.field.argument}, in addition to
 *                           {@link #DEFAULT_SCALARS} and the descriptors on the classpath that the client generator
 *                           reads as well: a primitive, the qualified name of a class, or {@code String},
 *                           {@code Integer}, {@code Double}, {@code Boolean} or {@code Object}
 * @param typeMappings       the classes of the application to use for types of the schema, by GraphQL name, instead of
 *                           generating them: the qualified name of a class. An interface or union needs one when a
 *                           type that implements it has one
 * @param typeSuffix         the suffix of the names of the generated types, such as {@code Dto}, or an empty string
 * @param resolverFields     the fields of object types that a resolver method resolves, so that the record of the type
 *                           lacks them: {@code Type.field}, or {@code Type.*}. Fields with arguments always are
 * @param resolverDirectives the names of the schema directives that mark such fields as well
 * @param inputValueFields   the nullable input fields whose Java type is an {@code InputValue}, to tell {@code null}
 *                           from a value that is not set: {@code Input.field}, or {@code Input.*}
 * @param resolverOptions    the signatures of the resolver methods: for each option, whether it applies to the fields of
 *                           a pattern, {@code Type.field}, {@code Type.*} or {@code *}. The most exact pattern of a field
 *                           wins. {@code true} for a {@code Type.field} also leaves the field to a resolver method, as
 *                           {@code resolverFields} does
 * @param style              the {@link SourceEmitter#name()} of the style to write, such as {@value #DEFAULT_STYLE}
 * @param baseDir            the directory to show paths relative to in problems, or {@code null}
 * @since 6.0.0
 */
@Experimental
public record ServerGeneratorConfig(
    List<Path> schemaSources,
    Path outputDirectory,
    String packageName,
    Map<String, String> scalars,
    Map<String, String> typeMappings,
    String typeSuffix,
    Set<String> resolverFields,
    Set<String> resolverDirectives,
    Set<String> inputValueFields,
    Map<ResolverOption, Map<String, Boolean>> resolverOptions,
    String style,
    @Nullable Path baseDir
) {

    /**
     * The package used when none is configured.
     */
    public static final String DEFAULT_PACKAGE = "graphql.server";

    /**
     * The style of records, sealed interfaces and enums.
     */
    public static final String DEFAULT_STYLE = "records";

    /**
     * The Java types of the scalars that the runtime binds without configuration.
     */
    public static final Map<String, String> DEFAULT_SCALARS = Map.ofEntries(
        Map.entry("ID", "java.lang.String"),
        Map.entry("String", "java.lang.String"),
        Map.entry("Int", "int"),
        Map.entry("Float", "double"),
        Map.entry("Boolean", "boolean"),
        Map.entry("Long", "long"),
        Map.entry("BigInteger", "java.math.BigInteger"),
        Map.entry("BigDecimal", "java.math.BigDecimal"),
        Map.entry("Date", "java.time.LocalDate"),
        Map.entry("Time", "java.time.OffsetTime"),
        Map.entry("LocalDateTime", "java.time.LocalDateTime"),
        Map.entry("DateTime", "java.time.OffsetDateTime"),
        Map.entry("Upload", "io.micronaut.http.multipart.CompletedFileUpload"));

    /**
     * Copies the collections, and checks the names.
     */
    public ServerGeneratorConfig {
        schemaSources = List.copyOf(schemaSources);
        if (!SourceVersion.isName(packageName)) {
            throw new IllegalArgumentException("Invalid package name for the generated GraphQL server: " + packageName);
        }
        if (!SourceVersion.isIdentifier("Type" + typeSuffix)) {
            throw new IllegalArgumentException("Invalid suffix for the generated GraphQL types: " + typeSuffix);
        }
        new TreeMap<>(scalars).forEach((scalar, javaType) -> {
            if (JavaNames.box(javaType).equals(javaType) && !JavaNames.isQualified(javaType)) {
                throw new IllegalArgumentException("Invalid Java type of --scalar " + scalar + ": " + javaType
                    + ". Expected a primitive, or the qualified name of a class without type arguments");
            }
        });
        new TreeMap<>(typeMappings).forEach((type, javaType) -> {
            if (!JavaNames.isQualified(javaType)) {
                throw new IllegalArgumentException("Invalid class of --type-mapping " + type + ": " + javaType
                    + ". Expected the qualified name of a class without type arguments");
            }
        });
        scalars = Map.copyOf(scalars);
        typeMappings = Map.copyOf(typeMappings);
        resolverFields = selectors("--resolver-field", resolverFields);
        resolverDirectives = Set.copyOf(resolverDirectives);
        inputValueFields = selectors("--input-value-field", inputValueFields);
        Map<ResolverOption, Map<String, Boolean>> options = new EnumMap<>(ResolverOption.class);
        resolverOptions.forEach((option, patterns) -> {
            for (String pattern : new TreeSet<>(patterns.keySet())) {
                if (!pattern.matches("\\*|\\w+\\.(\\w+|\\*)")) {
                    throw new IllegalArgumentException("Invalid " + option.flag() + ", expected <Type>.<field>, <Type>.* or *: " + pattern);
                }
            }
            options.put(option, Map.copyOf(patterns));
        });
        resolverOptions = Collections.unmodifiableMap(options);
    }

    /**
     * What can be chosen for the signature of a resolver method, per field.
     */
    public enum ResolverOption {
        /**
         * The value is delivered later: the method returns a {@code CompletionStage}. Not for subscriptions.
         */
        ASYNC("--async"),
        /**
         * The value can come with errors: a {@code DataFetcherResult}, for a list one per item. Not for subscriptions.
         */
        PARTIAL_ERRORS("--partial-errors"),
        /**
         * A {@code @Batched} method, for a field of an object type.
         */
        BATCHED("--batched"),
        /**
         * The method takes the {@code DataFetchingEnvironment} last.
         */
        ENVIRONMENT("--environment"),
        /**
         * No method is generated: the application writes the resolver.
         */
        HAND_WRITTEN("--hand-written");

        private final String flag;

        ResolverOption(String flag) {
            this.flag = flag;
        }

        /**
         * @return the option of the command line
         */
        public String flag() {
            return flag;
        }
    }

    /**
     * Parses the resolver options as the command line and the build plugins take them.
     *
     * @param values for each option its values, {@code <pattern>[=true|false]}, where a pattern without a value turns the
     *               option on
     * @return the {@link #resolverOptions()}
     * @throws IllegalArgumentException if a value is invalid, or a pattern of an option has both values
     * @since 6.0.0
     */
    public static Map<ResolverOption, Map<String, Boolean>> parseResolverOptions(
            Map<ResolverOption, ? extends Collection<String>> values) {
        Map<ResolverOption, Map<String, Boolean>> options = new EnumMap<>(ResolverOption.class);
        values.forEach((option, patterns) -> {
            for (String value : patterns) {
                int equals = value.indexOf('=');
                String pattern = equals < 0 ? value : value.substring(0, equals);
                String applies = equals < 0 ? "true" : value.substring(equals + 1);
                if (!"true".equals(applies) && !"false".equals(applies)) {
                    throw new IllegalArgumentException("Invalid " + option.flag() + ", expected <pattern>[=true|false]: " + value);
                }
                Boolean previous = options.computeIfAbsent(option, key -> new LinkedHashMap<>())
                    .put(pattern, Boolean.parseBoolean(applies));
                if (previous != null && previous != Boolean.parseBoolean(applies)) {
                    throw new IllegalArgumentException("Contradicting values of " + option.flag() + " for " + pattern);
                }
            }
        });
        return options;
    }

    private static Set<String> selectors(String what, Set<String> selectors) {
        for (String selector : selectors) {
            if (!selector.matches("\\w+\\.(\\w+|\\*)")) {
                throw new IllegalArgumentException("Invalid " + what + ", expected <Type>.<field> or <Type>.*: " + selector);
            }
        }
        return Set.copyOf(selectors);
    }
}
