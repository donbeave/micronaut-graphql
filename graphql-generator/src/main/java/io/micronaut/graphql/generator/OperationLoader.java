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

import graphql.language.Definition;
import graphql.language.Document;
import graphql.language.OperationDefinition;
import graphql.language.VariableDefinition;
import graphql.parser.InvalidSyntaxException;
import graphql.parser.MultiSourceReader;
import graphql.parser.Parser;
import graphql.parser.ParserEnvironment;
import graphql.parser.ParserOptions;
import graphql.schema.GraphQLInputObjectField;
import graphql.schema.GraphQLInputObjectType;
import graphql.schema.GraphQLScalarType;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLType;
import graphql.schema.GraphQLTypeUtil;
import graphql.schema.idl.TypeInfo;
import graphql.validation.OperationValidationRule;
import graphql.validation.Validator;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Loads client operation documents. The definitions of all the files form one document, as with other
 * GraphQL client tooling, so a fragment declared in one file can be used in another and operation names
 * must be unique across files.
 *
 * @since 6.0.0
 */
public final class OperationLoader {

    private static final ParserOptions OPERATION_OPTIONS = ParserOptions.getDefaultSdlParserOptions()
        .transform(builder -> builder.captureSourceLocation(true));

    private OperationLoader() {
    }

    /**
     * Parses operation documents and the documents of directories.
     *
     * @param sources the files and directories
     * @param baseDir the directory to show paths relative to, or {@code null} for absolute paths
     * @return the result, with the merged document when there are no syntax errors
     */
    public static Result load(Collection<Path> sources, @Nullable Path baseDir) {
        List<Path> files = SourceFiles.expand(sources, SourceFiles.OPERATION_EXTENSIONS);
        List<Problem> problems = new ArrayList<>();
        List<Definition> definitions = new ArrayList<>();
        for (Path file : files) {
            String name = SourceFiles.displayName(file, baseDir);
            String content = SourceFiles.read(file);
            if (content.isBlank()) {
                continue;
            }
            try {
                Document document = Parser.parse(ParserEnvironment.newParserEnvironment()
                    .document(MultiSourceReader.newMultiSourceReader().string(content, name).trackData(false).build())
                    .parserOptions(OPERATION_OPTIONS)
                    .locale(Locale.ENGLISH)
                    .build());
                definitions.addAll(document.getDefinitions());
            } catch (InvalidSyntaxException e) {
                problems.add(Problem.of(e.getLocation(), name, e.getMessage()));
            }
        }
        Document document = problems.isEmpty() ? Document.newDocument().definitions(definitions).build() : null;
        return new Result(document, files, problems);
    }

    /**
     * Validates operations against a schema: with the validation rules of the GraphQL specification, and for what
     * the generated client cannot have, an operation without a name and a variable that takes an {@code Upload}.
     * A fragment that no operation uses is only a warning, as it is in no document that the client sends.
     *
     * @param schema   the schema
     * @param document the operations
     * @return the problems and warnings found
     */
    public static Validation validate(GraphQLSchema schema, Document document) {
        if (document.getDefinitions().isEmpty()) {
            return new Validation(List.of(), List.of(), List.of());
        }
        List<Problem> unsupported = new ArrayList<>();
        for (OperationDefinition operation : document.getDefinitionsOfType(OperationDefinition.class)) {
            if (operation.getName() == null) {
                unsupported.add(Problem.of(operation.getSourceLocation(), null,
                    "Anonymous operation: client generation needs a name for each operation"));
            }
            operation.getVariableDefinitions().forEach(variable -> findUpload(schema, operation, variable, unsupported));
        }
        return new Validation(
            check(schema, document, rule -> rule != OperationValidationRule.NO_UNUSED_FRAGMENTS),
            unsupported,
            check(schema, document, rule -> rule == OperationValidationRule.NO_UNUSED_FRAGMENTS));
    }

    private static List<Problem> check(GraphQLSchema schema, Document document, Predicate<OperationValidationRule> rules) {
        return new Validator().validateDocument(schema, document, rules, Locale.ENGLISH).stream()
            .flatMap(error -> Problem.of(error, null).stream())
            .toList();
    }

    private static void findUpload(GraphQLSchema schema, OperationDefinition operation, VariableDefinition variable,
                                   List<Problem> problems) {
        // null for a type that the schema does not have, which the specification rules report
        GraphQLType type = schema.getType(TypeInfo.typeInfo(variable.getType()).getName());
        Set<String> fields = new LinkedHashSet<>();
        if (type instanceof GraphQLInputObjectType input) {
            findUploadFields(input, new HashSet<>(), fields);
        }
        if (fields.isEmpty() && !isUpload(type)) {
            return;
        }
        problems.add(Problem.of(variable.getSourceLocation(), null, "The variable $" + variable.getName() + " of "
            + (operation.getName() == null ? "an anonymous operation" : "the operation " + operation.getName())
            + " takes an Upload" + (fields.isEmpty() ? "" : " in " + String.join(", ", fields))
            + ", but the generated client does not support uploads: its records are the JSON of a request. Send the file"
            + " in a multipart request with an HTTP client. To leave this operation out of the client, move it out of the"
            + " operation sources, or into a file that does not end in "
            + String.join(" or ", SourceFiles.OPERATION_EXTENSIONS)));
    }

    private static void findUploadFields(GraphQLInputObjectType input, Set<String> visited, Set<String> fields) {
        if (!visited.add(input.getName())) {
            return;
        }
        for (GraphQLInputObjectField field : input.getFieldDefinitions()) {
            GraphQLType type = GraphQLTypeUtil.unwrapAll(field.getType());
            if (type instanceof GraphQLInputObjectType nested) {
                findUploadFields(nested, visited, fields);
            } else if (isUpload(type)) {
                fields.add(input.getName() + "." + field.getName());
            }
        }
    }

    private static boolean isUpload(@Nullable GraphQLType type) {
        return type instanceof GraphQLScalarType scalar && "Upload".equals(scalar.getName());
    }

    /**
     * The result of loading operations.
     *
     * @param document the definitions of all the files, or {@code null} if there are syntax errors
     * @param files    the operation files that were read
     * @param problems the syntax errors found
     */
    public record Result(@Nullable Document document, List<Path> files, List<Problem> problems) {
    }

    /**
     * The result of validating operations.
     *
     * @param invalid     the errors of the validation rules of the GraphQL specification
     * @param unsupported what the generated client cannot have: anonymous operations and uploads
     * @param warnings    what does not keep the client from being generated: unused fragments
     */
    public record Validation(List<Problem> invalid, List<Problem> unsupported, List<Problem> warnings) {

        /**
         * @return the problems that keep the client from being generated, the invalid and the unsupported ones
         */
        public List<Problem> problems() {
            return Stream.concat(invalid.stream(), unsupported.stream()).toList();
        }
    }
}
