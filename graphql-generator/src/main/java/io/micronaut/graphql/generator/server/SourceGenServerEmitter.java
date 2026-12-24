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

import io.micronaut.graphql.generator.JavaText;
import io.micronaut.graphql.generator.model.EnumModel;
import io.micronaut.graphql.generator.model.EnumModel.EnumValueModel;
import io.micronaut.graphql.generator.model.FieldModel;
import io.micronaut.graphql.generator.model.GeneratorModel;
import io.micronaut.graphql.generator.model.InputFieldModel;
import io.micronaut.graphql.generator.model.InputFieldModel.Presence;
import io.micronaut.graphql.generator.model.InputModel;
import io.micronaut.graphql.generator.model.ServerModel;
import io.micronaut.graphql.generator.model.ServerModel.AbstractModel;
import io.micronaut.graphql.generator.model.ServerModel.ContractModel;
import io.micronaut.graphql.generator.model.ServerModel.ObjectModel;
import io.micronaut.graphql.generator.model.ServerModel.ResolverModel;
import io.micronaut.graphql.generator.model.ServerModel.ResolverShape;
import io.micronaut.graphql.generator.model.SourceEmitter;
import io.micronaut.graphql.generator.model.SourceFile;
import io.micronaut.graphql.generator.model.SourceTarget;
import io.micronaut.graphql.generator.model.TypeRef;
import io.micronaut.sourcegen.JavaPoetSourceGenerator;
import io.micronaut.sourcegen.model.AnnotationDef;
import io.micronaut.sourcegen.model.ClassTypeDef;
import io.micronaut.sourcegen.model.EnumDef;
import io.micronaut.sourcegen.model.InterfaceDef;
import io.micronaut.sourcegen.model.MethodDef;
import io.micronaut.sourcegen.model.ObjectDef;
import io.micronaut.sourcegen.model.ParameterDef;
import io.micronaut.sourcegen.model.PropertyDef;
import io.micronaut.sourcegen.model.RecordDef;
import io.micronaut.sourcegen.model.TypeDef;
import org.jspecify.annotations.Nullable;

import javax.lang.model.element.Modifier;
import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Writes the Java types of a server as records, sealed interfaces and enums, and its contracts as interfaces, with Micronaut SourceGen.
 */
final class SourceGenServerEmitter implements SourceEmitter {

    private static final String ANNOTATIONS = "io.micronaut.graphql.annotation.";
    private static final String GRAPHQL_NAME = ANNOTATIONS + "GraphQLName";
    private static final ClassTypeDef PUBLISHER = ClassTypeDef.of("org.reactivestreams.Publisher");
    private static final ClassTypeDef COMPLETION_STAGE = ClassTypeDef.of("java.util.concurrent.CompletionStage");
    private static final ClassTypeDef DATA_FETCHER_RESULT = ClassTypeDef.of("graphql.execution.DataFetcherResult");
    private static final ClassTypeDef ENVIRONMENT = ClassTypeDef.of("graphql.schema.DataFetchingEnvironment");
    private static final ClassTypeDef INPUT_VALUE = ClassTypeDef.of("io.micronaut.graphql.InputValue");
    private static final AnnotationDef INTROSPECTED = annotation("io.micronaut.core.annotation.Introspected");
    private static final AnnotationDef NULLABLE = annotation("org.jspecify.annotations.Nullable");

    private final JavaPoetSourceGenerator generator = new JavaPoetSourceGenerator();

    @Override
    public String name() {
        return ServerGeneratorConfig.DEFAULT_STYLE;
    }

    @Override
    public SourceTarget target() {
        return SourceTarget.SERVER;
    }

