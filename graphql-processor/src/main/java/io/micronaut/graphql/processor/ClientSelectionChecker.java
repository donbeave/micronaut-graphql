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
package io.micronaut.graphql.processor;

import graphql.introspection.Introspection;
import graphql.language.Argument;
import graphql.language.AstPrinter;
import graphql.language.BooleanValue;
import graphql.language.Directive;
import graphql.language.DirectivesContainer;
import graphql.language.Field;
import graphql.language.FragmentDefinition;
import graphql.language.FragmentSpread;
import graphql.language.InlineFragment;
import graphql.language.OperationDefinition;
import graphql.language.SelectionSet;
import graphql.language.SourceLocation;
import graphql.language.TypeName;
import graphql.language.Value;
import graphql.language.VariableReference;
import graphql.schema.GraphQLCompositeType;
import graphql.schema.GraphQLEnumType;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLFieldsContainer;
import graphql.schema.GraphQLInterfaceType;
import graphql.schema.GraphQLList;
import graphql.schema.GraphQLNonNull;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLOutputType;
import graphql.schema.GraphQLScalarType;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLType;
import graphql.schema.GraphQLTypeUtil;
import graphql.schema.GraphQLUnionType;
import io.micronaut.inject.ast.ClassElement;
import io.micronaut.inject.ast.Element;
import io.micronaut.inject.ast.MethodElement;
import io.micronaut.inject.ast.ParameterElement;
import io.micronaut.inject.ast.PropertyElement;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks the return type of a {@code @GraphQLClient} method against the fields selected by its
 * GraphQL operation, including fragments, {@code @skip}, {@code @include}, and {@code @defer}.
 *
 * @since 6.0.0
 */
final class ClientSelectionChecker {

    private static final int MAX_VARIABLES = 10;
    private static final String TYPENAME = "__typename";

    private final ClientOperationChecker parent;
    private final @Nullable GraphQLSchema schema;
    private final OperationDefinition operation;
    private final MethodElement method;
    private final Map<String, FragmentDefinition> fragments;
    private final Set<String> reportedCycles = new HashSet<>();
    // the selection sets of the operation that __typename is added to, in the order they are found
    private final Set<SourceLocation> typenames = new LinkedHashSet<>();
    private boolean elements;
    // whether what the method gives may lack a deferred field: a value given before the last payload
    // does, and a response may have the error of the field in its place
    private boolean deferredMayBeMissing = true;

    ClientSelectionChecker(ClientOperationChecker parent,
                           @Nullable GraphQLSchema schema,
                           OperationDefinition operation,
                           MethodElement method,
                           Map<String, FragmentDefinition> fragments) {
        this.parent = parent;
        this.schema = schema;
        this.operation = operation;
        this.method = method;
        this.fragments = fragments;
    }

    boolean isElements() {
        return elements;
    }

    /**
     * @return where each selection set begins that needs {@code __typename} added to it
     */
    List<SourceLocation> typenames() {
        return List.copyOf(typenames);
    }

    /**
     * Fails for a field that takes the response key of {@code __typename}, which is read as the type
     * of its object.
     */
    void checkTypenameAliases() {
        checkTypenameAliases(operation.getSelectionSet(), new HashSet<>());
    }

    private void checkTypenameAliases(SelectionSet selectionSet, Set<String> spread) {
        for (graphql.language.Selection<?> selection : selectionSet.getSelections()) {
            switch (selection) {
                case Field field -> {
                    if (TYPENAME.equals(field.getAlias()) && !TYPENAME.equals(field.getName())) {
                        parent.fail("The operation of " + parent.describe() + " gives the field " + field.getName() + " the alias "
                            + TYPENAME + ", which is the name of the type of an object in a response. Use another alias");
                    }
                    if (field.getSelectionSet() != null) {
                        checkTypenameAliases(field.getSelectionSet(), spread);
                    }
                }
                case InlineFragment inline -> checkTypenameAliases(inline.getSelectionSet(), spread);
                case FragmentSpread fragmentSpread when fragments.containsKey(fragmentSpread.getName())
                    && spread.add(fragmentSpread.getName()) ->
                    checkTypenameAliases(fragments.get(fragmentSpread.getName()).getSelectionSet(), spread);
                default -> {
                    // a spread of a fragment that is unknown or already walked
                }
            }
        }
    }

    void checkFragmentCycles() {
        checkFragmentCycles(operation.getSelectionSet(), new LinkedHashSet<>(), new HashSet<>());
    }

    @Nullable List<String> checkResult() {
        Returned returned = returned();
        if (returned != null) {
            deferredMayBeMissing = returned.deferredMayBeMissing();
        }
        Selected selected = returned == null ? null : select();
        if (selected == null) {
            return null;
        }
        elements = returned.mayGiveElements() && !JavaTypes.isCollection(returned.type())
            && (selected.type() == null || GraphQLTypeUtil.unwrapNonNull(selected.type()) instanceof GraphQLList);
        if (elements) {
            // the client gives the elements that have deferred fields once the last payload has arrived
            deferredMayBeMissing = false;
        }
        if (returned.isVoid() || schema == null || selected.type() == null) {
            return selected.path();
        }
        GraphQLOutputType resultType = selected.type();
        if (selected.nullable()) {
            resultType = (GraphQLOutputType) GraphQLTypeUtil.unwrapNonNull(resultType);
        }
        if (elements) {
            resultType = (GraphQLOutputType) ((GraphQLList) GraphQLTypeUtil.unwrapNonNull(resultType)).getWrappedType();
        }
        checkOutput(resultType, selected.selections(), returned.type(), returned.nonNull(), selected.what(),
            "the return type of " + parent.describe());
        return selected.path();
    }

