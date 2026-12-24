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
package io.micronaut.graphql.generator.client;

import graphql.Scalars;
import graphql.introspection.Introspection;
import graphql.language.AstPrinter;
import graphql.language.BooleanValue;
import graphql.language.Definition;
import graphql.language.Directive;
import graphql.language.Document;
import graphql.language.Field;
import graphql.language.FragmentDefinition;
import graphql.language.FragmentSpread;
import graphql.language.InlineFragment;
import graphql.language.ListType;
import graphql.language.NonNullType;
import graphql.language.OperationDefinition;
import graphql.language.Selection;
import graphql.language.SelectionSet;
import graphql.language.SourceLocation;
import graphql.language.Type;
import graphql.language.TypeName;
import graphql.language.VariableDefinition;
import graphql.schema.GraphQLCompositeType;
import graphql.schema.GraphQLEnumType;
import graphql.schema.GraphQLEnumValueDefinition;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLFieldsContainer;
import graphql.schema.GraphQLInputObjectField;
import graphql.schema.GraphQLInputObjectType;
import graphql.schema.GraphQLInterfaceType;
import graphql.schema.GraphQLList;
import graphql.schema.GraphQLNamedType;
import graphql.schema.GraphQLNonNull;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLScalarType;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLType;
import graphql.schema.GraphQLTypeUtil;
import graphql.schema.GraphQLUnionType;
import io.micronaut.graphql.generator.GeneratedSources;
import io.micronaut.graphql.generator.GraphQLSourceException;
import io.micronaut.graphql.generator.JavaText;
import io.micronaut.graphql.generator.OperationLoader;
import io.micronaut.graphql.generator.Problem;
import io.micronaut.graphql.generator.SchemaLoader;
import io.micronaut.graphql.generator.model.ClientInterfaceModel;
import io.micronaut.graphql.generator.model.ClientModel;
import io.micronaut.graphql.generator.model.EnumModel;
import io.micronaut.graphql.generator.model.EnumModel.EnumValueModel;
import io.micronaut.graphql.generator.model.FieldModel;
import io.micronaut.graphql.generator.model.FragmentModel;
import io.micronaut.graphql.generator.model.GeneratorModel;
import io.micronaut.graphql.generator.model.InputFieldModel;
import io.micronaut.graphql.generator.model.InputFieldModel.Presence;
import io.micronaut.graphql.generator.model.InputModel;
import io.micronaut.graphql.generator.model.NullabilityMode;
import io.micronaut.graphql.generator.model.OperationKind;
import io.micronaut.graphql.generator.model.OperationModel;
import io.micronaut.graphql.generator.model.ResultKind;
import io.micronaut.graphql.generator.model.SelectionModel;
import io.micronaut.graphql.generator.model.SelectionModel.FragmentSpreadModel;
import io.micronaut.graphql.generator.model.SelectionModel.SelectedField;
import io.micronaut.graphql.generator.model.SourceEmitter;
import io.micronaut.graphql.generator.model.SourceFile;
import io.micronaut.graphql.generator.model.SourceTarget;
import io.micronaut.graphql.generator.model.TypeRef;
import org.jspecify.annotations.Nullable;

import javax.lang.model.SourceVersion;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Generates Java sources for GraphQL client operations.
 *
 * <p>The operations are lowered into an immutable {@link GeneratorModel} and rendered via the selected
 * {@link SourceEmitter} SPI implementation. The default one, {@link SourceGenClientEmitter}, backed by
 * Micronaut SourceGen, writes:</p>
 * <ul>
 *     <li>a record per operation named after the operation and its type ({@code query GetBook} becomes
 *     {@code GetBookQuery}) whose components are the root fields it selects</li>
 *     <li>a nested record per selection of an object, interface or union type, named after the field (or
 *     its alias); the fields selected by fragment spreads and inline fragments are flattened into it, so the
 *     ones of a fragment on a narrower type are nullable</li>
 *     <li>a nested {@code Variables} record when the operation declares variables</li>
 *     <li>{@code OPERATION_NAME} and {@code DOCUMENT} constants, the document holding the operation and the
 *     fragments it uses, ready to send</li>
 * </ul>
 * <p>Enums and input objects used by the operations become top-level types. The output is deterministic:
 * the same schema and operations always produce the same files.</p>
 *
 * @since 6.0.0
 */
public final class ClientGenerator {

    /**
     * The marker on the first line of the generated files. Files of the generated package that start with it,
     * whatever their extension, are deleted when a generation does not write them again, so that the sources of
     * removed operations do not linger. The same goes for a subpackage that the generation still writes to. The
     * files of a subpackage that it no longer writes to stay, as another generation may own them: the build plugins,
     * which know what they generated before, delete them, and other callers can use {@link #clean(Path, Collection)}.
     */
    public static final String GENERATED_MARKER = "// Generated by the Micronaut GraphQL client generator. Do not edit.";