    @Override
    public List<SourceFile> emit(GeneratorModel model) {
        ServerModel server = model.server();
        if (server == null) {
            throw new IllegalArgumentException("The style " + name() + " writes the sources of a server");
        }
        String packageName = model.packageName();
        List<SourceFile> files = new ArrayList<>();
        files.add(new SourceFile(packageName, "package-info.java", JavaText.nullMarkedPackage(packageName)));
        model.enums().forEach(type -> files.add(file(packageName, type.javaName(), enumSource(packageName, type))));
        model.inputs().forEach(type -> files.add(file(packageName, type.javaName(), inputSource(packageName, type))));
        server.objects().forEach(type -> files.add(file(packageName, type.javaName(), objectSource(packageName, type))));
        Set<String> sealedTypes = server.abstracts().stream().map(type -> packageName + "." + type.javaName()).collect(Collectors.toSet());
        server.abstracts().forEach(type -> files.add(file(packageName, type.javaName(), abstractSource(packageName, type, sealedTypes))));
        server.contracts().stream().map(ContractModel::packageName).distinct()
            .forEach(name -> files.add(new SourceFile(name, "package-info.java", JavaText.nullMarkedPackage(name))));
        server.contracts().forEach(contract -> files.add(file(contract.packageName(), contract.javaName(), contractSource(contract))));
        return files;
    }

    private static SourceFile file(String packageName, String javaName, String content) {
        return new SourceFile(packageName, javaName + ".java", content);
    }

    private String enumSource(String packageName, EnumModel type) {
        EnumDef.EnumDefBuilder builder = EnumDef.builder(packageName + "." + type.javaName())
            .addModifiers(Modifier.PUBLIC)
            .addAnnotations(graphQLName(type.javaName(), type.graphQLName()))
            .addJavadoc(javadoc(type.description(), type.graphQLName(), "enum"));
        for (EnumValueModel value : type.values()) {
            EnumDef.EnumConstantDefBuilder constant = EnumDef.EnumConstantDef.builder(value.javaName());
            if (value.description() != null) {
                constant.addJavadoc(JavaText.escapeJavadoc(value.description()));
            }
            builder.addEnumConstant(constant.build());
        }
        String source = render(builder.build());
        for (EnumValueModel value : type.values()) {
            if (!value.javaName().equals(value.graphQLName())) {
                source = JavaText.annotateEnumConstant(source, value.javaName(),
                    "@" + GRAPHQL_NAME + "(" + JavaText.literal(value.graphQLName()) + ")");
            }
        }
        return source;
    }

    private String inputSource(String packageName, InputModel type) {
        RecordDef.RecordDefBuilder builder = recordBuilder(packageName, type.javaName(), type.graphQLName(), type.description(), "input",
            type.fields().stream().map(InputFieldModel::field).toList());
        for (InputFieldModel input : type.fields()) {
            TypeRef fieldType = input.field().type();
            builder.addProperty(component(input.field(), input.presence() == Presence.OMITTABLE
                ? TypeDef.parameterized(INPUT_VALUE, nonNullTypeDef(fieldType)) : typeDef(fieldType)));
        }
        return render(builder.build());
    }

    private String objectSource(String packageName, ObjectModel type) {
        RecordDef.RecordDefBuilder builder = recordBuilder(packageName, type.javaName(), type.graphQLName(), type.description(), "type",
            type.fields());
        type.supertypes().forEach(supertype -> builder.addSuperinterface(ClassTypeDef.of(supertype)));
        type.fields().forEach(field -> builder.addProperty(component(field, typeDef(field.type()))));
        return render(builder.build());
    }

    private static RecordDef.RecordDefBuilder recordBuilder(String packageName, String javaName, String graphQLName,
                                                            @Nullable String description, String kind, List<FieldModel> components) {
        String params = params(components);
        return RecordDef.builder(packageName + "." + javaName)
            .addModifiers(Modifier.PUBLIC)
            .addAnnotation(INTROSPECTED)
            .addAnnotations(graphQLName(javaName, graphQLName))
            .addJavadoc(javadoc(description, graphQLName, kind) + (params.isEmpty() ? "" : "\n\n" + params));
    }

    private static String params(List<FieldModel> fields) {
        return fields.stream().filter(field -> field.description() != null)
            .map(field -> JavaText.param(field.javaName(), field.description())).collect(Collectors.joining("\n"));
    }

    private static PropertyDef component(FieldModel field, TypeDef type) {
        return PropertyDef.builder(field.javaName())
            .ofType(type)
            .addAnnotations(graphQLName(field.javaName(), field.graphQLName()))
            .build();
    }