    /**
     * @return the type of the value that the method returns, or null if it cannot return it that way
     */
    private @Nullable Returned returned() {
        boolean subscription = operation.getOperation() == OperationDefinition.Operation.SUBSCRIPTION;
        ClassElement type = method.getGenericReturnType();
        if (JavaTypes.isBlockingFuture(type)) {
            parent.fail("A method of a @GraphQLClient cannot return a Future that is not a CompletionStage. Return a CompletionStage, a"
                + " Publisher, or the value itself");
            return null;
        }
        boolean multi = JavaTypes.isMulti(type);
        if (subscription && !multi) {
            parent.fail("The operation of " + parent.describe() + " is a subscription, so the method returns a Publisher of the values of its"
                + " events, such as a Flux, not " + type.getName());
            return null;
        }
        // an empty publisher, or a stage completed with null, gives no value
        boolean nonNull = false;
        if (multi) {
            type = JavaTypes.elementType(type);
        } else if (JavaTypes.isSingle(type)) {
            type = GraphQLApiVisitor.unwrapSingle(type);
        } else {
            nonNull = isNonNullValue(type);
        }
        boolean isVoid = !type.isArray() && ClientOperationChecker.VOID.contains(type.getName());
        if (isVoid && subscription) {
            parent.fail("The subscription of " + parent.describe() + " returns a Publisher of the values of its events, not of " + type.getName());
            return null;
        }
        boolean response = JavaTypes.isNamed(type, GraphQLClientVisitor.GRAPHQL_RESPONSE);
        if (response) {
            type = type.getFirstTypeArgument().orElse(ClassElement.of(Object.class));
        }
        boolean optional = JavaTypes.isNamed(type, JavaTypes.OPTIONAL);
        return new Returned(optional ? JavaTypes.elementType(type) : type, nonNull && !response && !optional, isVoid,
            multi && !subscription && !response && !isVoid, multi || response);
    }

    private boolean isNonNullValue(ClassElement type) {
        return method.isSuspend() ? JavaTypes.isNonNullType(type) : JavaTypes.isNonNull(method, type);
    }

    private @Nullable Selected select() {
        boolean hasPath = method.hasAnnotation(GraphQLClientVisitor.GRAPHQL_PATH);
        List<String> path = hasPath ? explicitPath() : List.of();
        if (path == null) {
            return null;
        }
        GraphQLObjectType root = schema == null ? null : rootType();
        if (schema != null && root == null) {
            parent.fail("The schema of the service has no " + operation.getOperation().name().toLowerCase() + " type for the operation of "
                + parent.describe());
            return null;
        }
        if (!hasPath) {
            Set<String> keys = root == null ? syntacticKeys(operation.getSelectionSet())
                : collect(root, rootSelections()).keySet();
            if (keys.size() == 1) {
                path = List.copyOf(keys);
            }
        }
        return root == null ? selectWithoutSchema(path) : select(root, path);
    }

    /**
     * @return the response keys of the {@code @GraphQLPath} of the method, or null if it is not valid
     */
    private @Nullable List<String> explicitPath() {
        String value = method.stringValue(GraphQLClientVisitor.GRAPHQL_PATH).orElse("").strip();
        if (value.isEmpty()) {
            return List.of();
        }
        List<String> path = List.of(value.split("\\.", -1));
        for (String key : path) {
            if (!key.matches("[_A-Za-z][_0-9A-Za-z]*")) {
                parent.fail("The @GraphQLPath " + value + " of " + parent.describe() + " is not a path of response keys separated by dots,"
                    + " such as book.author");
                return null;
            }
        }
        return path;
    }

    /**
     * Without a schema, the keys of the path are only looked up in the document.
     */
    private @Nullable Selected selectWithoutSchema(List<String> path) {
        List<SelectionSet> selections = List.of(operation.getSelectionSet());
        for (int i = 0; i < path.size(); i++) {
            if (!syntacticKeys(selections).contains(path.get(i))) {
                parent.fail(notSelected(path, i));
                return null;
            }
            selections = syntacticSelections(selections, path.get(i));
        }
        return new Selected(path, null, rootSelections(), false, describeData());
    }

    private @Nullable Selected select(GraphQLObjectType root, List<String> path) {
        GraphQLOutputType type = GraphQLNonNull.nonNull(root);
        Selections branches = rootSelections();
        String what = describeData();
        boolean nullable = false;
        for (int i = 0; i < path.size(); i++) {
            String key = path.get(i);
            GraphQLCompositeType composite = compositeType(type, path, i);
            if (composite == null) {
                return null;
            }
            Map<String, Selection> fields = collect(composite, branches);
            Selection selection = fields.get(key);
            if (selection == null) {
                parent.fail(notSelected(path, i) + ". It selects " + String.join(", ", fields.keySet()));
                return null;
            }
            what = describe(composite, key, selection);
            type = selection.type();
            nullable = nullable || selection.conditional() || !GraphQLTypeUtil.isNonNull(type);
            branches = selection.selections();
        }
        return new Selected(path, type, branches, nullable, what);
    }