    // contextual keywords that cannot name a type (JLS 3.9)
    static final Set<String> RESTRICTED_TYPE_NAMES = Set.of("permits", "record", "sealed", "var", "yield");
    private static final GeneratedSources SOURCES = new GeneratedSources(GENERATED_MARKER, "client",
        "rename the operation or type, move the file, or generate the client into another package");
    private static final String SERDEABLE = "Serdeable";
    private static final String GENERATION_FAILED = "Unable to generate the GraphQL client:";
    // a record component must not have the name of these methods of Object (JLS 8.10.1)
    private static final Set<String> FORBIDDEN_COMPONENTS = Set.of(
        "clone", "finalize", "getClass", "hashCode", "notify", "notifyAll", "toString", "wait"
    );
    // the java.lang types the generated sources refer to, which a generated type of the same name would shadow
    private static final Set<String> LANG_TYPES = Set.of("String", "Integer", "Double", "Boolean", "Object");
    private static final Set<String> JSPECIFY_ANNOTATIONS = Set.of("Nullable", "NullMarked");
    private static final Map<String, String> BOXES = Map.of(
        "boolean", "java.lang.Boolean",
        "byte", "java.lang.Byte",
        "short", "java.lang.Short",
        "char", "java.lang.Character",
        "int", "java.lang.Integer",
        "long", "java.lang.Long",
        "float", "java.lang.Float",
        "double", "java.lang.Double"
    );
    private static final Set<String> OPERATION_CONSTANTS = Set.of("OPERATION_NAME", "DOCUMENT");
    private static final String VARIABLES = "Variables";
    // the types that the client interface imports
    private static final Set<String> INTERFACE_IMPORTS = Set.of(
        "GraphQLClient", "GraphQLOperation", "GraphQLVariable", "Publisher", "CompletionStage");
    // the parameter slots of a method are at most 255 (JVMS 4.3.3), one of them this for a constructor
    private static final int MAX_CONSTRUCTOR_SLOTS = 254;
    // the first identifier of a qualified name, which a type of the same simple name obscures (JLS 6.4.2)
    private static final Pattern QUALIFIED_NAME_ROOT = Pattern.compile("(?<![\\w$.])([A-Za-z_$][\\w$]*)\\s*\\.");

    private final ClientGeneratorConfig config;
    private final GraphQLSchema schema;
    private final Map<String, FragmentDefinition> fragments;
    private final Map<String, String> classpathScalars;
    private final Set<String> reservedNames = new HashSet<>();
    // the Java names of the enums and input objects of the schema, by GraphQL name
    private final Map<String, String> typeNames = new TreeMap<>();
    private final Set<String> enums = new TreeSet<>();
    private final Set<String> inputs = new TreeSet<>();
    private final Set<String> warnings = new TreeSet<>();
    private final List<Problem> unmappedScalars = new ArrayList<>();
    private final Set<String> reportedUnmappedScalars = new HashSet<>();
    // an operation that the client cannot have is lowered all the same, to find its other problems
    private boolean unsupported;
    // the records whose canonical constructor would take more parameter slots than the JVM allows
    private final List<Problem> oversized = new ArrayList<>();

    private ClientGenerator(ClientGeneratorConfig config,
                            GraphQLSchema schema,
                            Map<String, FragmentDefinition> fragments,
                            Map<String, String> classpathScalars) {
        this.config = config;
        this.schema = schema;
        this.fragments = fragments;
        this.classpathScalars = classpathScalars;
        // simple names a nested record must not shadow
        reservedNames.addAll(List.of("String", "Integer", "Double", "Boolean", "Object", "List", SERDEABLE, VARIABLES));
        // the types that the sources import from other packages
        Set<String> imported = new HashSet<>();
        if (config.nullability() == NullabilityMode.JSPECIFY) {
            imported.addAll(JSPECIFY_ANNOTATIONS);
        }
        if (config.inputValues()) {
            imported.add("InputValue");
        }
        ClientGeneratorConfig.ClientInterface clientInterface = config.clientInterface();
        if (clientInterface != null) {
            imported.addAll(INTERFACE_IMPORTS);
            if (clientInterface.responses()) {
                imported.add("GraphQLResponse");
            }
        }
        reservedNames.addAll(imported);
        ClientGeneratorConfig.DEFAULT_SCALARS.values().forEach(reservedNames::add);
        classpathScalars.values().stream()
            .filter(type -> !type.contains("."))
            .map(type -> type.replaceAll("<.*", "").strip())
            .forEach(reservedNames::add);
        config.scalars().values().stream()
            .filter(type -> !type.contains("."))
            .map(type -> type.replaceAll("<.*", "").strip())
            .forEach(reservedNames::add);
        // the introspection enums included, such as __TypeKind, which an operation reaches through __schema
        List<String> generatedTypes = schema.getAllTypesAsList().stream()
            .filter(type -> type instanceof GraphQLEnumType || type instanceof GraphQLInputObjectType)
            .map(GraphQLNamedType::getName)
            .sorted()
            .toList();
        // the sources qualify java.lang, java.util, Serdeable, JsonProperty, JSpecify, scalar types and the
        // Variables of the package: a generated type named like the first identifier of one would make it unresolvable
        Set<String> qualifiedNameRoots = new HashSet<>(List.of("java", "io", "com"));
        if (config.nullability() == NullabilityMode.JSPECIFY) {
            qualifiedNameRoots.add("org");
        }
        qualifiedNameRoots.addAll(qualifiedNameRoots(config.packageName() + "."));
        Stream.concat(
                Stream.concat(ClientGeneratorConfig.DEFAULT_SCALARS.values().stream(), classpathScalars.values().stream()),
                config.scalars().values().stream())
            .forEach(type -> qualifiedNameRoots.addAll(qualifiedNameRoots(type)));
        reservedNames.addAll(qualifiedNameRoots);
        typeNames.putAll(escape(generatedTypes, name ->
            isReservedTypeName(name) || qualifiedNameRoots.contains(name) || imported.contains(name)));
        reservedNames.addAll(typeNames.values());
    }

    /**
     * Assigns a Java name to each GraphQL name: itself, or for a reserved word the name followed by as many
     * {@code _} as needed to differ from the other names, which keep their own, and from the reserved words.
     */
    private static Map<String, String> escape(List<String> names, Predicate<String> reserved) {
        Set<String> taken = new HashSet<>();
        names.stream().filter(name -> !reserved.test(name)).forEach(taken::add);
        Map<String, String> javaNames = new LinkedHashMap<>();
        for (String name : names) {
            String javaName = name;
            if (reserved.test(name)) {
                javaName = name + "_";
                while (reserved.test(javaName) || !taken.add(javaName)) {
                    javaName = javaName + "_";
                }
            }
            javaNames.put(name, javaName);
        }
        return javaNames;
    }

