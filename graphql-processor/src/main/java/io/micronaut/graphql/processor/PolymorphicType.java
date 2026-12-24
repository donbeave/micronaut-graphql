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

import io.micronaut.core.annotation.AnnotationValue;
import io.micronaut.inject.ast.ClassElement;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * How {@code @JsonTypeInfo} has the JSON mapper pick the class of a value of an interface or
 * abstract class from a property of its object. The subtypes are those that the mapper of the
 * client finds: Micronaut Serialization and Jackson Databind differ.
 *
 * @param property    the property that names the class
 * @param defaultImpl the class of a value whose property is missing or names no subtype, if any
 * @param byName      whether the property names a subtype by its name, rather than by its class
 * @param subtypes    the known concrete subtypes by their names
 * @param open        whether there may be other subtypes
 * @since 6.0.0
 */
record PolymorphicType(String property, @Nullable String defaultImpl, boolean byName,
                       Map<String, ClassElement> subtypes, boolean open) {

    private static final String TYPE_INFO = "com.fasterxml.jackson.annotation.JsonTypeInfo";
    private static final String SUB_TYPES = "com.fasterxml.jackson.annotation.JsonSubTypes";
    private static final String TYPE_NAME = "com.fasterxml.jackson.annotation.JsonTypeName";

    /**
     * @param type a class
     * @return whether it has a {@code @JsonTypeInfo}, which may read no property
     */
    static boolean isAnnotated(ClassElement type) {
        return type.stringValue(TYPE_INFO, "use").isPresent();
    }

    /**
     * @param type    an interface or abstract class
     * @param classes finds a class by its name
     * @param serde   whether the client reads with Micronaut Serialization, else Jackson Databind
     * @return how its subtype is read from a property, or empty if it has no {@code @JsonTypeInfo}
     * that reads one, as one that deduces the subtype from the properties does not
     */
    static Optional<PolymorphicType> of(ClassElement type, Function<String, Optional<ClassElement>> classes,
                                        boolean serde) {
        String use = type.stringValue(TYPE_INFO, "use").orElse(null);
        String include = type.stringValue(TYPE_INFO, "include").orElse("PROPERTY");
        if (use == null || use.equals("NONE") || use.equals("DEDUCTION") || include.startsWith("WRAPPER_")) {
            return Optional.empty();
        }
        String property = type.stringValue(TYPE_INFO, "property").filter(name -> !name.isEmpty()).orElse(switch (use) {
            case "CLASS" -> "@class";
            case "MINIMAL_CLASS" -> "@c";
            default -> "@type";
        });
        String defaultImpl = type.stringValue(TYPE_INFO, "defaultImpl").filter(name -> !name.equals(TYPE_INFO)).orElse(null);
        // only Jackson Databind knows SIMPLE_NAME, whose names leave an outer class out
        boolean simpleName = use.equals("SIMPLE_NAME");
        boolean byName = use.equals("NAME") || simpleName;
        Map<String, ClassElement> subtypes = new LinkedHashMap<>();
        boolean open = byName && collect(type, classes, serde, subtypes, new ArrayList<>());
        if (simpleName) {
            subtypes = withoutOuterClasses(subtypes);
        }
        return Optional.of(new PolymorphicType(property, defaultImpl, byName, subtypes, open));
    }

    /**
     * Adds the subtypes that {@code @JsonSubTypes} lists, and those that a sealed type permits.
     * Jackson Databind looks for the permitted ones only where no list is. Micronaut Serialization
     * always finds them, and also the implementations of a type that is not sealed.
     *
     * @return whether the type may have other subtypes
     */
    private static boolean collect(ClassElement type, Function<String, Optional<ClassElement>> classes, boolean serde,
                                   Map<String, ClassElement> subtypes, List<String> visited) {
        visited.add(type.getName());
        List<AnnotationValue<java.lang.annotation.Annotation>> listed = type.findAnnotation(SUB_TYPES)
            .map(annotation -> annotation.getAnnotations("value")).orElse(List.of());
        boolean open = !type.isSealed() && (serde || listed.isEmpty());
        for (AnnotationValue<?> entry : listed) {
            ClassElement subtype = entry.stringValue().flatMap(classes).orElse(null);
            if (subtype == null) {
                open = true;
                continue;
            }
            List<String> names = new ArrayList<>(List.of(entry.stringValues("names")));
            entry.stringValue("name").filter(name -> !name.isEmpty()).ifPresent(names::add);
            open |= add(subtype, names, classes, serde, subtypes, visited);
        }
        if (type.isSealed() && (serde || listed.isEmpty())) {
            for (ClassElement subtype : type.getPermittedSubclasses()) {
                // a subtype that @JsonSubTypes lists has the names it gives there
                if (subtypes.values().stream().noneMatch(known -> known.getName().equals(subtype.getName()))) {
                    open |= add(subtype, List.of(), classes, serde, subtypes, visited);
                }
            }
        }
        return open;
    }

    private static boolean add(ClassElement subtype, List<String> names, Function<String, Optional<ClassElement>> classes,
                               boolean serde, Map<String, ClassElement> subtypes, List<String> visited) {
        boolean isAbstract = subtype.isInterface() || subtype.isAbstract();
        if (!isAbstract) {
            for (String name : names.isEmpty() ? List.of(defaultName(subtype)) : names) {
                subtypes.putIfAbsent(name, subtype);
            }
        }
        // a concrete subtype may list or permit subtypes of its own
        return !visited.contains(subtype.getName()) && collect(subtype, classes, serde, subtypes, visited) && isAbstract;
    }

    /**
     * A name with a {@code $} is one that no {@code @JsonSubTypes} or {@code @JsonTypeName} gave.
     */
    private static Map<String, ClassElement> withoutOuterClasses(Map<String, ClassElement> subtypes) {
        Map<String, ClassElement> simple = new LinkedHashMap<>();
        subtypes.forEach((name, subtype) -> simple.putIfAbsent(name.substring(name.lastIndexOf('$') + 1), subtype));
        return simple;
    }

    private static String defaultName(ClassElement type) {
        return type.stringValue(TYPE_NAME).filter(name -> !name.isEmpty()).orElseGet(() -> {
            // by NAME, both mappers name a nested class with its outer class, as in Outer$Book
            String name = type.getName();
            return name.substring(name.lastIndexOf('.') + 1);
        });
    }
}
