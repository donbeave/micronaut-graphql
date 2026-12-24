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

import graphql.language.Node;
import graphql.schema.GraphQLCompositeType;
import graphql.schema.GraphQLEnumType;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLFieldsContainer;
import graphql.schema.GraphQLImplementingType;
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
import io.micronaut.graphql.generator.ClasspathScalars;
import io.micronaut.graphql.generator.GraphQLSourceException;
import io.micronaut.graphql.generator.JavaNames;
import io.micronaut.graphql.generator.Problem;
import io.micronaut.graphql.generator.model.EnumModel;
import io.micronaut.graphql.generator.model.EnumModel.EnumValueModel;
import io.micronaut.graphql.generator.model.FieldModel;
import io.micronaut.graphql.generator.model.GeneratorModel;
import io.micronaut.graphql.generator.model.InputFieldModel;
import io.micronaut.graphql.generator.model.InputFieldModel.Presence;
import io.micronaut.graphql.generator.model.InputModel;
import io.micronaut.graphql.generator.model.OperationKind;
import io.micronaut.graphql.generator.model.ServerModel;
import io.micronaut.graphql.generator.model.ServerModel.AbstractModel;
import io.micronaut.graphql.generator.model.ServerModel.ContractModel;
import io.micronaut.graphql.generator.model.ServerModel.Delivery;
import io.micronaut.graphql.generator.model.ServerModel.ObjectModel;
import io.micronaut.graphql.generator.model.ServerModel.ResolverModel;
import io.micronaut.graphql.generator.model.ServerModel.ResolverShape;
import io.micronaut.graphql.generator.model.TypeRef;
import io.micronaut.graphql.generator.server.ServerGeneratorConfig.ResolverOption;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Lowers a schema into the {@link GeneratorModel} of a server.
 */
final class SchemaLowering {

    // the parameter slots of a method are at most 255 (JVMS 4.3.3), one of them this for a constructor
    private static final int MAX_CONSTRUCTOR_SLOTS = 254;
    private static final String OBJECT = "java.lang.Object";

    private final ServerGeneratorConfig config;
    private final GraphQLSchema schema;
    private final String modelPackage;
    private final String resolverPackage;
    private final JavaNames names;
    private final Map<String, String> classpathScalars = ClasspathScalars.load();
    // resolver methods resolve all of their fields
    private final List<GraphQLObjectType> roots;
    // sorted by name, without the scalars, and without the root types that no field or union uses
    private final List<GraphQLNamedType> types;
    private final Set<String> usedScalars = new HashSet<>();
    private final Set<String> unmappedScalars = new HashSet<>();
    private final Set<String> warnings = new TreeSet<>();
    private final List<Problem> problems = new ArrayList<>();

    SchemaLowering(ServerGeneratorConfig config, GraphQLSchema schema) {
        this.config = config;
        this.schema = schema;
        this.modelPackage = config.packageName() + ".model";
        this.resolverPackage = config.packageName() + ".resolver";
        this.names = new JavaNames(config.packageName(),
            Stream.of(ServerGeneratorConfig.DEFAULT_SCALARS, classpathScalars, config.scalars(), config.typeMappings())
                .flatMap(javaTypes -> javaTypes.values().stream()).toList());
        this.roots = Stream.of(schema.getQueryType(), schema.getMutationType(), schema.getSubscriptionType())
            .filter(Objects::nonNull).toList();
        Set<GraphQLType> used = new HashSet<>();
        schema.getAllTypesAsList().forEach(type -> {
            if (type instanceof GraphQLFieldsContainer container) {
                container.getFieldDefinitions().forEach(field -> used.add(GraphQLTypeUtil.unwrapAll(field.getType())));
            } else if (type instanceof GraphQLUnionType union) {
                used.addAll(union.getTypes());
            }
        });
        this.types = schema.getAllTypesAsList().stream()
            .filter(type -> !type.getName().startsWith("__") && !(type instanceof GraphQLScalarType)
                && (!roots.contains(type) || used.contains(type)))
            .sorted(Comparator.comparing(GraphQLNamedType::getName))
            .toList();
    }