    /**
     * Generates the sources of the operations of a configuration.
     *
     * @param config the configuration
     * @return the result
     * @throws GraphQLSourceException if the schema or the operations are invalid
     */
    public static Result generate(ClientGeneratorConfig config) {
        SourceEmitter emitter = resolveEmitter(config.style());
        GraphQLSchema schema = SchemaLoader.loadOrFail(config.schemaSources(), config.baseDir());
        OperationLoader.Result loaded = OperationLoader.load(config.operationSources(), config.baseDir());
        if (loaded.document() == null) {
            throw new GraphQLSourceException("Invalid GraphQL operations:", loaded.problems());
        }
        Document document = loaded.document();
        OperationLoader.Validation validation = OperationLoader.validate(schema, document);
        // invalid operations cannot be lowered; the unsupported ones are reported with what lowering finds
        if (!validation.invalid().isEmpty()) {
            throw new GraphQLSourceException(withWarnings("Invalid GraphQL operations:",
                validation.warnings().stream().map(Problem::format).toList()), validation.problems());
        }
        List<OperationDefinition> operations = document.getDefinitionsOfType(OperationDefinition.class).stream()
            // the generation fails for an anonymous operation: a name lets it be lowered, to find its other problems
            .map(operation -> operation.getName() != null ? operation : operation.transform(builder -> builder.name("Anonymous")))
            .toList();
        Map<String, FragmentDefinition> fragments = new TreeMap<>();
        document.getDefinitionsOfType(FragmentDefinition.class).forEach(fragment -> fragments.put(fragment.getName(), fragment));
        Map<String, String> classpathScalars = loadClasspathScalars();
        return new ClientGenerator(config, schema, fragments, classpathScalars).generate(operations, validation, emitter);
    }

    private static Map<String, String> loadClasspathScalars() {
        Map<String, String> merged = new LinkedHashMap<>();
        ClassLoader ownLoader = ClientGenerator.class.getClassLoader();
        merged.putAll(ClientGeneratorConfig.loadClasspathScalars(ownLoader));
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        if (tccl != null && tccl != ownLoader) {
            ClientGeneratorConfig.loadClasspathScalars(tccl).forEach(merged::putIfAbsent);
        }
        return merged.isEmpty() ? Map.of() : Map.copyOf(merged);
    }

    private static SourceEmitter resolveEmitter(String style) {
        Map<String, SourceEmitter> available = new TreeMap<>();
        addEmitter(available, new SourceGenClientEmitter());
        ClassLoader ownLoader = ClientGenerator.class.getClassLoader();
        ServiceLoader.load(SourceEmitter.class, ownLoader).forEach(emitter -> addEmitter(available, emitter));
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        if (tccl != null && tccl != ownLoader) {
            ServiceLoader.load(SourceEmitter.class, tccl).forEach(emitter -> addEmitter(available, emitter));
        }
        SourceEmitter selected = available.get(style);
        if (selected == null) {
            throw new IllegalArgumentException("Unknown GraphQL client style '" + style
                + "'. Available styles: " + String.join(", ", available.keySet()));
        }
        return selected;
    }

    private static void addEmitter(Map<String, SourceEmitter> available, SourceEmitter emitter) {
        if (emitter.target() != SourceTarget.CLIENT) {
            return;
        }
        SourceEmitter other = available.put(emitter.name(), emitter);
        // both class loaders may find the same emitter
        if (other != null && !other.getClass().getName().equals(emitter.getClass().getName())) {
            throw new IllegalArgumentException("Two emitters write the GraphQL client style '" + emitter.name() + "': "
                + other.getClass().getName() + " and " + emitter.getClass().getName()
                + ". Rename one, or remove it from the classpath of the generator");
        }
    }

    private Result generate(List<OperationDefinition> operations, OperationLoader.Validation validation,
                            SourceEmitter emitter) {
        Map<String, OperationModel> operationModels = new TreeMap<>();
        List<Problem> problems = new ArrayList<>(validation.unsupported());
        unsupported = !validation.unsupported().isEmpty();
        validation.warnings().forEach(warning -> warnings.add(warning.format()));
        operations.stream()
            .sorted(Comparator.comparing(OperationDefinition::getName))
            .forEach(operation -> {
                String className = operationClassName(operation);
                if (reservedNames.contains(className) || operationModels.containsKey(className)) {
                    problems.add(Problem.of(operation.getSourceLocation(), null, "The class " + className
                        + " generated for the operation " + operation.getName() + " clashes with another generated type"));
                } else {
                    operationModels.put(className, lowerOperation(operation, className));
                }
            });
        // the default style writes no type for a fragment, so a problem that only such a type has is none of its users:
        // another generator collects those
        ClientGenerator fragmentGenerator = emitter instanceof SourceGenClientEmitter
            ? new ClientGenerator(config, schema, fragments, classpathScalars) : this;
        List<FragmentModel> fragmentModels = fragmentGenerator.lowerFragments(operations, operationModels.keySet());
        // inputs reach other inputs and enums: lower them until no new type is found
        Map<String, InputModel> inputModels = new TreeMap<>();
        Set<String> loweredInputs = new HashSet<>();
        while (!loweredInputs.containsAll(inputs)) {
            for (String input : new ArrayList<>(inputs)) {
                if (loweredInputs.add(input)) {
                    InputModel inputModel = lowerInput((GraphQLInputObjectType) schema.getType(input));
                    inputModels.put(inputModel.javaName(), inputModel);
                }
            }
        }
        Map<String, EnumModel> enumModels = new TreeMap<>();
        for (String enumName : enums) {
            EnumModel enumModel = lowerEnum((GraphQLEnumType) schema.getType(enumName));
            enumModels.put(enumModel.javaName(), enumModel);
        }
        ClientInterfaceModel clientInterface = lowerInterface(operations, operationModels, problems);
        problems.addAll(unmappedScalars);
        problems.addAll(oversized);
        failOnProblems(problems);

        List<SourceFile> sources = emitter.emit(new GeneratorModel(
            config.packageName(),
            config.serdeable(),
            config.nullability(),
            List.copyOf(enumModels.values()),
            List.copyOf(inputModels.values()),
            new ClientModel(List.copyOf(operationModels.values()), fragmentModels, clientInterface)
        ));
        try {
            return new Result(SOURCES.write(config.outputDirectory(), config.packageName(), config.style(), sources, config.baseDir()),
                List.copyOf(warnings));
        } catch (GraphQLSourceException e) {
            throw new GraphQLSourceException(withWarnings(GENERATION_FAILED, warnings), e.getProblems());
        }
    }