    /**
     * @return the type whose field the key of a path at an index selects, or null if it has no fields
     */
    private @Nullable GraphQLCompositeType compositeType(GraphQLOutputType type, List<String> path, int index) {
        GraphQLType unwrapped = GraphQLTypeUtil.unwrapNonNull(type);
        if (unwrapped instanceof GraphQLCompositeType composite) {
            return composite;
        }
        String walked = String.join(".", path.subList(0, index));
        parent.fail("The path " + String.join(".", path) + " of " + parent.describe() + " goes through " + (unwrapped instanceof GraphQLList
            ? "the list " + walked + ". A path selects the fields of objects" : walked + ", which has no fields"));
        return null;
    }

    private String notSelected(List<String> path, int index) {
        return "The operation of " + parent.describe() + " selects no field " + path.get(index)
            + (index == 0 ? "" : " in " + String.join(".", path.subList(0, index))) + " for the path of the value it returns";
    }

    private String describeData() {
        return "The data of the operation of " + parent.describe();
    }

    private static String describe(GraphQLCompositeType type, String key, Selection selection) {
        return "The field " + type.getName() + "." + selection.name() + (key.equals(selection.name()) ? "" : " (" + key + ")");
    }

    private @Nullable GraphQLObjectType rootType() {
        return switch (operation.getOperation()) {
            case QUERY -> schema.getQueryType();
            case MUTATION -> schema.getMutationType();
            case SUBSCRIPTION -> schema.getSubscriptionType();
        };
    }

    private void checkOutput(GraphQLOutputType type, Selections selections, ClassElement declaredType, boolean nonNull,
                             String what, String javaWhat) {
        ClassElement javaType = declaredType;
        boolean javaNonNull = nonNull;
        if (JavaTypes.isNamed(javaType, JavaTypes.OPTIONAL)) {
            javaType = JavaTypes.elementType(javaType);
            javaNonNull = false;
        }
        if (type instanceof GraphQLNonNull nonNullType) {
            checkOutputValue((GraphQLOutputType) nonNullType.getWrappedType(), selections, javaType, what, javaWhat);
        } else if (javaType.isPrimitive() && !javaType.isArray()) {
            parent.fail(what + " is nullable in the schema, but " + javaWhat + " is the primitive type " + javaType.getName()
                + ", which cannot be null. Use its wrapper type");
        } else if (javaNonNull) {
            parent.fail(what + " is nullable in the schema, but " + javaWhat + " is declared non-null");
        } else {
            checkOutputValue(type, selections, javaType, what, javaWhat);
        }
    }

    private void checkOutputValue(GraphQLOutputType schemaType, Selections selections, ClassElement javaType, String what,
                                  String javaWhat) {
        if (ClientOperationChecker.isUntyped(javaType) || !javaType.isArray() && JavaTypes.isMap(javaType) && schemaType instanceof GraphQLCompositeType) {
            // the value of an object, as a map of its fields
            return;
        }
        boolean collection = JavaTypes.isCollection(javaType);
        if (collection && !(schemaType instanceof GraphQLList) && !ClientOperationChecker.isCustomScalar(schemaType)) {
            parent.fail(what + " is not a list in the schema, but " + javaWhat + " is a collection, "
                + (javaType.isArray() ? JavaTypes.describe(javaType) : javaType.getName()));
            return;
        }
        switch (schemaType) {
            case GraphQLList list when collection -> {
                ClassElement element = JavaTypes.elementType(javaType);
                checkOutput((GraphQLOutputType) list.getWrappedType(), selections, element,
                    JavaTypes.isNonNullType(element), what + " element", javaWhat + " element");
            }
            case GraphQLList ignored -> parent.fail(what + " is a list in the schema, but " + javaWhat + " is " + javaType.getName()
                + ", which is not a collection");
            case GraphQLScalarType scalar -> parent.checkScalarOutput(scalar, javaType, what, javaWhat);
            case GraphQLEnumType enumType -> checkEnum(enumType, javaType, what, javaWhat);
            case GraphQLCompositeType composite -> checkObject(composite, selections, javaType, what, javaWhat);
            default -> {
                // a schema has no other output type
            }
        }
    }

    private void checkEnum(GraphQLEnumType enumType, ClassElement javaType, String what, String javaWhat) {
        if (javaType.isEnum()) {
            Set<String> constants = new HashSet<>(ClientOperationChecker.enumConstants(javaType));
            for (String value : ClientOperationChecker.enumValues(enumType)) {
                if (!constants.contains(value)) {
                    parent.fail(what + " is the enum " + enumType.getName() + ", whose value " + value + " " + javaType.getName()
                        + " has no constant for");
                }
            }
        } else if (!javaType.getName().equals("java.lang.String")) {
            parent.fail(what + " is the enum " + enumType.getName() + " in the schema, but " + javaWhat + " is " + javaType.getName()
                + ", which is neither an enum nor a String");
        }
    }

    private void checkObject(GraphQLCompositeType schemaType, Selections selections, ClassElement type, String what,
                             String javaWhat) {
        if (!ClientOperationChecker.isBean(type)) {
            parent.fail(what + " is the type " + schemaType.getName() + " in the schema, but " + javaWhat + " is " + type.getName()
                + ", which is not a class with properties");
            return;
        }
        if (type.isInterface() || type.isAbstract()) {
            checkPolymorphic(schemaType, selections, type, what, javaWhat);
            return;
        }
        requireDeserializable(schemaType, type, what);
        checkProperties(schemaType, collect(schemaType, selections), type, what, false);
    }