    /**
     * @return the model
     * @throws GraphQLSourceException if the schema or the configuration has problems
     */
    GeneratorModel lower() {
        List<EnumModel> enums = generated(GraphQLEnumType.class).map(this::lowerEnum).toList();
        List<InputModel> inputs = generated(GraphQLInputObjectType.class).map(this::lowerInput).toList();
        List<ObjectModel> objects = generated(GraphQLObjectType.class).map(this::lowerObject).toList();
        List<AbstractModel> abstracts = generated(GraphQLNamedType.class)
            .map(type -> switch (type) {
                case GraphQLInterfaceType anInterface -> lowerInterface(anInterface);
                case GraphQLUnionType union -> lowerUnion(union);
                default -> null;
            })
            .filter(Objects::nonNull)
            .toList();
        List<ContractModel> contracts = lowerContracts();
        checkOptions();
        checkCycles();
        if (!problems.isEmpty()) {
            throw new GraphQLSourceException("Unable to generate the GraphQL server:", problems);
        }
        return new GeneratorModel(modelPackage, enums, inputs, null,
            new ServerModel(objects, abstracts, contracts));
    }

    List<String> warnings() {
        return List.copyOf(warnings);
    }

    private <T extends GraphQLNamedType> Stream<T> types(Class<T> kind) {
        return types.stream().filter(kind::isInstance).map(kind::cast);
    }

    private Stream<GraphQLObjectType> objectTypes() {
        return types(GraphQLObjectType.class).filter(type -> !roots.contains(type));
    }

    /**
     * @return the types that the application has no class of its own for
     */
    private <T extends GraphQLNamedType> Stream<T> generated(Class<T> kind) {
        return types(kind).filter(type -> !config.typeMappings().containsKey(type.getName()));
    }

    private void checkOptions() {
        config.typeMappings().keySet().stream().sorted().filter(name -> types.stream().noneMatch(type -> type.getName().equals(name)))
            .forEach(name -> problem(null, "--type-mapping " + name + " matches no type of the schema that has a Java type."
                + " A root type has one only if a field or a union uses it, and that of a scalar needs --scalar"));
        config.resolverFields().stream().sorted().filter(selector -> objectTypes()
                .noneMatch(type -> type.getFieldDefinitions().stream().anyMatch(field -> matches(selector, type, field.getName()))))
            .forEach(selector -> problem(null, "--resolver-field " + selector + " matches no field of an object type"));
        config.inputValueFields().stream().sorted().filter(selector -> types(GraphQLInputObjectType.class)
                .noneMatch(type -> type.getFieldDefinitions().stream().anyMatch(field -> isOmittable(type, field, Set.of(selector)))))
            .forEach(selector -> problem(null, "--input-value-field " + selector + " matches no nullable field of an input object"));
        config.resolverDirectives().stream().sorted().filter(directive -> objectTypes()
                .noneMatch(type -> type.getFieldDefinitions().stream().anyMatch(field -> field.hasAppliedDirective(directive))))
            .forEach(directive -> problem(null, "--resolver-directive " + directive + " matches no field of an object type"));
        config.resolverOptions().forEach((option, patterns) -> patterns.keySet().stream().sorted()
            .filter(pattern -> Stream.concat(roots.stream(), objectTypes()).noneMatch(type -> type.getFieldDefinitions().stream()
                .anyMatch(field -> matches(pattern, type, field.getName()) && canShape(option, type, field))))
            .forEach(pattern -> problem(null, option.flag() + " " + pattern + " matches no field " + switch (option) {
                case ASYNC -> "with a generated resolver method, other than of a subscription, which returns a publisher";
                case PARTIAL_ERRORS -> "with a generated resolver method, other than of a subscription";
                case BATCHED -> "of an object type with a generated resolver method";
                case ENVIRONMENT -> "with a generated resolver method";
                case HAND_WRITTEN -> "that a resolver method resolves";
            } + (schema.getType(pattern.substring(0, Math.max(0, pattern.indexOf('.')))) instanceof GraphQLInterfaceType
                ? ". Patterns name object types, not interfaces" : ""))));
        config.scalars().keySet().stream().sorted()
            .filter(name -> !usedScalars.contains(name) && !(schema.getType(name) instanceof GraphQLScalarType))
            .forEach(name -> problem(null, "--scalar " + name + " matches no scalar of the schema, and no field or argument of"
                + " the generated sources whose type is a scalar"));
    }