    /**
     * The methods of the client interface. An operation that selects one root field returns the value of that field,
     * which is what the client does without a path, and one that selects several returns the record of the data.
     */
    private @Nullable ClientInterfaceModel lowerInterface(List<OperationDefinition> operations,
                                                          Map<String, OperationModel> operationModels,
                                                          List<Problem> problems) {
        ClientGeneratorConfig.ClientInterface options = config.clientInterface();
        if (options == null) {
            return null;
        }
        if (reservedNames.contains(options.name()) || operationModels.containsKey(options.name())) {
            problems.add(new Problem(null, 0, 0, "The client interface " + options.name()
                + " has the name of a type that the generated sources use: choose another name"));
        }
        Map<String, SourceLocation> locations = new HashMap<>();
        operations.forEach(operation -> locations.put(operation.getName(), operation.getSourceLocation()));
        Map<String, String> methodNames = new HashMap<>();
        List<ClientInterfaceModel.MethodModel> methods = new ArrayList<>();
        for (Map.Entry<String, OperationModel> entry : operationModels.entrySet()) {
            OperationModel operation = entry.getValue();
            String name = operation.graphQLName();
            String methodName = Character.toLowerCase(name.charAt(0)) + name.substring(1);
            if (SourceVersion.isKeyword(methodName) || FORBIDDEN_COMPONENTS.contains(methodName)
                || "equals".equals(methodName) && takesOneObject(operation)) {
                methodName = methodName + "_";
            }
            String other = methodNames.put(methodName, name);
            if (other != null) {
                problems.add(Problem.of(locations.get(name), null, "The operations " + other + " and " + name
                    + " would both be the method " + methodName + " of " + options.name() + ": rename one"));
            }
            // an annotation takes a constant
            if (!JavaText.isConstant(operation.document())) {
                problems.add(Problem.of(locations.get(name), null, "The document of the operation " + name
                    + " is 65,535 characters or more, or more than 65,535 bytes, which an annotation of " + options.name()
                    + " cannot hold"));
            }
            List<SelectedField> fields = operation.data().fields();
            TypeRef result = fields.size() == 1 ? fields.get(0).field().type()
                : new TypeRef.ClassRef(config.packageName() + "." + entry.getKey(), false, false);
            methods.add(new ClientInterfaceModel.MethodModel(methodName, name, result,
                operation.kind() == OperationKind.SUBSCRIPTION ? ResultKind.PUBLISHER : options.results(),
                options.responses()));
        }
        return new ClientInterfaceModel(options.name(), options.clientId(), options.schema(), options.path(),
            options.webSocketPath(), options.subscriptionTransport(), methods);
    }

    // a method equals(Object) of an interface clashes with the one of Object unless it returns a boolean
    private static boolean takesOneObject(OperationModel operation) {
        return operation.variables().size() == 1
            && operation.variables().get(0).presence() != Presence.OMITTABLE
            && operation.variables().get(0).field().type() instanceof TypeRef.ClassRef type
            && ("java.lang.Object".equals(type.qualifiedName()) || "Object".equals(type.qualifiedName()));
    }

    private void failOnProblems(List<Problem> problems) {
        if (!problems.isEmpty()) {
            throw new GraphQLSourceException(withWarnings(GENERATION_FAILED, warnings), problems);
        }
    }

    // a failed generation has no result to carry the warnings, so its message does
    private static String withWarnings(String summary, Collection<String> warnings) {
        return Stream.concat(warnings.stream().map(warning -> "warning: " + warning), Stream.of(summary))
            .collect(Collectors.joining(System.lineSeparator()));
    }

    /**
     * Deletes the files that a previous generation wrote to an output directory, the ones that start with
     * {@link #GENERATED_MARKER}, for when there is nothing left to generate.
     *
     * @param outputDirectory the output directory
     * @return the deleted files
     */
    public static List<Path> clean(Path outputDirectory) {
        return clean(outputDirectory, List.of());
    }

    /**
     * Deletes the files that a previous generation wrote to an output directory, the ones that start with
     * {@link #GENERATED_MARKER}, except those to keep, such as the files of the generation that just ran.
     *
     * @param outputDirectory the output directory
     * @param keep            the files to keep
     * @return the deleted files
     */
    public static List<Path> clean(Path outputDirectory, Collection<Path> keep) {
        return SOURCES.clean(outputDirectory, keep);
    }

    /**
     * Deletes those of the given files that a generation wrote, the ones that start with
     * {@link #GENERATED_MARKER}, except those to keep: for a build whose output directory other generations
     * share, which deletes only the files it generated before.
     *
     * @param files the files that a previous generation wrote
     * @param keep  the files to keep
     * @return the deleted files
     */
    public static List<Path> clean(Collection<Path> files, Collection<Path> keep) {
        return SOURCES.clean(files, keep);
    }

    private String operationClassName(OperationDefinition operation) {
        String suffix = switch (operation.getOperation()) {
            case QUERY -> "Query";
            case MUTATION -> "Mutation";
            case SUBSCRIPTION -> "Subscription";
        };
        String name = capitalize(operation.getName());
        return typeName(name.endsWith(suffix) ? name : name + suffix);
    }