    /**
     * Checks an interface or abstract class, whose subtype the JSON mapper picks.
     */
    private void checkPolymorphic(GraphQLCompositeType schemaType, Selections selections, ClassElement type, String what,
                                  String javaWhat) {
        String mismatch = what + " is the " + kind(schemaType) + " " + schemaType.getName() + " in the schema, but " + javaWhat
            + " is " + type.getName();
        if (parent.replacesTypeInfo(type)) {
            return;
        }
        PolymorphicType polymorphic = PolymorphicType.of(type, parent::classElement, parent.serde).orElse(null);
        if (polymorphic == null) {
            if (!PolymorphicType.isAnnotated(type) && !ClientOperationChecker.hasOwnDeserialization(type)) {
                parent.warn(mismatch + ", an " + (type.isInterface() ? "interface" : "abstract class") + " without a @JsonTypeInfo"
                    + " that names a property, so the client may not know which class to read");
            }
            return;
        }
        String property = polymorphic.property();
        Map<GraphQLObjectType, Map<String, Selection>> selected = selectedByObject(schemaType, selections);
        List<String> missing = missing(polymorphic, selected);
        // only where the value cannot be read otherwise, so that no other document changes
        if (!missing.isEmpty() && polymorphic.defaultImpl() == null && property.equals(TYPENAME)) {
            Map<GraphQLObjectType, Map<String, Selection>> added = addTypename(schemaType, selections, selected, missing, polymorphic);
            if (added != null) {
                selected = added;
                missing = List.of();
            }
        }
        if (!missing.isEmpty()) {
            String message = mismatch + ", whose @JsonTypeInfo reads the class of a value from the property " + property
                + ", which the operation of " + parent.describe() + " does not always select for " + String.join(", ", missing);
            if (polymorphic.defaultImpl() != null) {
                parent.warn(message + ", so such a value is read as "
                    + (polymorphic.defaultImpl().equals(Void.class.getName()) ? "null" : polymorphic.defaultImpl()));
            } else if (property.equals(TYPENAME)) {
                parent.fail(message + ". Select " + TYPENAME + ": it is added only to a selection that the operation writes itself,"
                    + " outside its fragments, and never beside a " + TYPENAME + " under a condition");
            } else {
                parent.fail(message + ". Select " + (property.startsWith("@") ? "__typename, and set it as the property of @JsonTypeInfo"
                    : property));
            }
        }
        checkTypeNameAlias(polymorphic, selected.values(), mismatch);
        if (polymorphic.byName()) {
            checkSubtypes(polymorphic, selected, type, what, javaWhat);
        }
    }

    private Map<GraphQLObjectType, Map<String, Selection>> selectedByObject(GraphQLCompositeType type, Selections selections) {
        Map<GraphQLObjectType, Map<String, Selection>> selected = new LinkedHashMap<>();
        for (GraphQLObjectType object : objectTypes(type)) {
            selected.put(object, collect(object, selections));
        }
        return selected;
    }

    /**
     * @return the object types for which the property that names the subtype may be left out
     */
    private static List<String> missing(PolymorphicType polymorphic, Map<GraphQLObjectType, Map<String, Selection>> selected) {
        // a type that has no subtype cannot be read, whatever the operation selects for it
        List<GraphQLObjectType> modelled = selected.keySet().stream()
            .filter(object -> polymorphic.subtypes().containsKey(object.getName())).toList();
        List<String> missing = new ArrayList<>();
        for (GraphQLObjectType object : modelled.isEmpty() ? selected.keySet() : modelled) {
            Selection selection = selected.get(object).get(polymorphic.property());
            if (selection == null || selection.conditional()) {
                missing.add(object.getName());
            }
        }
        return missing;
    }

    /**
     * Adds {@code __typename} to the selection sets of a value that the operation writes itself:
     * a fragment definition, which other operations may spread, is not changed. A
     * {@code __typename} that the operation selects under a condition is left as it is.
     *
     * @return the fields of each object type with {@code __typename} added, or null if adding it
     * does not give it to each of the missing types
     */
    private @Nullable Map<GraphQLObjectType, Map<String, Selection>> addTypename(
        GraphQLCompositeType type, Selections selections, Map<GraphQLObjectType, Map<String, Selection>> selected,
        List<String> missing, PolymorphicType polymorphic) {
        boolean conditional = selected.entrySet().stream()
            .anyMatch(entry -> missing.contains(entry.getKey().getName()) && entry.getValue().containsKey(TYPENAME));
        if (conditional) {
            return null;
        }
        Set<SelectionSet> written = Collections.newSetFromMap(new IdentityHashMap<>());
        addWritten(operation.getSelectionSet(), written);
        List<SourceLocation> locations = new ArrayList<>();
        List<Occurrence> occurrences = new ArrayList<>();
        for (Occurrence occurrence : selections.occurrences()) {
            SelectionSet selectionSet = occurrence.selectionSet();
            if (written.contains(selectionSet) && selectionSet.getSelections().stream().noneMatch(ClientSelectionChecker::isTypename)) {
                locations.add(selectionSet.getSourceLocation());
                List<graphql.language.Selection> added = new ArrayList<>(selectionSet.getSelections());
                added.add(new Field(TYPENAME));
                occurrences.add(new Occurrence(selectionSet.transform(builder -> builder.selections(added)), occurrence.conditions()));
            } else {
                occurrences.add(occurrence);
            }
        }
        Map<GraphQLObjectType, Map<String, Selection>> result =
            selectedByObject(type, new Selections(occurrences, selections.depth()));
        if (!missing(polymorphic, result).isEmpty()) {
            return null;
        }
        typenames.addAll(locations);
        return result;
    }