    /**
     * A record takes its components in the constructor, so nobody can create records that need each other.
     */
    private void checkCycles() {
        // at first all the generated types, then those that need one of the others
        Map<String, GraphQLObjectType> impossible = new TreeMap<>();
        generated(GraphQLObjectType.class).forEach(type -> impossible.put(type.getName(), type));
        boolean removed;
        do {
            removed = impossible.values().removeIf(type -> impossibleField(type, impossible) == null);
        } while (removed);
        Set<String> visited = new HashSet<>();
        for (GraphQLObjectType start : impossible.values()) {
            Map<String, GraphQLFieldDefinition> path = new LinkedHashMap<>();
            GraphQLObjectType type = start;
            while (visited.add(type.getName())) {
                GraphQLFieldDefinition field = Objects.requireNonNull(impossibleField(type, impossible));
                path.put(type.getName(), field);
                type = possibleTypes(field).getFirst();
            }
            String first = type.getName();
            // not when the path leads to a cycle of an earlier one
            if (path.containsKey(first)) {
                List<String> cycle = path.entrySet().stream().dropWhile(entry -> !entry.getKey().equals(first))
                    .map(entry -> entry.getKey() + "." + entry.getValue().getName()).toList();
                problem(path.get(first).getDefinition(), "No record of " + first + " can be created, as its non-null fields need another one: "
                    + String.join(" -> ", cycle) + " -> " + first + ". Name one of these fields with --resolver-field, or make it nullable");
            }
        }
    }

    /**
     * @return the first component of the record of a type that needs a value of one of the given types, or {@code null}
     */
    private @Nullable GraphQLFieldDefinition impossibleField(GraphQLObjectType type, Map<String, GraphQLObjectType> impossible) {
        return type.getFieldDefinitions().stream()
            .filter(field -> !isResolved(type, field) && GraphQLTypeUtil.isNonNull(field.getType()))
            .filter(field -> !possibleTypes(field).isEmpty()
                && possibleTypes(field).stream().allMatch(object -> impossible.containsKey(object.getName())))
            .findFirst().orElse(null);
    }

    /**
     * @return the object types that a value of a field can have, or an empty list if the generator does not know them
     * or the field needs none of them, as a list
     */
    private List<GraphQLObjectType> possibleTypes(GraphQLFieldDefinition field) {
        return switch (GraphQLTypeUtil.unwrapNonNull(field.getType())) {
            case GraphQLNamedType type when config.typeMappings().containsKey(type.getName()) -> List.of();
            case GraphQLObjectType object -> List.of(object);
            case GraphQLInterfaceType anInterface -> schema.getImplementations(anInterface);
            case GraphQLUnionType union -> union.getTypes().stream().map(GraphQLObjectType.class::cast).toList();
            default -> List.of();
        };
    }

    private EnumModel lowerEnum(GraphQLEnumType type) {
        return new EnumModel(javaName(type), type.getName(), type.getDescription(), type.getValues().stream()
            .map(value -> new EnumValueModel(JavaNames.constant(value.getName()), value.getName(), value.getDescription()))
            .toList());
    }