    private OperationModel lowerOperation(OperationDefinition operation, String className) {
        OperationKind kind = switch (operation.getOperation()) {
            case QUERY -> OperationKind.QUERY;
            case MUTATION -> OperationKind.MUTATION;
            case SUBSCRIPTION -> OperationKind.SUBSCRIPTION;
        };
        GraphQLObjectType rootType = switch (kind) {
            case QUERY -> schema.getQueryType();
            case MUTATION -> schema.getMutationType();
            case SUBSCRIPTION -> schema.getSubscriptionType();
        };
        String fqn = config.packageName() + "." + className;
        SelectionModel data = lowerSelection(className, fqn, rootType,
            List.of(new TypedSelectionSet(rootType, operation.getSelectionSet(), Set.of(), true)), "",
            new ArrayDeque<>(), Set.of(VARIABLES), OPERATION_CONSTANTS);
        List<InputFieldModel> variables = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (VariableDefinition variable : operation.getVariableDefinitions()) {
            Type<?> type = variable.getType();
            Presence presence = config.inputValues() ? Presence.OMITTABLE : Presence.WRITE;
            if (type instanceof NonNullType nonNull) {
                presence = Presence.WRITE;
                // the default applies when the variable is not sent, so the value may be null, which is not sent
                if (variable.getDefaultValue() != null) {
                    type = nonNull.getType();
                    presence = Presence.OMIT_NULL;
                }
            }
            variables.add(new InputFieldModel(new FieldModel(
                componentName(variable.getName(), used, Set.of()),
                variable.getName(),
                variableTypeRef(type),
                null), presence));
        }
        checkConstructorSize(inputFields(variables), className + "." + VARIABLES,
            "declare fewer variables in the operation, for example with an input object", operation.getSourceLocation());
        checkConstructorSize(data, className, operation.getSourceLocation());
        return new OperationModel(operation.getName(), kind, AstPrinter.printAstCompact(operationDocument(operation)), variables, data);
    }

    /**
     * Lowers the fragments that the operations use. A fragment can have a problem that its operations do not have: its
     * type condition may be an interface whose field has no Java type mapping, unlike the field of the object type.
     */
    private List<FragmentModel> lowerFragments(List<OperationDefinition> operations, Set<String> operationNames) {
        Set<String> used = new TreeSet<>();
        operations.forEach(operation -> collectFragments(operation.getSelectionSet(), used));
        Set<String> taken = new HashSet<>(operationNames);
        List<FragmentModel> models = new ArrayList<>();
        for (String name : used) {
            FragmentDefinition fragment = fragments.get(name);
            GraphQLNamedType type = (GraphQLNamedType) schema.getType(fragment.getTypeCondition().getName());
            String className = nestedName(capitalize(name), new ArrayDeque<>(), taken);
            taken.add(className);
            models.add(new FragmentModel(
                name,
                objectTypes(type).stream().map(GraphQLObjectType::getName).sorted().toList(),
                lowerSelection(className, config.packageName() + "." + className, type,
                    List.of(new TypedSelectionSet(type, fragment.getSelectionSet(), Set.of(), true)), "",
                    new ArrayDeque<>(), Set.of(), Set.of())));
        }
        return models;
    }

    private Document operationDocument(OperationDefinition operation) {
        Set<String> used = new TreeSet<>();
        collectFragments(operation.getSelectionSet(), used);
        List<Definition> definitions = new ArrayList<>();
        definitions.add(operation);
        used.forEach(name -> definitions.add(fragments.get(name)));
        return Document.newDocument().definitions(definitions).build();
    }

    private void collectFragments(@Nullable SelectionSet selectionSet, Set<String> used) {
        if (selectionSet == null) {
            return;
        }
        for (Selection<?> selection : selectionSet.getSelections()) {
            if (selection instanceof Field field) {
                collectFragments(field.getSelectionSet(), used);
            } else if (selection instanceof InlineFragment inline) {
                collectFragments(inline.getSelectionSet(), used);
            } else if (selection instanceof FragmentSpread spread && used.add(spread.getName())) {
                collectFragments(fragments.get(spread.getName()).getSelectionSet(), used);
            }
        }
    }

    private SelectionModel lowerSelection(String name, String enclosingFqn, GraphQLNamedType type,
                                          List<TypedSelectionSet> selectionSets, String path,
                                          Deque<String> enclosing, Set<String> reservedNested,
                                          Set<String> reservedComponents) {
        Map<String, FieldGroup> groups = new LinkedHashMap<>();
        Spreads spreads = new Spreads(new LinkedHashSet<>(), new HashMap<>());
        for (TypedSelectionSet selectionSet : selectionSets) {
            collect(selectionSet, selectionSet.type(), path, groups, spreads);
        }
        List<SelectedField> fields = new ArrayList<>();
        enclosing.push(name);
        Set<String> nestedNames = new HashSet<>(reservedNested);
        Set<String> componentNames = new HashSet<>();
        for (FieldGroup group : groups.values()) {
            GraphQLNamedType fieldType = (GraphQLNamedType) GraphQLTypeUtil.unwrapAll(group.type);
            SelectionModel selection = null;
            String nestedFqn = null;
            if (fieldType instanceof GraphQLCompositeType) {
                String nestedName = nestedName(capitalize(group.key), enclosing, nestedNames);
                nestedNames.add(nestedName);
                nestedFqn = enclosingFqn + "$" + nestedName;
                selection = lowerSelection(nestedName, nestedFqn, fieldType, group.selectionSets, path + "/" + group.key,
                    enclosing, Set.of(), Set.of());
            }
            GraphQLType componentType = isConditional(group.occurrences, selectionSets)
                ? GraphQLTypeUtil.unwrapNonNull(group.type) : group.type;
            TypeRef typeRef = schemaTypeRef(componentType, nestedFqn, group.parentTypeName, group.fieldName, false, false);
            fields.add(new SelectedField(new FieldModel(
                componentName(group.key, componentNames, reservedComponents),
                group.key,
                typeRef,
                group.description), group.direct, selection));
        }
        enclosing.pop();
        List<FragmentSpreadModel> fragmentSpreads = new ArrayList<>();
        spreads.direct().forEach(fragment ->
            fragmentSpreads.add(new FragmentSpreadModel(fragment, isConditional(spreads.occurrences().get(fragment), selectionSets))));
        return new SelectionModel(name, type.getName(), fields, fragmentSpreads);
    }