    private static void addWritten(SelectionSet selectionSet, Set<SelectionSet> written) {
        written.add(selectionSet);
        for (graphql.language.Selection<?> selection : selectionSet.getSelections()) {
            if (selection instanceof Field field && field.getSelectionSet() != null) {
                addWritten(field.getSelectionSet(), written);
            } else if (selection instanceof InlineFragment inline) {
                addWritten(inline.getSelectionSet(), written);
            }
        }
    }

    private static boolean isTypename(graphql.language.Selection<?> selection) {
        return selection instanceof Field field && field.getResultKey().equals(TYPENAME) && field.getDirectives().isEmpty();
    }

    /**
     * Another field under the alias {@code __typename} does not give the name of the type.
     */
    private void checkTypeNameAlias(PolymorphicType polymorphic, Collection<Map<String, Selection>> selected, String mismatch) {
        String typeName = Introspection.TypeNameMetaFieldDef.getName();
        if (!polymorphic.property().equals(typeName)) {
            return;
        }
        selected.stream()
            .map(fields -> fields.get(typeName))
            .filter(selection -> selection != null && !selection.name().equals(typeName))
            .findFirst()
            .ifPresent(selection -> {
                String message = mismatch + ", whose @JsonTypeInfo reads the class of a value from the property " + typeName
                    + ", but the operation of " + parent.describe() + " gives that key to the field " + selection.name();
                if (polymorphic.byName() && polymorphic.defaultImpl() == null) {
                    parent.fail(message + ". Select __typename without an alias");
                } else {
                    parent.warn(message);
                }
            });
    }

    /**
     * Checks the subtypes of a polymorphic type against the object types that their names are,
     * which is known only when the property that names them is {@code __typename}.
     */
    private void checkSubtypes(PolymorphicType polymorphic, Map<GraphQLObjectType, Map<String, Selection>> selected,
                               ClassElement type, String what, String javaWhat) {
        boolean typeNames = selected.values().stream()
            .map(fields -> fields.get(polymorphic.property()))
            .anyMatch(selection -> selection != null && selection.name().equals(TYPENAME));
        if (!typeNames) {
            return;
        }
        selected.forEach((object, fields) -> {
            ClassElement subtype = polymorphic.subtypes().get(object.getName());
            if (subtype == null) {
                if (polymorphic.defaultImpl() == null && !polymorphic.subtypes().isEmpty() && !polymorphic.open()) {
                    parent.warn(what + " can be the type " + object.getName() + " in the schema, but " + type.getName() + ", which "
                        + javaWhat + " is, has no subtype of that name, so a response with one cannot be read. Add the subtype, or a"
                        + " defaultImpl to @JsonTypeInfo");
                }
            } else if (fields.containsKey(polymorphic.property())) {
                requireDeserializable(object, subtype, what);
                if (!parent.replacesTypeInfo(subtype)) {
                    checkProperties(object, fields, subtype, what, true);
                }
            }
        });
        // a hierarchy may serve several fields, so only a name that no object has is likely a mistake
        polymorphic.subtypes().forEach((name, subtype) -> {
            if (!(schema.getType(name) instanceof GraphQLObjectType)) {
                parent.warn(what + " is read into " + type.getName() + " in the schema, but the schema has no object type " + name
                    + ", which is the name of its subtype " + subtype.getName());
            }
        });
    }

    private void requireDeserializable(GraphQLCompositeType schemaType, ClassElement type, String what) {
        if (!parent.isDeserializable(type)) {
            parent.requireImport(type, what + " has the type " + schemaType.getName() + ", whose values the client reads into "
                + type.getName() + " with Micronaut Serialization, but it is not annotated with @Serdeable");
        }
    }

    private void checkProperties(GraphQLCompositeType schemaType, Map<String, Selection> selected, ClassElement type, String what,
                                 boolean subtype) {
        readProperties(type).forEach((name, property) -> {
            Selection selection = selected.get(name);
            if (selection == null) {
                String message = "The property " + property.getName() + " of " + type.getName() + " is not selected: the operation of "
                    + parent.describe() + " selects no field " + name + " of " + schemaType.getName() + (selected.isEmpty() ? ""
                    : ", only " + String.join(", ", selected.keySet())) + ". Select it, or remove the property";
                // a subtype that lacks a nullable property is read without it
                ClassElement propertyType = propertyType(property);
                if (subtype && !propertyType.isPrimitive() && !JavaTypes.isNonNull(property, propertyType)) {
                    parent.warn(message);
                } else {
                    parent.fail(message);
                }
            } else {
                checkProperty(selection, describe(schemaType, name, selection), property,
                    "the property " + property.getName() + " of " + type.getSimpleName());
            }
        });
    }

    private static ClassElement propertyType(Element property) {
        return property instanceof ParameterElement parameter ? parameter.getGenericType()
            : ((PropertyElement) property).getGenericType();
    }

    private static String kind(GraphQLCompositeType type) {
        return switch (type) {
            case GraphQLInterfaceType ignored -> "interface";
            case GraphQLUnionType ignored -> "union";
            default -> "type";
        };
    }