    private InputModel lowerInput(GraphQLInputObjectType type) {
        List<InputFieldModel> fields = new ArrayList<>();
        for (GraphQLInputObjectField field : type.getFieldDefinitions()) {
            fields.add(new InputFieldModel(new FieldModel(
                JavaNames.member(field.getName()),
                field.getName(),
                typeRef(field.getType(), new Position(type.getName(), field.getName(), field.getDefinition())),
                field.getDescription()), isOmittable(type, field, config.inputValueFields()) ? Presence.OMITTABLE : Presence.WRITE));
        }
        checkConstructorSize(type, fields.stream().map(InputFieldModel::field).toList(), "The schema needs an input object with fewer fields");
        return new InputModel(javaName(type), type.getName(), type.getDescription(), fields);
    }

    private ObjectModel lowerObject(GraphQLObjectType type) {
        List<FieldModel> fields = type.getFieldDefinitions().stream()
            .filter(field -> !isResolved(type, field))
            .map(field -> lowerField(type, field))
            .toList();
        checkConstructorSize(type, fields, "Name some of its fields with --resolver-field");
        Stream<GraphQLUnionType> unions = types(GraphQLUnionType.class).filter(union -> union.getTypes().contains(type));
        return new ObjectModel(javaName(type), type.getName(), type.getDescription(), fields,
            supertypes(Stream.concat(type.getInterfaces().stream(), unions)));
    }

    private AbstractModel lowerInterface(GraphQLInterfaceType type) {
        List<GraphQLImplementingType> subtypes = types(GraphQLImplementingType.class)
            .filter(subtype -> subtype.getInterfaces().contains(type)).toList();
        return new AbstractModel(javaName(type), type.getName(), type.getDescription(), false,
            type.getFieldDefinitions().stream()
                .filter(field -> field.getArguments().isEmpty()
                    && subtypes.stream().allMatch(subtype -> canImplement(subtype, type, field)))
                .map(field -> lowerField(type, field))
                .toList(),
            supertypes(type.getInterfaces().stream()),
            subtypes(type, subtypes));
    }

    private AbstractModel lowerUnion(GraphQLUnionType type) {
        return new AbstractModel(javaName(type), type.getName(), type.getDescription(), true, List.of(), List.of(),
            subtypes(type, type.getTypes()));
    }

    private List<String> supertypes(Stream<? extends GraphQLNamedType> types) {
        // every class has the supertype Object, which no class can name as an interface
        return types.map(this::qualifiedName).filter(name -> !name.equals(OBJECT)).distinct().toList();
    }

    private List<String> subtypes(GraphQLNamedType type, List<? extends GraphQLNamedType> subtypes) {
        List<String> javaNames = new ArrayList<>();
        subtypes.forEach(subtype -> {
            String mapped = config.typeMappings().get(subtype.getName());
            if (mapped != null) {
                problem(type.getDefinition(), "The generated interface of " + type.getName() + " is sealed, so " + mapped
                    + ", the class of " + subtype.getName() + ", cannot implement it. Add a --type-mapping of " + type.getName() + " as well");
            }
            javaNames.add(qualifiedName(subtype));
        });
        return javaNames.stream().sorted().toList();
    }

    private List<ContractModel> lowerContracts() {
        List<ContractModel> contracts = new ArrayList<>();
        // also for the classes of the application
        objectTypes().forEach(type -> {
            TypeRef source = new TypeRef.ClassRef(qualifiedName(type), false, false);
            List<ResolverModel> resolvers = type.getFieldDefinitions().stream()
                .filter(field -> isResolved(type, field) && !applies(ResolverOption.HAND_WRITTEN, type, field))
                .map(field -> resolver(null, type, field))
                .toList();
            if (!resolvers.isEmpty()) {
                contracts.add(contract(type.getName(), type, source, resolvers));
            }
        });
        lowerRoot(OperationKind.QUERY, "Query", schema.getQueryType(), contracts);
        lowerRoot(OperationKind.MUTATION, "Mutation", schema.getMutationType(), contracts);
        lowerRoot(OperationKind.SUBSCRIPTION, "Subscription", schema.getSubscriptionType(), contracts);
        // a case-insensitive file system does not tell names apart that differ only in case
        Map<String, ContractModel> byFoldedName = new TreeMap<>();
        for (ContractModel contract : contracts) {
            ContractModel other = byFoldedName.putIfAbsent(contract.javaName().toLowerCase(Locale.ROOT), contract);
            if (other != null) {
                problem(null, "The resolver interfaces of " + resolved(other) + " and " + resolved(contract) + " would both have the name "
                    + contract.javaName() + ". Rename one of them in the schema");
            }
        }
        return List.copyOf(byFoldedName.values());
    }