    /**
     * @param occurrences   the conditions of each place that selects a field or spreads a fragment
     * @param selectionSets the selection sets that select the object
     * @return whether the object can be in the response without the field or fragment
     */
    private static boolean isConditional(List<Set<String>> occurrences, List<TypedSelectionSet> selectionSets) {
        return !selectionSets.stream().allMatch(selectionSet -> occurrences.stream()
            .anyMatch(selectionSet.conditions()::containsAll));
    }

    private void collect(TypedSelectionSet selectionSet, GraphQLNamedType recordType, String path,
                         Map<String, FieldGroup> groups, Spreads spreads) {
        GraphQLNamedType parentType = selectionSet.type();
        Set<String> conditions = selectionSet.conditions();
        for (Selection<?> selection : selectionSet.selectionSet().getSelections()) {
            if (selection instanceof Field field) {
                GraphQLFieldDefinition definition = fieldDefinition(parentType, field.getName());
                Set<String> fieldConditions = with(conditions, field.getDirectives(), null, path);
                FieldGroup group = groups.computeIfAbsent(field.getResultKey(),
                    key -> new FieldGroup(key, definition.getType(), definition.getDescription(), parentType.getName(), definition.getName()));
                group.occurrences.add(fieldConditions);
                group.direct |= selectionSet.direct();
                if (field.getSelectionSet() != null) {
                    group.selectionSets.add(new TypedSelectionSet(
                        (GraphQLNamedType) GraphQLTypeUtil.unwrapAll(definition.getType()), field.getSelectionSet(),
                        fieldConditions, selectionSet.direct()));
                }
            } else if (selection instanceof InlineFragment inline) {
                GraphQLNamedType condition = inline.getTypeCondition() == null
                    ? parentType
                    : (GraphQLNamedType) schema.getType(inline.getTypeCondition().getName());
                collect(new TypedSelectionSet(condition, inline.getSelectionSet(),
                    fragmentConditions(conditions, inline.getDirectives(), condition, recordType, path),
                    selectionSet.direct()), recordType, path, groups, spreads);
            } else if (selection instanceof FragmentSpread spread) {
                FragmentDefinition fragment = fragments.get(spread.getName());
                GraphQLNamedType condition = (GraphQLNamedType) schema.getType(fragment.getTypeCondition().getName());
                Set<String> spreadConditions = fragmentConditions(conditions, spread.getDirectives(), condition, recordType, path);
                spreads.occurrences().computeIfAbsent(spread.getName(), name -> new ArrayList<>()).add(spreadConditions);
                if (selectionSet.direct()) {
                    spreads.direct().add(spread.getName());
                }
                collect(new TypedSelectionSet(condition, fragment.getSelectionSet(), spreadConditions, false),
                    recordType, path, groups, spreads);
            }
        }
    }

    private Set<String> fragmentConditions(Set<String> conditions, List<Directive> directives, GraphQLNamedType typeCondition,
                                           GraphQLNamedType recordType, String path) {
        return with(conditions, directives, covers(typeCondition, recordType) ? null : typeCondition, path);
    }

    private static Set<String> with(Set<String> conditions, List<Directive> directives,
                                    @Nullable GraphQLNamedType typeCondition, String path) {
        Set<String> result = new HashSet<>(conditions);
        directives.stream().filter(ClientGenerator::isConditional).map(directive -> condition(directive, path)).forEach(result::add);
        if (typeCondition != null) {
            result.add("... on " + typeCondition.getName() + " at " + path);
        }
        return result;
    }

    private static String condition(Directive directive, String path) {
        if (!directive.getName().equals("defer")) {
            return AstPrinter.printAst(directive);
        }
        // each deferred fragment arrives on its own, so each is a condition of its own: a fragment
        // deferred in another one is not there when the outer one arrives
        SourceLocation location = directive.getSourceLocation();
        return "@defer at " + path + " " + (location == null ? "#" + System.identityHashCode(directive)
            : location.getSourceName() + ":" + location.getLine() + ":" + location.getColumn());
    }

    private static boolean isConditional(Directive directive) {
        return switch (directive.getName()) {
            case "include" -> !(directive.getArgument("if") != null
                && directive.getArgument("if").getValue() instanceof BooleanValue value && value.isValue());
            // a deferred fragment is not in the first snapshot of the response
            case "defer", "skip" -> !(directive.getArgument("if") != null
                && directive.getArgument("if").getValue() instanceof BooleanValue value && !value.isValue());
            default -> false;
        };
    }

    private boolean covers(GraphQLNamedType condition, GraphQLNamedType type) {
        if (condition.getName().equals(type.getName())) {
            return true;
        }
        List<GraphQLObjectType> objects = objectTypes(type);
        return objects.stream().allMatch(object -> condition instanceof GraphQLObjectType
            ? condition.getName().equals(object.getName())
            : schema.isPossibleType(condition, object));
    }