    /**
     * @return the object types that a value of a type may be
     */
    private List<GraphQLObjectType> objectTypes(GraphQLCompositeType type) {
        return switch (type) {
            case GraphQLObjectType object -> List.of(object);
            case GraphQLInterfaceType anInterface -> schema.getImplementations(anInterface);
            case GraphQLUnionType union -> union.getTypes().stream().map(GraphQLObjectType.class::cast).toList();
            default -> List.of();
        };
    }

    private void checkProperty(Selection selection, String fieldWhat, Element property, String propertyWhat) {
        ClassElement propertyType = propertyType(property);
        boolean nonNull = JavaTypes.isNonNull(property, propertyType);
        GraphQLOutputType fieldType = selection.type();
        if (selection.conditional() && fieldType instanceof GraphQLNonNull nonNullType) {
            // a field of a fragment on another type, or under @skip, @include, or @defer, can be missing
            String missing = fieldWhat + " may be left out of the response, as it is selected under @skip, @include, or @defer, or in a"
                + " fragment on another type, but " + propertyWhat;
            if (propertyType.isPrimitive() && !propertyType.isArray()) {
                parent.fail(missing + " is the primitive type " + propertyType.getName() + ", which cannot be null. Use its wrapper type");
                return;
            }
            if (nonNull) {
                parent.fail(missing + " is declared non-null");
                return;
            }
            fieldType = (GraphQLOutputType) nonNullType.getWrappedType();
        }
        checkOutput(fieldType, selection.selections(), propertyType, nonNull, fieldWhat, propertyWhat);
    }

    private static Map<String, Element> readProperties(ClassElement type) {
        Map<String, Element> properties = new LinkedHashMap<>();
        Map<String, PropertyElement> beanProperties = new HashMap<>();
        for (PropertyElement property : JavaTypes.beanProperties(type)) {
            beanProperties.put(property.getName(), property);
        }
        type.getPrimaryConstructor().ifPresent(constructor -> {
            for (ParameterElement parameter : constructor.getParameters()) {
                PropertyElement property = beanProperties.get(parameter.getName());
                if (ClientOperationChecker.isIgnored(parameter) || property != null && ClientOperationChecker.isIgnored(property)) {
                    continue;
                }
                String name = ClientOperationChecker.jsonName(parameter,
                    property == null ? parameter.getName() : ClientOperationChecker.jsonName(property, parameter.getName()));
                properties.put(name, parameter);
            }
        });
        for (PropertyElement property : beanProperties.values()) {
            if (property.isReadOnly() || ClientOperationChecker.isIgnored(property)) {
                continue;
            }
            properties.putIfAbsent(ClientOperationChecker.jsonName(property, property.getName()), property);
        }
        return properties;
    }

    private Selections rootSelections() {
        return new Selections(List.of(new Occurrence(operation.getSelectionSet(), Set.of())), 0);
    }

    private Map<String, Selection> collect(GraphQLCompositeType parentType, Selections parents) {
        return collect(parentType, null, parents);
    }

    /**
     * @return the fields of an object of one type, without those of the fragments that do not apply to it
     */
    private Map<String, Selection> collect(GraphQLObjectType object, Selections parents) {
        return collect(object, object, parents);
    }

    private Map<String, Selection> collect(GraphQLCompositeType parentType, @Nullable GraphQLObjectType only, Selections parents) {
        Map<String, Gathered> gathered = new LinkedHashMap<>();
        for (Occurrence occurrence : parents.occurrences()) {
            gather(parentType, only, occurrence.selectionSet(), occurrence.conditions(), parents.depth(), gathered, new HashSet<>());
        }
        Map<String, Selection> fields = new LinkedHashMap<>();
        for (Map.Entry<String, Gathered> entry : gathered.entrySet()) {
            Gathered field = entry.getValue();
            boolean guaranteed = parents.occurrences().stream()
                .allMatch(parentOccurrence -> guaranteed(parentOccurrence.conditions(), field.occurrences()));
            List<Occurrence> withSelections = field.occurrences().stream().filter(o -> o.selectionSet() != null).toList();
            fields.put(entry.getKey(), new Selection(field.name(), field.type(), new Selections(withSelections, parents.depth() + 1),
                !guaranteed));
        }
        return fields;
    }

    private static boolean guaranteed(Set<Condition> parentConditions, List<Occurrence> occurrences) {
        Map<String, Boolean> fixed = new HashMap<>();
        for (Condition condition : parentConditions) {
            if (condition instanceof Literal literal) {
                Boolean previous = fixed.putIfAbsent(literal.variable(), literal.value());
                if (previous != null && previous != literal.value()) {
                    return true;
                }
            }
        }
        List<String> free = occurrences.stream()
            .flatMap(occurrence -> occurrence.conditions().stream())
            .filter(Literal.class::isInstance)
            .map(condition -> ((Literal) condition).variable())
            .filter(variable -> !fixed.containsKey(variable))
            .distinct()
            .toList();
        if (free.size() > MAX_VARIABLES) {
            return occurrences.stream().anyMatch(occurrence -> parentConditions.containsAll(occurrence.conditions()));
        }
        for (int assignment = 0; assignment < 1 << free.size(); assignment++) {
            Map<String, Boolean> values = new HashMap<>(fixed);
            for (int i = 0; i < free.size(); i++) {
                values.put(free.get(i), (assignment >> i & 1) == 1);
            }
            if (occurrences.stream().noneMatch(occurrence -> holds(occurrence.conditions(), parentConditions, values))) {
                return false;
            }
        }
        return true;
    }

