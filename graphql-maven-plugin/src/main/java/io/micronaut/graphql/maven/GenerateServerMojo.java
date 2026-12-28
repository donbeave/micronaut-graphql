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

import io.micronaut.graphql.generator.GraphQLSourceException;
import io.micronaut.graphql.generator.server.ServerGenerator;
import io.micronaut.graphql.generator.server.ServerGeneratorConfig;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Generates the Java types of a server from its schema, and the interfaces of its resolvers, and adds them to the
 * compile source roots. It reads the schema of {@code schemaFiles} or {@code schemaDirectory}, even in code-first
 * projects, because it runs before the compilation. Without {@code packageName} it generates nothing and deletes the
 * sources it generated before, which would otherwise be compiled if it shares its output directory with another
 * generation.
 *
 * <p>Executions may share an output directory when each generates its own package. An execution deletes
 * only the sources it generated before, which it lists in a file of the output directory named after the
 * execution, and keeps those that the list of another execution names.</p>
 *
 * @since 6.0.0
 */
@Mojo(name = "generate-server", defaultPhase = LifecyclePhase.GENERATE_SOURCES, threadSafe = true,
    requiresDependencyResolution = ResolutionScope.COMPILE)
public class GenerateServerMojo extends AbstractGraphQLMojo {

    /**
     * The package of the generated types and resolver interfaces. It has no default: without it, nothing is generated.
     */
    @Parameter(property = "graphql.serverPackageName")
    @Nullable String packageName;

    /**
     * The Java types of scalars by scalar name, overriding classpath
     * {@code META-INF/micronaut/graphql/scalars.properties} descriptors and the types of the built-in scalars.
     */
    @Parameter
    Map<String, String> scalars = Map.of();

    /**
     * The qualified names of the classes of the application that stand for types of the schema, by GraphQL name;
     * these types are not generated.
     */
    @Parameter
    Map<String, String> typeMappings = Map.of();

    /**
     * The fields without arguments that a resolver method resolves, as {@code Type.field}, so that the record of the
     * type lacks them.
     */
    @Parameter
    Set<String> resolverFields = Set.of();

    /**
     * The directory of the generated sources.
     */
    @Parameter(property = "graphql.serverOutputDirectory", defaultValue = "${project.build.directory}/generated-sources/graphql-server")
    File outputDirectory;

    /**
     * The execution, whose id names the list of the sources it generated.
     */
    @Parameter(defaultValue = "${mojoExecution}", readonly = true)
    MojoExecution mojoExecution;

    /**
     * Generates the sources.
     *
     * @throws MojoFailureException if the schema or the options are invalid
     */
    @Override
    public void execute() throws MojoFailureException {
        if (skip) {
            getLog().info("Skipping the GraphQL server generation");
            return;
        }
        GeneratedList generatedList = new GeneratedList(outputDirectory.toPath(), "server", mojoExecution);
        List<Path> previous = generatedList.read();
        List<Path> otherExecutions = generatedList.otherExecutions();
        if (packageName == null) {
            delete(generatedList, previous, otherExecutions, "No packageName, skipping the GraphQL server generation");
            return;
        }
        List<Path> schema = paths(schemaFiles);
        if (schema.isEmpty()) {
            schema = List.of(schemaDirectory.toPath());
            // a configured file that does not exist fails the generation, while a project may have no schema yet
            if (!hasSchemaFiles(schema)) {
                delete(generatedList, previous, otherExecutions,
                    "No GraphQL schema files in " + schemaDirectory + ", no server types are generated");
                return;
            }
        }
        List<Path> files;
        try {
            files = ServerGenerator.generate(new ServerGeneratorConfig(schema, outputDirectory.toPath(), packageName,
                scalars == null ? Map.of() : scalars, typeMappings == null ? Map.of() : typeMappings,
                resolverFields == null ? Set.of() : resolverFields, baseDirectory()), loadProjectScalars());
        } catch (GraphQLSourceException | IllegalArgumentException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }
        // the sources this execution generated before in another package, unless another execution generates them now
        List<Path> keep = new ArrayList<>(files);
        keep.addAll(otherExecutions);
        ServerGenerator.clean(previous, keep);
        generatedList.write(files);
        project.addCompileSourceRoot(outputDirectory.getAbsolutePath());
        getLog().info("Generated " + files.size() + " GraphQL server source file(s) in " + outputDirectory);
    }

    private void delete(GeneratedList generatedList, List<Path> previous, List<Path> otherExecutions, String reason) {
        List<Path> deleted = ServerGenerator.clean(previous, otherExecutions);
        generatedList.delete();
        getLog().warn(reason + (deleted.isEmpty() ? "" : " and deleting the " + deleted.size() + " source file(s) generated before"));
    }

    /**
     * @return the package of the generated types and resolver interfaces, or {@code null}
     */
    public @Nullable String getPackageName() {
        return packageName;
    }

    /**
     * @return the Java types of scalars by scalar name
     */
    public Map<String, String> getScalars() {
        return scalars;
    }

    /**
     * @return the classes of the application that stand for types of the schema, by GraphQL name
     */
    public Map<String, String> getTypeMappings() {
        return typeMappings;
    }

    /**
     * @return the fields without arguments that a resolver method resolves, as {@code Type.field}
     */
    public Set<String> getResolverFields() {
        return resolverFields;
    }

    /**
     * @return the directory of the generated sources
     */
    public File getOutputDirectory() {
        return outputDirectory;
    }
}