    private void lowerRoot(OperationKind kind, String suffix, @Nullable GraphQLObjectType type, List<ContractModel> contracts) {
        if (type == null) {
            return;
        }
        for (GraphQLFieldDefinition field : type.getFieldDefinitions()) {
            if (!applies(ResolverOption.HAND_WRITTEN, type, field)) {
                contracts.add(contract(field.getName() + suffix, type, null, List.of(resolver(kind, type, field))));
            }
        }
    }

    private ResolverModel resolver(@Nullable OperationKind root, GraphQLObjectType type, GraphQLFieldDefinition field) {
        Delivery delivery = root == OperationKind.SUBSCRIPTION ? Delivery.STREAM
            : applies(ResolverOption.ASYNC, type, field) ? Delivery.ASYNC : Delivery.VALUE;
        ResolverShape shape = new ResolverShape(delivery,
            root == null && applies(ResolverOption.BATCHED, type, field),
            root != OperationKind.SUBSCRIPTION && applies(ResolverOption.PARTIAL_ERRORS, type, field),
            applies(ResolverOption.ENVIRONMENT, type, field));
        if (shape.batched()) {
            checkBatched(type, field, shape);
        }
        FieldModel model = lowerField(type, field);
        if (delivery != Delivery.VALUE || shape.batched() || shape.partialErrors()) {
            // a type argument, which is not a primitive. A publisher cannot have null items
            GraphQLType value = delivery == Delivery.STREAM
                ? GraphQLNonNull.nonNull(GraphQLTypeUtil.unwrapNonNull(field.getType())) : field.getType();
            Position position = new Position(type.getName(), field.getName(), field.getDefinition());
            model = new FieldModel(model.javaName(), model.graphQLName(), boxedTypeRef(value, position), model.description());
        }
        return new ResolverModel(root, model, lowerArguments(type, field), shape);
    }

    /**
     * Fails for what the annotation processor refuses of a {@code @Batched} method.
     */
    private void checkBatched(GraphQLObjectType type, GraphQLFieldDefinition field, ResolverShape shape) {
        String coordinates = type.getName() + "." + field.getName();
        String remedy = ResolverOption.BATCHED.flag() + " " + coordinates + "=false";
        // a class of the application has its own equals
        if (!config.typeMappings().containsKey(type.getName())
                && type.getFieldDefinitions().stream().allMatch(other -> isResolved(type, other))) {
            problem(field.getDefinition(), "--batched applies to " + coordinates + ", and the record of " + type.getName()
                + " has no component, so all its objects are equal, and a data loader tells them apart by equals. Add " + remedy);
        }
        if (!field.getArguments().isEmpty()) {
            problem(field.getDefinition(), "--batched applies to " + coordinates + ", which has arguments, and a @Batched method"
                + " takes none. Add " + remedy);
        }
        if (shape.environment()) {
            problem(field.getDefinition(), "--batched and --environment both apply to " + coordinates + ", and a @Batched method"
                + " takes no DataFetchingEnvironment. Add " + remedy + " or " + ResolverOption.ENVIRONMENT.flag() + " " + coordinates + "=false");
        }
    }

    private ContractModel contract(String name, GraphQLObjectType type, @Nullable TypeRef source, List<ResolverModel> resolvers) {
        return new ContractModel(resolverPackage, Character.toUpperCase(name.charAt(0)) + name.substring(1) + "Resolver",
            type.getName(), source, resolvers);
    }

    private static String resolved(ContractModel contract) {
        ResolverModel first = contract.resolvers().getFirst();
        return first.root() == null ? "the type " + contract.graphQLType() : contract.graphQLType() + "." + first.field().graphQLName();
    }