    private static boolean holds(Set<Condition> conditions, Set<Condition> parentConditions, Map<String, Boolean> values) {
        for (Condition condition : conditions) {
            boolean holds = condition instanceof Literal literal
                ? values.get(literal.variable()) == literal.value()
                : parentConditions.contains(condition);
            if (!holds) {
                return false;
            }
        }
        return true;
    }

    private void gather(GraphQLCompositeType parentType, @Nullable GraphQLObjectType only, SelectionSet selectionSet,
                        Set<Condition> conditions, int depth, Map<String, Gathered> fields, Set<String> visited) {
        for (graphql.language.Selection<?> selection : selectionSet.getSelections()) {
            Set<Condition> here = withDirectives(conditions, selection);
            if (selection instanceof Field field) {
                GraphQLOutputType type = fieldType(parentType, field.getName());
                if (type != null) {
                    fields.computeIfAbsent(field.getResultKey(), key -> new Gathered(field.getName(), type, new ArrayList<>()))
                        .occurrences().add(new Occurrence(field.getSelectionSet(), here));
                }
            } else if (selection instanceof InlineFragment fragment) {
                TypeName condition = fragment.getTypeCondition();
                GraphQLCompositeType fragmentType = condition == null ? parentType : compositeType(condition.getName(), parentType);
                if (only == null || appliesTo(fragmentType, only)) {
                    gather(fragmentType, only, fragment.getSelectionSet(),
                        only == null ? withTypeCondition(here, fragmentType, parentType, depth) : here, depth, fields, visited);
                }
            } else if (selection instanceof FragmentSpread spread && fragments.containsKey(spread.getName())
                && visited.add(spread.getName())) {
                FragmentDefinition fragment = fragments.get(spread.getName());
                GraphQLCompositeType fragmentType = compositeType(fragment.getTypeCondition().getName(), parentType);
                if (only == null || appliesTo(fragmentType, only)) {
                    gather(fragmentType, only, fragment.getSelectionSet(),
                        only == null ? withTypeCondition(here, fragmentType, parentType, depth) : here, depth, fields, visited);
                }
                visited.remove(spread.getName());
            }
        }
    }

    private boolean appliesTo(GraphQLCompositeType fragmentType, GraphQLObjectType object) {
        return fragmentType instanceof GraphQLObjectType ? fragmentType.getName().equals(object.getName())
            : schema.isPossibleType(fragmentType, object);
    }

    /**
     * @return the type of a field, one of introspection included, or null if the type has no such field
     */
    private @Nullable GraphQLOutputType fieldType(GraphQLCompositeType parentType, String name) {
        if (name.equals(Introspection.TypeNameMetaFieldDef.getName())) {
            return Introspection.TypeNameMetaFieldDef.getType();
        }
        if (name.equals(Introspection.SchemaMetaFieldDef.getName()) && isQueryType(parentType)) {
            return Introspection.SchemaMetaFieldDef.getType();
        }
        if (name.equals(Introspection.TypeMetaFieldDef.getName()) && isQueryType(parentType)) {
            return Introspection.TypeMetaFieldDef.getType();
        }
        GraphQLFieldDefinition definition = parentType instanceof GraphQLFieldsContainer container
            ? container.getFieldDefinition(name) : null;
        return definition == null ? null : definition.getType();
    }

    private Set<Condition> withDirectives(Set<Condition> conditions, graphql.language.Selection<?> selection) {
        if (!(selection instanceof DirectivesContainer<?> container)) {
            return conditions;
        }
        Set<Condition> here = conditions;
        for (Directive directive : container.getDirectives()) {
            Condition condition = condition(directive, selection);
            if (condition != null) {
                here = here == conditions ? new HashSet<>(conditions) : here;
                here.add(condition);
            }
        }
        return here;
    }

    /**
     * @return the condition under which a directive leaves a selection in the response, or null if it always does
     */
    private @Nullable Condition condition(Directive directive, graphql.language.Selection<?> selection) {
        Argument argument = directive.getArgument("if");
        Value<?> value = argument == null ? null : argument.getValue();
        return switch (directive.getName()) {
            case "include" -> condition(directive, value, true);
            case "skip" -> condition(directive, value, false);
            // each deferred fragment arrives on its own, so each is a condition of its own: a
            // fragment deferred in another one is not there when the outer one arrives
            case "defer" -> !deferredMayBeMissing || value instanceof BooleanValue constant && !constant.isValue() ? null
                : new Atom("@defer " + location(selection));
            default -> null;
        };
    }

    private static @Nullable Condition condition(Directive directive, @Nullable Value<?> value, boolean include) {
        if (value instanceof VariableReference variable) {
            return new Literal(variable.getName(), include);
        }
        if (value instanceof BooleanValue constant && constant.isValue() == include) {
            return null;
        }
        return new Atom(AstPrinter.printAstCompact(directive));
    }

    private static String location(graphql.language.Selection<?> selection) {
        SourceLocation location = selection.getSourceLocation();
        return location == null ? "#" + System.identityHashCode(selection)
            : "at " + location.getLine() + ":" + location.getColumn() + (location.getSourceName() == null ? "" : " of " + location.getSourceName());
    }

    private Set<Condition> withTypeCondition(Set<Condition> conditions, GraphQLCompositeType fragmentType,
                                             GraphQLCompositeType parentType, int depth) {
        if (covers(fragmentType, parentType)) {
            return conditions;
        }
        Set<Condition> here = new HashSet<>(conditions);
        here.add(new Atom("... on " + fragmentType.getName() + " at " + depth));
        return here;
    }