    private String abstractSource(String packageName, AbstractModel type, Set<String> sealedTypes) {
        InterfaceDef.InterfaceDefBuilder builder = InterfaceDef.builder(packageName + "." + type.javaName())
            .addModifiers(Modifier.PUBLIC)
            .addAnnotations(graphQLName(type.javaName(), type.graphQLName()))
            .addJavadoc(javadoc(type.description(), type.graphQLName(), type.union() ? "union" : "interface"));
        type.supertypes().forEach(supertype -> builder.addSuperinterface(ClassTypeDef.of(supertype)));
        for (FieldModel field : type.fields()) {
            MethodDef.MethodDefBuilder accessor = MethodDef.builder(field.javaName())
                .addModifiers(Modifier.PUBLIC, Modifier.ABSTRACT)
                .returns(typeDef(field.type()));
            if (field.description() != null) {
                // the Javadoc of a method is a format to SourceGen, that of a type is not
                accessor.addJavadoc(JavaText.javadoc(field.description()));
            }
            builder.addMethod(accessor.build());
        }
        if (!type.subtypes().isEmpty()) {
            return permits(render(builder.addModifiers(Modifier.SEALED).build()), type.subtypes());
        }
        // a sealed interface needs a subtype, and one that extends a sealed interface, not a class of the application, has to say that it is not sealed
        return render(type.supertypes().stream().noneMatch(sealedTypes::contains) ? builder.build() : builder.addModifiers(Modifier.NON_SEALED).build());
    }

    /**
     * Adds the {@code permits} clause, which Micronaut SourceGen 2.2.4 cannot write.
     */
    private static String permits(String source, List<String> subtypes) {
        int brace = source.indexOf('{', source.indexOf("\npublic sealed interface "));
        return source.substring(0, brace).stripTrailing() + " permits " + String.join(", ", subtypes) + " " + source.substring(brace);
    }

    private String contractSource(ContractModel contract) {
        ResolverModel first = contract.resolvers().getFirst();
        InterfaceDef.InterfaceDefBuilder builder = InterfaceDef.builder(contract.packageName() + "." + contract.javaName())
            .addModifiers(Modifier.PUBLIC)
            .addJavadoc(first.root() == null
                ? "The resolvers of the fields of {@code " + contract.graphQLType() + "}."
                : "The resolver of {@code " + contract.graphQLType() + "." + first.field().graphQLName() + "}.");
        contract.resolvers().forEach(resolver -> builder.addMethod(resolverMethod(contract.source(), resolver)));
        return render(builder.build());
    }

    private static MethodDef resolverMethod(@Nullable TypeRef source, ResolverModel resolver) {
        FieldModel field = resolver.field();
        AnnotationDef.AnnotationDefBuilder annotation = AnnotationDef.builder(ClassTypeDef.of(ANNOTATIONS + switch (resolver.root()) {
            case QUERY -> "Query";
            case MUTATION -> "Mutation";
            case SUBSCRIPTION -> "Subscription";
            case null -> "Field";
        }));
        if (!field.javaName().equals(field.graphQLName())) {
            annotation.addMember("value", field.graphQLName());
        }
        ResolverShape shape = resolver.shape();
        TypeDef result = shape.partialErrors() ? withErrors(field.type()) : typeDef(field.type());
        if (shape.batched()) {
            result = TypeDef.parameterized(ClassTypeDef.of(Map.class), typeDef(Objects.requireNonNull(source)), result);
        }
        MethodDef.MethodDefBuilder method = MethodDef.builder(field.javaName())
            .addModifiers(Modifier.PUBLIC, Modifier.ABSTRACT)
            .addAnnotation(annotation.build())
            .returns(switch (shape.delivery()) {
                case VALUE -> result;
                case ASYNC -> TypeDef.parameterized(COMPLETION_STAGE, result);
                case STREAM -> TypeDef.parameterized(PUBLISHER, result);
            });
        if (shape.batched()) {
            method.addAnnotation(annotation(ANNOTATIONS + "Batched"));
        }
        String javadoc = Stream.of(field.description() == null ? "" : JavaText.escapeJavadoc(field.description()),
                params(resolver.arguments().stream().map(InputFieldModel::field).toList()))
            .filter(text -> !text.isEmpty()).collect(Collectors.joining("\n\n"));
        if (!javadoc.isEmpty()) {
            // the Javadoc of a method is a format to SourceGen, that of a type is not
            method.addJavadoc(JavaText.escapeForJavaPoet(javadoc));
        }
        if (source != null) {
            method.addParameter(ParameterDef.builder(parameterName(resolver, shape.batched() ? "sources" : "source"),
                    shape.batched() ? TypeDef.parameterized(ClassTypeDef.of(List.class), typeDef(source)) : typeDef(source))
                .addAnnotation(annotation(ANNOTATIONS + "Source")).build());
        }
        for (InputFieldModel argument : resolver.arguments()) {
            // always with the name, so that neither the compiler option -parameters nor the implementation matters
            method.addParameter(ParameterDef.builder(argument.field().javaName(), typeDef(argument.field().type()))
                .addAnnotation(AnnotationDef.builder(ClassTypeDef.of(ANNOTATIONS + "Argument"))
                    .addMember("value", argument.field().graphQLName()).build())
                .build());
        }
        if (shape.environment()) {
            method.addParameter(ParameterDef.builder(parameterName(resolver, "environment"), ENVIRONMENT).build());
        }
        return method.build();
    }