    private List<GraphQLObjectType> objectTypes(GraphQLNamedType type) {
        return switch (type) {
            case GraphQLObjectType object -> List.of(object);
            case GraphQLInterfaceType anInterface -> schema.getImplementations(anInterface);
            case GraphQLUnionType union -> union.getTypes().stream().map(GraphQLObjectType.class::cast).toList();
            default -> throw new IllegalStateException("No fields to select on " + type.getName());
        };
    }

    private GraphQLFieldDefinition fieldDefinition(GraphQLNamedType parentType, String fieldName) {
        if (Introspection.TypeNameMetaFieldDef.getName().equals(fieldName)) {
            return GraphQLFieldDefinition.newFieldDefinition()
                .name(fieldName)
                .description("The name of the object type.")
                .type(GraphQLNonNull.nonNull(Scalars.GraphQLString))
                .build();
        }
        if (parentType == schema.getQueryType()) {
            if (Introspection.SchemaMetaFieldDef.getName().equals(fieldName)) {
                return Introspection.SchemaMetaFieldDef;
            }
            if (Introspection.TypeMetaFieldDef.getName().equals(fieldName)) {
                return Introspection.TypeMetaFieldDef;
            }
        }
        GraphQLFieldDefinition definition = parentType instanceof GraphQLFieldsContainer container
            ? container.getFieldDefinition(fieldName)
            : null;
        if (definition == null) {
            throw new IllegalStateException("Field " + fieldName + " not found in type " + parentType.getName());
        }
        return definition;
    }

    private InputModel lowerInput(GraphQLInputObjectType input) {
        List<InputFieldModel> fields = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (GraphQLInputObjectField field : input.getFieldDefinitions()) {
            fields.add(new InputFieldModel(new FieldModel(
                componentName(field.getName(), used, Set.of()),
                field.getName(),
                schemaTypeRef(field.getType(), null, input.getName(), field.getName(), false, false),
                field.getDescription()), presence(input, field)));
        }
        String javaName = typeNames.get(input.getName());
        checkConstructorSize(inputFields(fields), javaName, "the record of an input object has a component for each field it"
            + " declares in the schema, whatever the operations set, so " + input.getName() + " needs fewer fields in the schema",
            input.getDefinition() == null ? null : input.getDefinition().getSourceLocation());
        return new InputModel(javaName, input.getName(), input.getDescription(), fields);
    }

    private Presence presence(GraphQLInputObjectType input, GraphQLInputObjectField field) {
        // a @oneOf input takes one field, and no null for another
        if (input.isOneOf()) {
            return Presence.OMIT_NULL;
        }
        if (GraphQLTypeUtil.isNonNull(field.getType())) {
            return Presence.WRITE;
        }
        if (config.inputValues()) {
            return Presence.OMITTABLE;
        }
        return field.hasSetDefaultValue() ? Presence.OMIT_NULL : Presence.WRITE;
    }

    private EnumModel lowerEnum(GraphQLEnumType enumType) {
        List<GraphQLEnumValueDefinition> values = enumType.getValues();
        Map<String, String> constants = escape(values.stream().map(GraphQLEnumValueDefinition::getName).toList(), SourceVersion::isKeyword);
        List<EnumValueModel> valueModels = new ArrayList<>(values.size());
        for (GraphQLEnumValueDefinition value : values) {
            valueModels.add(new EnumValueModel(constants.get(value.getName()), value.getName(), value.getDescription()));
        }
        return new EnumModel(typeNames.get(enumType.getName()), enumType.getName(), enumType.getDescription(), valueModels);
    }

    private static List<FieldModel> inputFields(List<InputFieldModel> fields) {
        return fields.stream().map(InputFieldModel::field).toList();
    }

    private void checkConstructorSize(SelectionModel selection, String qualifiedName, @Nullable SourceLocation location) {
        checkConstructorSize(selection.fields().stream().map(SelectedField::field).toList(), qualifiedName,
            "select fewer fields in this selection set", location);
        for (SelectedField field : selection.fields()) {
            if (field.selection() != null) {
                checkConstructorSize(field.selection(), qualifiedName + "." + field.selection().javaName(), location);
            }
        }
    }

    private void checkConstructorSize(List<FieldModel> components, String qualifiedName, String advice,
                                      @Nullable SourceLocation location) {
        int slots = 0;
        for (FieldModel component : components) {
            slots += component.type() instanceof TypeRef.Primitive p && ("long".equals(p.name()) || "double".equals(p.name())) ? 2 : 1;
        }
        if (slots > MAX_CONSTRUCTOR_SLOTS) {
            oversized.add(Problem.of(location, null, "The record " + qualifiedName + " would need " + slots
                + " constructor parameter slots for its " + components.size() + " components, more than the "
                + MAX_CONSTRUCTOR_SLOTS + " the JVM allows (two for a long or a double): " + advice));
        }
    }

    private TypeRef schemaTypeRef(GraphQLType type, @Nullable String nestedFqn,
                                  @Nullable String parentTypeName, @Nullable String fieldName,
                                  boolean nonNull, boolean inTypeArgument) {
        if (type instanceof GraphQLNonNull nn) {
            return schemaTypeRef(nn.getWrappedType(), nestedFqn, parentTypeName, fieldName, true, inTypeArgument);
        }
        boolean nullable = !nonNull;
        if (type instanceof GraphQLList list) {
            return new TypeRef.ListRef(schemaTypeRef(list.getWrappedType(), nestedFqn, parentTypeName, fieldName, false, true), nullable);
        }
        if (type instanceof GraphQLScalarType scalar) {
            return scalarTypeRef(scalar, parentTypeName, fieldName, nullable, inTypeArgument);
        }
        if (type instanceof GraphQLEnumType enumType) {
            enums.add(enumType.getName());
            return new TypeRef.ClassRef(config.packageName() + "." + typeNames.get(enumType.getName()), false, nullable);
        }
        if (type instanceof GraphQLInputObjectType input) {
            inputs.add(input.getName());
            return new TypeRef.ClassRef(config.packageName() + "." + typeNames.get(input.getName()), false, nullable);
        }
        if (nestedFqn == null) {
            throw new IllegalStateException("No record generated for " + GraphQLTypeUtil.simplePrint(type));
        }
        return new TypeRef.ClassRef(nestedFqn, true, nullable);
    }