    private boolean isQueryType(GraphQLCompositeType type) {
        GraphQLObjectType query = schema.getQueryType();
        return query != null && query.getName().equals(type.getName());
    }

    private GraphQLCompositeType compositeType(String name, GraphQLCompositeType fallback) {
        return schema.getType(name) instanceof GraphQLCompositeType composite ? composite : fallback;
    }

    /**
     * @return whether a fragment applies to each object the parent type may be
     */
    private boolean covers(GraphQLCompositeType fragmentType, GraphQLCompositeType parentType) {
        if (fragmentType.getName().equals(parentType.getName())) {
            return true;
        }
        return objectTypes(parentType).stream().allMatch(object -> appliesTo(fragmentType, object));
    }

    private Set<String> syntacticKeys(SelectionSet selectionSet) {
        return syntacticKeys(List.of(selectionSet));
    }

    private Set<String> syntacticKeys(List<SelectionSet> selectionSets) {
        Set<String> keys = new LinkedHashSet<>();
        for (SelectionSet selectionSet : selectionSets) {
            syntacticKeys(selectionSet, keys, new LinkedHashSet<>());
        }
        return keys;
    }

    private void syntacticKeys(SelectionSet selectionSet, Set<String> keys, Set<String> active) {
        for (graphql.language.Selection<?> selection : selectionSet.getSelections()) {
            if (selection instanceof Field field) {
                keys.add(field.getResultKey());
            } else if (selection instanceof InlineFragment fragment) {
                syntacticKeys(fragment.getSelectionSet(), keys, active);
            } else if (selection instanceof FragmentSpread spread && fragments.containsKey(spread.getName())) {
                if (enter(spread, active)) {
                    syntacticKeys(fragments.get(spread.getName()).getSelectionSet(), keys, active);
                    active.remove(spread.getName());
                }
            }
        }
    }

    private List<SelectionSet> syntacticSelections(List<SelectionSet> selectionSets, String key) {
        List<SelectionSet> selections = new ArrayList<>();
        for (SelectionSet selectionSet : selectionSets) {
            syntacticSelections(selectionSet, key, selections, new LinkedHashSet<>());
        }
        return selections;
    }

    private void syntacticSelections(SelectionSet selectionSet, String key, List<SelectionSet> selections, Set<String> active) {
        for (graphql.language.Selection<?> selection : selectionSet.getSelections()) {
            if (selection instanceof Field field && field.getResultKey().equals(key) && field.getSelectionSet() != null) {
                selections.add(field.getSelectionSet());
            } else if (selection instanceof InlineFragment fragment) {
                syntacticSelections(fragment.getSelectionSet(), key, selections, active);
            } else if (selection instanceof FragmentSpread spread && fragments.containsKey(spread.getName())) {
                if (enter(spread, active)) {
                    syntacticSelections(fragments.get(spread.getName()).getSelectionSet(), key, selections, active);
                    active.remove(spread.getName());
                }
            }
        }
    }

    private void checkFragmentCycles(SelectionSet selectionSet, Set<String> active, Set<String> done) {
        for (graphql.language.Selection<?> selection : selectionSet.getSelections()) {
            if (selection instanceof Field field && field.getSelectionSet() != null) {
                checkFragmentCycles(field.getSelectionSet(), active, done);
            } else if (selection instanceof InlineFragment fragment) {
                checkFragmentCycles(fragment.getSelectionSet(), active, done);
            } else if (selection instanceof FragmentSpread spread && fragments.containsKey(spread.getName())
                && !done.contains(spread.getName()) && enter(spread, active)) {
                checkFragmentCycles(fragments.get(spread.getName()).getSelectionSet(), active, done);
                active.remove(spread.getName());
                done.add(spread.getName());
            }
        }
    }

    private boolean enter(FragmentSpread spread, Set<String> active) {
        String name = spread.getName();
        if (active.add(name)) {
            return true;
        }
        if (reportedCycles.add(name)) {
            List<String> cycle = new ArrayList<>(active);
            cycle = cycle.subList(cycle.indexOf(name), cycle.size());
            parent.fail("The fragment " + name + " of the document of " + parent.describe() + " spreads itself, through " + String.join(", ", cycle)
                + ", which GraphQL does not allow");
        }
        return false;
    }

    /**
     * What the method returns.
     *
     * @param type                 the type of the value, without the publisher, response or optional that gives it
     * @param nonNull              whether it is declared non-null
     * @param isVoid               whether there is no value
     * @param mayGiveElements      whether a publisher may give the elements of a list
     * @param deferredMayBeMissing whether a value may lack a deferred field, as others follow it or it comes with errors
     */
    private record Returned(ClassElement type, boolean nonNull, boolean isVoid, boolean mayGiveElements,
                            boolean deferredMayBeMissing) {
    }

    private record Selected(List<String> path, @Nullable GraphQLOutputType type, Selections selections, boolean nullable,
                            String what) {
    }

    private record Selection(String name, GraphQLOutputType type, Selections selections, boolean conditional) {
    }

    private record Selections(List<Occurrence> occurrences, int depth) {
    }

    private record Occurrence(@Nullable SelectionSet selectionSet, Set<Condition> conditions) {
    }

    private sealed interface Condition permits Literal, Atom {
    }

    private record Literal(String variable, boolean value) implements Condition {
    }

    private record Atom(String text) implements Condition {
    }

    private record Gathered(String name, GraphQLOutputType type, List<Occurrence> occurrences) {
    }
}
