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

import io.micronaut.core.annotation.Experimental;
import io.micronaut.graphql.generator.GraphQLSourceException;
import io.micronaut.graphql.generator.server.ServerGenerator;
import io.micronaut.graphql.generator.server.ServerGeneratorConfig;
import io.micronaut.graphql.generator.server.ServerGeneratorConfig.ResolverOption;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import java.io.File;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Generates the Java types of a server from its schema, and the interfaces of its resolvers, and adds them to the
 * compile source roots. It reads {@code schemaFiles}, or else {@code schemaDirectory}, also when {@code codeFirst}
 * is set, because it runs before the compilation.
 *
 * <p>An execution owns its {@code outputDirectory}: it deletes the sources of a server that it does not write.</p>
 *
 * @since 6.0.0
 */
@Experimental
@Mojo(name = "generate-server", defaultPhase = LifecyclePhase.GENERATE_SOURCES, threadSafe = true)
public class GenerateServerMojo extends AbstractGraphQLMojo {

    /**
     * The package of the generation: the types are in its subpackage {@code model}, and the interfaces of the
     * resolvers in {@code resolver}.
     */
    @Parameter(property = "graphql.server.packageName", defaultValue = ServerGeneratorConfig.DEFAULT_PACKAGE)
    String packageName = ServerGeneratorConfig.DEFAULT_PACKAGE;

    /**
     * The Java types of scalars by scalar name, {@code Type.field} or {@code Type.field.argument}.
     */
    @Parameter
    Map<String, String> scalars = Map.of();

    /**
     * The classes of the application to use for types of the schema, by GraphQL name.
     */
    @Parameter
    Map<String, String> typeMappings = Map.of();

    /**
     * The suffix of the names of the generated types.
     */
    @Parameter(property = "graphql.server.typeSuffix")
    String typeSuffix;

    /**
     * The fields that a resolver method resolves: {@code Type.field} or {@code Type.*}.
     */
    @Parameter
    Set<String> resolverFields = Set.of();

    /**
     * The names of the schema directives that mark such fields.
     */
    @Parameter
    Set<String> resolverDirectives = Set.of();

    /**
     * The nullable input fields of the type {@code InputValue}: {@code Input.field} or {@code Input.*}.
     */
    @Parameter
    Set<String> inputValueFields = Set.of();

    /**
     * The fields whose value is delivered later, as a {@code CompletionStage}: {@code <pattern>[=true|false]}, where a pattern is
     * {@code Type.field}, {@code Type.*} or {@code *}.
     */
    @Parameter
    Set<String> async = Set.of();

    /**
     * The fields whose value can come with errors, as a {@code DataFetcherResult}: {@code <pattern>[=true|false]}, where a pattern is
     * {@code Type.field}, {@code Type.*} or {@code *}.
     */
    @Parameter
    Set<String> partialErrors = Set.of();

    /**
     * The fields that a {@code @Batched} method resolves: {@code <pattern>[=true|false]}, where a pattern is
     * {@code Type.field}, {@code Type.*} or {@code *}.
     */
    @Parameter
    Set<String> batched = Set.of();

    /**
     * The fields whose method takes the {@code DataFetchingEnvironment}: {@code <pattern>[=true|false]}, where a pattern is
     * {@code Type.field}, {@code Type.*} or {@code *}.
     */
    @Parameter
    Set<String> environment = Set.of();

    /**
     * The fields whose resolver the application writes, so that no method is generated: {@code <pattern>[=true|false]}, where a pattern is
     * {@code Type.field}, {@code Type.*} or {@code *}.
     */
    @Parameter
    Set<String> handWritten = Set.of();

    /**
     * The {@code SourceEmitter} style name.
     */
    @Parameter(property = "graphql.server.style", defaultValue = ServerGeneratorConfig.DEFAULT_STYLE)
    String style = ServerGeneratorConfig.DEFAULT_STYLE;

    /**
     * The directory of the generated sources.
     */
    @Parameter(property = "graphql.server.outputDirectory", defaultValue = "${project.build.directory}/generated-sources/graphql-server")
    File outputDirectory;

