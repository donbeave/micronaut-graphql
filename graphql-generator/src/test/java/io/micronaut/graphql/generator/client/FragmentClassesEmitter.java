package io.micronaut.graphql.generator.client;

import io.micronaut.graphql.generator.model.ClientModel;
import io.micronaut.graphql.generator.model.FragmentModel;
import io.micronaut.graphql.generator.model.GeneratorModel;
import io.micronaut.graphql.generator.model.OperationModel;
import io.micronaut.graphql.generator.model.SelectionModel;
import io.micronaut.graphql.generator.model.SelectionModel.FragmentSpreadModel;
import io.micronaut.graphql.generator.model.SelectionModel.SelectedField;
import io.micronaut.graphql.generator.model.SourceEmitter;
import io.micronaut.graphql.generator.model.SourceFile;
import io.micronaut.graphql.generator.model.SourceTarget;
import io.micronaut.graphql.generator.model.TypeRef;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A style with one class per named fragment: a selection has the fields it selects itself, and a component for each
 * fragment it spreads. The classes read themselves from the JSON of a response.
 *
 * <p>The component of a conditional spread is {@code null} when the object lacks a field that the fragment always has.
 * If all the fields of the fragment are nullable, it is {@code null} when the object has none of them, which does not
 * tell whether the fragment applied. The fields of nested selections are not looked at.</p>
 */
public final class FragmentClassesEmitter implements SourceEmitter {

    private static final String JSON = "java.util.Map<String, Object>";

    @Override
    public String name() {
        return "fragment-classes";
    }

    @Override
    public SourceTarget target() {
        return SourceTarget.CLIENT;
    }

    @Override
    public List<SourceFile> emit(GeneratorModel model) {
        ClientModel client = model.client();
        List<SourceFile> files = new ArrayList<>();
        for (OperationModel operation : client.operations()) {
            files.add(file(model, operation.data(), type(operation.data(), model, "")));
        }
        for (FragmentModel fragment : client.fragments()) {
            files.add(file(model, fragment.data(), type(fragment.data(), model, isIn(fragment))));
        }
        return files;
    }

    private static SourceFile file(GeneratorModel model, SelectionModel selection, String source) {
        return new SourceFile(model.packageName(), selection.javaName() + ".java",
            "package " + model.packageName() + ";\n\n" + source);
    }

    private static String type(SelectionModel selection, GeneratorModel model, String members) {
        List<String> components = new ArrayList<>();
        List<String> arguments = new ArrayList<>();
        StringBuilder nested = new StringBuilder();
        for (SelectedField selected : selection.fields()) {
            if (selected.direct()) {
                String key = "json.get(\"" + selected.field().graphQLName() + "\")";
                components.add(typeName(selected.field().type()) + " " + selected.field().javaName());
                arguments.add(read(selected.field().type(), key, selected.selection() != null, 0));
                if (selected.selection() != null) {
                    nested.append('\n').append(type(selected.selection(), model, "").indent(4));
                }
            }
        }
        for (FragmentSpreadModel spread : selection.fragments()) {
            String name = model.client().fragments().stream()
                .filter(fragment -> fragment.graphQLName().equals(spread.graphQLName()))
                .findFirst().orElseThrow().data().javaName();
            // qualified, as a nested type may have the simple name of the fragment
            String type = model.packageName() + "." + name;
            components.add(model.packageName() + "." + (spread.conditional() ? "@org.jspecify.annotations.Nullable " : "")
                + name + " as" + name);
            arguments.add((spread.conditional() ? "!" + type + ".isIn(json) ? null : " : "") + type + ".from(json)");
        }
        return "public record " + selection.javaName() + "(\n    " + String.join(",\n    ", components) + "\n) {\n"
            + "    @SuppressWarnings(\"unchecked\")\n"
            + "    public static " + selection.javaName() + " from(" + JSON + " json) {\n"
            + "        return new " + selection.javaName() + "(\n            " + String.join(",\n            ", arguments) + ");\n"
            + "    }\n" + members + nested + "}\n";
    }

    private static String isIn(FragmentModel fragment) {
        String types = fragment.possibleTypes().stream().map(type -> '"' + type + '"').collect(Collectors.joining(", "));
        List<SelectedField> required = fragment.data().fields().stream()
            .filter(field -> !isNullable(field.field().type()))
            .toList();
        String fields = required.isEmpty()
            ? "!java.util.Collections.disjoint(json.keySet(), java.util.List.of(" + keys(fragment.data().fields()) + "))"
            : "json.keySet().containsAll(java.util.List.of(" + keys(required) + "))";
        return "\n    static boolean isIn(" + JSON + " json) {\n"
            + "        Object type = json.get(\"__typename\");\n"
            + "        return (type == null || java.util.List.of(" + types + ").contains(type))\n"
            + "            && " + fields + ";\n"
            + "    }\n";
    }

    private static String keys(List<SelectedField> fields) {
        return fields.stream().map(field -> '"' + field.field().graphQLName() + '"').collect(Collectors.joining(", "));
    }

    private static boolean isNullable(TypeRef type) {
        return switch (type) {
            case TypeRef.Primitive primitive -> false;
            case TypeRef.ClassRef classRef -> classRef.nullable();
            case TypeRef.ListRef listRef -> listRef.nullable();
        };
    }

    private static String typeName(TypeRef type) {
        String annotation = isNullable(type) ? "@org.jspecify.annotations.Nullable " : "";
        return switch (type) {
            case TypeRef.Primitive primitive -> primitive.name();
            case TypeRef.ClassRef classRef -> {
                String name = classRef.qualifiedName().replace('$', '.');
                int simpleName = name.lastIndexOf('.') + 1;
                yield name.substring(0, simpleName) + annotation + name.substring(simpleName);
            }
            case TypeRef.ListRef listRef -> "java.util." + annotation + "List<" + typeName(listRef.element()) + ">";
        };
    }

    private static String read(TypeRef type, String value, boolean selection, int depth) {
        String read = switch (type) {
            case TypeRef.Primitive primitive -> "(" + primitive.name() + ") " + value;
            case TypeRef.ClassRef classRef -> {
                String name = classRef.qualifiedName().replace('$', '.');
                yield selection ? name + ".from((" + JSON + ") " + value + ")" : "(" + name + ") " + value;
            }
            case TypeRef.ListRef listRef -> "((java.util.List<Object>) " + value + ").stream().map(e" + depth + " -> "
                + read(listRef.element(), "e" + depth, selection, depth + 1) + ").toList()";
        };
        return isNullable(type) && (selection || type instanceof TypeRef.ListRef) ? value + " == null ? null : " + read : read;
    }
}