    private List<InputFieldModel> lowerArguments(GraphQLObjectType type, GraphQLFieldDefinition field) {
        return field.getArguments().stream()
            .map(argument -> new InputFieldModel(new FieldModel(
                JavaNames.member(argument.getName()),
                argument.getName(),
                typeRef(argument.getType(), new Position(type.getName() + "." + field.getName(), argument.getName(), argument.getDefinition())),
                argument.getDescription()), Presence.WRITE))
            .toList();
    }

    private FieldModel lowerField(GraphQLNamedType type, GraphQLFieldDefinition field) {
        return new FieldModel(JavaNames.member(field.getName()), field.getName(), typeRef(type, field), field.getDescription());
    }

    /**
     * @return whether a resolver method resolves a field of an object type, so that its Java type lacks the field
     */
    private boolean isResolved(GraphQLObjectType type, GraphQLFieldDefinition field) {
        return roots.contains(type)
            || !field.getArguments().isEmpty()
            || config.resolverFields().stream().anyMatch(selector -> matches(selector, type, field.getName()))
            || config.resolverDirectives().stream().anyMatch(field::hasAppliedDirective)
            // a pattern with a wildcard shapes the methods that there are, one that names the field asks for its method
            || config.resolverOptions().values().stream()
                .anyMatch(patterns -> Boolean.TRUE.equals(patterns.get(type.getName() + "." + field.getName())));
    }

    /**
     * @return whether the most exact pattern of an option that matches a field turns the option on
     */
    private boolean applies(ResolverOption option, GraphQLObjectType type, GraphQLFieldDefinition field) {
        Map<String, Boolean> patterns = config.resolverOptions().getOrDefault(option, Map.of());
        return Stream.of(type.getName() + "." + field.getName(), type.getName() + ".*", "*")
            .map(patterns::get)
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(false);
    }

    private boolean canShape(ResolverOption option, GraphQLObjectType type, GraphQLFieldDefinition field) {
        if (!isResolved(type, field)) {
            return false;
        }
        return switch (option) {
            case HAND_WRITTEN -> true;
            case ASYNC, PARTIAL_ERRORS -> !type.equals(schema.getSubscriptionType()) && !applies(ResolverOption.HAND_WRITTEN, type, field);
            case BATCHED -> !roots.contains(type) && !applies(ResolverOption.HAND_WRITTEN, type, field);
            case ENVIRONMENT -> !applies(ResolverOption.HAND_WRITTEN, type, field);
        };
    }

    private static boolean isOmittable(GraphQLInputObjectType type, GraphQLInputObjectField field, Set<String> selectors) {
        return GraphQLTypeUtil.isNullable(field.getType())
            && selectors.stream().anyMatch(selector -> matches(selector, type, field.getName()));
    }

    private static boolean matches(String selector, GraphQLNamedType type, String field) {
        return selector.equals(type.getName() + "." + field) || selector.equals(type.getName() + ".*") || "*".equals(selector);
    }

    /**
     * @return whether the Java type of a subtype can implement the accessor of a field of an interface.
     * GraphQL lets a subtype narrow the type of a field, which Java does not for a primitive or a type argument
     */
    private boolean canImplement(GraphQLImplementingType subtype, GraphQLInterfaceType type, GraphQLFieldDefinition field) {
        GraphQLFieldDefinition implementing = subtype.getFieldDefinition(field.getName());
        if (subtype instanceof GraphQLObjectType object && isResolved(object, implementing)) {
            return false;
        }
        if (GraphQLTypeUtil.unwrapNonNull(field.getType()) instanceof GraphQLCompositeType
                || erased(typeRef(subtype, implementing)).equals(erased(typeRef(type, field)))) {
            return true;
        }
        warnings.add("The Java type of the interface " + type.getName() + " lacks the field " + field.getName()
            + ", which the Java type of " + subtype.getName() + "." + field.getName() + " cannot implement");
        return false;
    }