    /**
     * Generates the sources.
     *
     * @throws MojoFailureException if the schema or an option is invalid
     */
    @Override
    public void execute() throws MojoFailureException {
        if (skip) {
            getLog().info("Skipping the GraphQL server generation");
            return;
        }
        Path output = outputDirectory.toPath();
        List<Path> schema = schemaFiles != null && !schemaFiles.isEmpty() ? paths(schemaFiles) : List.of(schemaDirectory.toPath());
        // a configured file that does not exist fails the generation
        if ((schemaFiles == null || schemaFiles.isEmpty()) && !hasSchemaFiles(schema)) {
            List<Path> deleted = ServerGenerator.clean(output, List.of());
            getLog().warn("No GraphQL schema files in " + schemaDirectory + ", no server types are generated"
                + (deleted.isEmpty() ? "" : ", and the " + deleted.size() + " source file(s) generated before are deleted"));
            return;
        }
        ServerGenerator.Result result;
        try {
            result = ServerGenerator.generate(new ServerGeneratorConfig(schema, output, packageName,
                scalars == null ? Map.of() : scalars, typeMappings == null ? Map.of() : typeMappings,
                typeSuffix == null ? "" : typeSuffix, resolverFields == null ? Set.of() : resolverFields,
                resolverDirectives == null ? Set.of() : resolverDirectives,
                inputValueFields == null ? Set.of() : inputValueFields, resolverOptions(), style, baseDirectory()));
        } catch (GraphQLSourceException | IllegalArgumentException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }
        // the sources of another package generated before
        ServerGenerator.clean(output, result.files());
        result.warnings().forEach(warning -> getLog().warn(warning));
        project.addCompileSourceRoot(outputDirectory.getAbsolutePath());
        getLog().info("Generated " + result.files().size() + " GraphQL server source file(s) in " + outputDirectory);
    }

    private Map<ResolverOption, Map<String, Boolean>> resolverOptions() {
        Map<ResolverOption, Set<String>> values = new EnumMap<>(ResolverOption.class);
        values.put(ResolverOption.ASYNC, async == null ? Set.of() : async);
        values.put(ResolverOption.PARTIAL_ERRORS, partialErrors == null ? Set.of() : partialErrors);
        values.put(ResolverOption.BATCHED, batched == null ? Set.of() : batched);
        values.put(ResolverOption.ENVIRONMENT, environment == null ? Set.of() : environment);
        values.put(ResolverOption.HAND_WRITTEN, handWritten == null ? Set.of() : handWritten);
        return ServerGeneratorConfig.parseResolverOptions(values);
    }

    /**
     * @return the package of the generation
     */
    public String getPackageName() {
        return packageName;
    }

    /**
     * @return the Java types of scalars
     */
    public Map<String, String> getScalars() {
        return scalars;
    }

    /**
     * @return the classes used for types of the schema
     */
    public Map<String, String> getTypeMappings() {
        return typeMappings;
    }

    /**
     * @return the suffix of the generated types
     */
    public String getTypeSuffix() {
        return typeSuffix;
    }

    /**
     * @return the fields that a resolver method resolves
     */
    public Set<String> getResolverFields() {
        return resolverFields;
    }

    /**
     * @return the directives that mark such fields
     */
    public Set<String> getResolverDirectives() {
        return resolverDirectives;
    }

    /**
     * @return the input fields of the type InputValue
     */
    public Set<String> getInputValueFields() {
        return inputValueFields;
    }

    /**
     * @return the fields whose value is delivered later, as a {@code CompletionStage}
     */
    public Set<String> getAsync() {
        return async;
    }

    /**
     * @return the fields whose value can come with errors, as a {@code DataFetcherResult}
     */
    public Set<String> getPartialErrors() {
        return partialErrors;
    }

    /**
     * @return the fields that a {@code @Batched} method resolves
     */
    public Set<String> getBatched() {
        return batched;
    }

    /**
     * @return the fields whose method takes the {@code DataFetchingEnvironment}
     */
    public Set<String> getEnvironment() {
        return environment;
    }

    /**
     * @return the fields whose resolver the application writes, so that no method is generated
     */
    public Set<String> getHandWritten() {
        return handWritten;
    }

    /**
     * @return the style name
     */
    public String getStyle() {
        return style;
    }

    /**
     * @return the directory of the generated sources
     */
    public File getOutputDirectory() {
        return outputDirectory;
    }
}