    /**
     * @return the name, with underscores if an argument has it
     */
    private static String parameterName(ResolverModel resolver, String name) {
        String free = name;
        while (isArgument(resolver, free)) {
            free += "_";
        }
        return free;
    }

    private static boolean isArgument(ResolverModel resolver, String name) {
        return resolver.arguments().stream().anyMatch(argument -> argument.field().javaName().equals(name));
    }

    /**
     * @return the type of a value that comes with errors: the items of a list each have their own
     */
    private static TypeDef withErrors(TypeRef type) {
        if (type instanceof TypeRef.ListRef list) {
            TypeDef items = TypeDef.parameterized(ClassTypeDef.of(List.class), withErrors(list.element()));
            return list.nullable() ? items.annotated(NULLABLE) : items;
        }
        return TypeDef.parameterized(DATA_FETCHER_RESULT, typeDef(type));
    }

    private static TypeDef typeDef(TypeRef type) {
        boolean nullable = switch (type) {
            case TypeRef.Primitive ignored -> false;
            case TypeRef.ClassRef classRef -> classRef.nullable();
            case TypeRef.ListRef list -> list.nullable();
        };
        return nullable ? nonNullTypeDef(type).annotated(NULLABLE) : nonNullTypeDef(type);
    }

    private static TypeDef nonNullTypeDef(TypeRef type) {
        return switch (type) {
            case TypeRef.Primitive primitive -> TypeDef.primitive(primitive.name());
            case TypeRef.ClassRef classRef -> ClassTypeDef.of(classRef.qualifiedName(), classRef.nested());
            case TypeRef.ListRef list -> TypeDef.parameterized(ClassTypeDef.of(List.class), typeDef(list.element()));
        };
    }

    private static AnnotationDef annotation(String name) {
        return AnnotationDef.builder(ClassTypeDef.of(name)).build();
    }

    /**
     * @return the annotation that gives a type or member its GraphQL name, if the Java name differs
     */
    private static List<AnnotationDef> graphQLName(String javaName, String graphQLName) {
        return javaName.equals(graphQLName) ? List.of()
            : List.of(AnnotationDef.builder(ClassTypeDef.of(GRAPHQL_NAME)).addMember("value", graphQLName).build());
    }

    private static String javadoc(@Nullable String description, String graphQLName, String kind) {
        return JavaText.escapeJavadoc(description == null ? "The {@code " + graphQLName + "} " + kind + "." : description);
    }

    private String render(ObjectDef type) {
        StringWriter writer = new StringWriter();
        try {
            generator.write(type, writer);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to emit source for " + type.getSimpleName(), e);
        }
        return writer.toString();
    }
}