    /**
     * @return the text of a Java type without its nullability
     */
    private static String erased(TypeRef type) {
        return switch (type) {
            case TypeRef.Primitive primitive -> primitive.name();
            case TypeRef.ClassRef classRef -> classRef.qualifiedName();
            case TypeRef.ListRef list -> "List<" + erased(list.element()) + ">";
        };
    }

    private String javaName(GraphQLNamedType type) {
        return names.type(type.getName() + config.typeSuffix());
    }

    private String qualifiedName(GraphQLNamedType type) {
        String mapped = config.typeMappings().get(type.getName());
        return mapped == null ? modelPackage + "." + javaName(type) : mapped;
    }

    private TypeRef typeRef(GraphQLNamedType type, GraphQLFieldDefinition field) {
        return typeRef(field.getType(), new Position(type.getName(), field.getName(), field.getDefinition()));
    }

    private TypeRef typeRef(GraphQLType type, Position position) {
        if (GraphQLTypeUtil.isNonNull(type) && GraphQLTypeUtil.unwrapNonNull(type) instanceof GraphQLScalarType scalar) {
            String javaType = javaType(scalar, position);
            if (JavaNames.isPrimitive(javaType)) {
                return new TypeRef.Primitive(javaType);
            }
        }
        return boxedTypeRef(type, position);
    }

    private TypeRef boxedTypeRef(GraphQLType type, Position position) {
        boolean nullable = GraphQLTypeUtil.isNullable(type);
        return switch (GraphQLTypeUtil.unwrapNonNull(type)) {
            case GraphQLList list -> new TypeRef.ListRef(boxedTypeRef(list.getWrappedType(), position), nullable);
            case GraphQLScalarType scalar -> new TypeRef.ClassRef(JavaNames.box(javaType(scalar, position)), false, nullable);
            case GraphQLNamedType named -> new TypeRef.ClassRef(qualifiedName(named), false, nullable);
            default -> throw new IllegalStateException("Unexpected type " + GraphQLTypeUtil.simplePrint(type));
        };
    }

    private String javaType(GraphQLScalarType scalar, Position position) {
        if (config.scalars().containsKey(position.coordinates())) {
            usedScalars.add(position.coordinates());
        }
        String javaType = Stream.of(config.scalars().get(position.coordinates()), config.scalars().get(scalar.getName()),
                classpathScalars.get(scalar.getName()),
                ServerGeneratorConfig.DEFAULT_SCALARS.get(scalar.getName()))
            .filter(Objects::nonNull).findFirst().orElse(null);
        if (javaType != null) {
            return javaType;
        }
        if (unmappedScalars.add(scalar.getName())) {
            problem(position.definition(), "The scalar " + scalar.getName() + " of " + position.coordinates()
                + " has no Java type. Set one with --scalar " + scalar.getName() + "=<class>");
        }
        return OBJECT;
    }

    private void checkConstructorSize(GraphQLNamedType type, List<FieldModel> components, String advice) {
        int slots = 0;
        for (FieldModel component : components) {
            slots += component.type() instanceof TypeRef.Primitive(String name) && ("long".equals(name) || "double".equals(name)) ? 2 : 1;
        }
        if (slots > MAX_CONSTRUCTOR_SLOTS) {
            problem(type.getDefinition(), "The record of " + type.getName() + " would need " + slots + " constructor parameter slots, more than the "
                + MAX_CONSTRUCTOR_SLOTS + " the JVM allows (two for a long or a double). " + advice);
        }
    }

    private void problem(@Nullable Node<?> definition, String message) {
        problems.add(Problem.of(definition == null ? null : definition.getSourceLocation(), null, message));
    }

    /**
     * The field that uses a type.
     *
     * @param type       the type that has the field
     * @param field      the field
     * @param definition the definition of the field, if the schema has it
     */
    private record Position(String type, String field, @Nullable Node<?> definition) {

        String coordinates() {
            return type + "." + field;
        }
    }
}