    private TypeRef variableTypeRef(Type<?> type) {
        return variableTypeRef(type, false, false);
    }

    private TypeRef variableTypeRef(Type<?> type, boolean nonNull, boolean inTypeArgument) {
        if (type instanceof NonNullType nn) {
            return variableTypeRef(nn.getType(), true, inTypeArgument);
        }
        boolean nullable = !nonNull;
        if (type instanceof ListType list) {
            return new TypeRef.ListRef(variableTypeRef(list.getType(), false, true), nullable);
        }
        GraphQLType schemaType = schema.getType(((TypeName) type).getName());
        return schemaTypeRef(schemaType, null, null, null, nonNull, inTypeArgument);
    }

    private TypeRef scalarTypeRef(GraphQLScalarType scalarType, @Nullable String parentTypeName, @Nullable String fieldName,
                                  boolean nullable, boolean inTypeArgument) {
        String scalar = scalarType.getName();
        String javaType = (parentTypeName != null && fieldName != null)
            ? config.javaTypeOfFieldScalar(parentTypeName, fieldName, scalar, classpathScalars)
            : config.javaTypeOfScalar(scalar, classpathScalars);
        if (javaType == null) {
            if (unsupported && "Upload".equals(scalar)) {
                // the upload is reported as such
                return new TypeRef.ClassRef("java.lang.Object", false, nullable);
            }
            if (config.failOnUnmappedScalars()) {
                if (reportedUnmappedScalars.add(scalar)) {
                    unmappedScalars.add(Problem.of(
                        scalarType.getDefinition() == null ? null : scalarType.getDefinition().getSourceLocation(), null,
                        "The scalar " + scalar + " has no Java type mapping. Configure it in scalars or add it to "
                            + ClientGeneratorConfig.SCALARS_RESOURCE));
                }
            } else {
                warnings.add("The scalar " + scalar + " has no Java type mapping and is generated as Object");
            }
            return new TypeRef.ClassRef("java.lang.Object", false, nullable);
        }
        if (BOXES.containsKey(javaType)) {
            if (nullable || inTypeArgument) {
                return new TypeRef.ClassRef(BOXES.get(javaType), false, nullable);
            }
            return new TypeRef.Primitive(javaType);
        }
        String qualified = LANG_TYPES.contains(javaType) ? "java.lang." + javaType : javaType;
        return new TypeRef.ClassRef(qualified, false, nullable);
    }

    private String nestedName(String candidate, Deque<String> enclosing, Set<String> siblings) {
        String base = typeName(candidate);
        String name = base;
        int i = 2;
        while (reservedNames.contains(name) || enclosing.contains(name) || siblings.stream().anyMatch(name::equalsIgnoreCase)) {
            name = base + i++;
        }
        return name;
    }

    private static String componentName(String graphQLName, Set<String> used, Set<String> reserved) {
        String name = graphQLName;
        if (SourceVersion.isKeyword(name) || FORBIDDEN_COMPONENTS.contains(name) || reserved.contains(name)) {
            name = name + "_";
        }
        while (used.contains(name)) {
            name = name + "_";
        }
        used.add(name);
        return name;
    }

    private static String typeName(String name) {
        return isReservedTypeName(name) ? name + "_" : name;
    }

    private static Set<String> qualifiedNameRoots(String type) {
        Set<String> roots = new HashSet<>();
        Matcher matcher = QUALIFIED_NAME_ROOT.matcher(type);
        while (matcher.find()) {
            roots.add(matcher.group(1));
        }
        return roots;
    }

    private static boolean isReservedTypeName(String name) {
        return SourceVersion.isKeyword(name) || RESTRICTED_TYPE_NAMES.contains(name);
    }

    private static String capitalize(String name) {
        if (name.isEmpty()) {
            return name;
        }
        int start = 0;
        while (start < name.length() - 1 && name.charAt(start) == '_') {
            start++;
        }
        if (Character.isDigit(name.charAt(start))) {
            return "_" + name.substring(start);
        }
        return Character.toUpperCase(name.charAt(start)) + name.substring(start + 1);
    }

    /**
     * The result of a generation.
     *
     * @param files    the generated files
     * @param warnings the warnings, such as scalars without Java type mapping
     */
    public record Result(List<Path> files, List<String> warnings) {
    }

    /**
     * @param type         the type that the fields are selected on
     * @param selectionSet the selections
     * @param conditions   the conditions that an object must meet to have them
     * @param direct       whether no named fragment is between the operation, or the fragment, and the selections
     */
    private record TypedSelectionSet(GraphQLNamedType type, SelectionSet selectionSet, Set<String> conditions,
                                     boolean direct) {
    }

    /**
     * @param direct      the fragments that the selection spreads itself, in the order of the document
     * @param occurrences the conditions of each spread of a fragment, also of those in other fragments
     */
    private record Spreads(Set<String> direct, Map<String, List<Set<String>>> occurrences) {
    }

    private static final class FieldGroup {
        private final String key;
        private final GraphQLType type;
        private final @Nullable String description;
        private final String parentTypeName;
        private final String fieldName;
        private final List<TypedSelectionSet> selectionSets = new ArrayList<>();
        private final List<Set<String>> occurrences = new ArrayList<>();
        private boolean direct;

        private FieldGroup(String key, GraphQLType type, @Nullable String description,
                           String parentTypeName, String fieldName) {
            this.key = key;
            this.type = type;
            this.description = description;
            this.parentTypeName = parentTypeName;
            this.fieldName = fieldName;
        }
    }
}
