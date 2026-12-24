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
 * abstract class from a property of its object.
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
     * @return how its subtype is read from a property, or empty if it has no {@code @JsonTypeInfo}
     * that reads one, as one that deduces the subtype from the properties does not
     */
    static Optional<PolymorphicType> of(ClassElement type, Function<String, Optional<ClassElement>> classes) {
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
        boolean byName = use.equals("NAME") || use.equals("SIMPLE_NAME");
        Map<String, ClassElement> subtypes = new LinkedHashMap<>();
        boolean open = byName && collect(type, classes, subtypes, new ArrayList<>());
        return Optional.of(new PolymorphicType(property, defaultImpl, byName, subtypes, open));
    }

    /**
     * Adds the subtypes that {@code @JsonSubTypes} lists, and those that a sealed type permits.
     *
     * @return whether the type may have other subtypes
     */
    private static boolean collect(ClassElement type, Function<String, Optional<ClassElement>> classes,
                                   Map<String, ClassElement> subtypes, List<String> visited) {
        visited.add(type.getName());
        List<AnnotationValue<java.lang.annotation.Annotation>> listed = type.findAnnotation(SUB_TYPES)
            .map(annotation -> annotation.getAnnotations("value")).orElse(List.of());
        boolean open = listed.isEmpty() && !type.isSealed();
        for (AnnotationValue<?> entry : listed) {
            ClassElement subtype = entry.stringValue().flatMap(classes).orElse(null);
            if (subtype == null) {
                open = true;
                continue;
            }
            List<String> names = new ArrayList<>(List.of(entry.stringValues("names")));
            entry.stringValue("name").filter(name -> !name.isEmpty()).ifPresent(names::add);
            open |= add(subtype, names, classes, subtypes, visited);
        }
        if (type.isSealed()) {
            for (ClassElement subtype : type.getPermittedSubclasses()) {
                // a subtype that @JsonSubTypes lists has the names it gives there
                if (subtypes.values().stream().noneMatch(known -> known.getName().equals(subtype.getName()))) {
                    open |= add(subtype, List.of(), classes, subtypes, visited);
                }
            }
        }
        return open;
    }

    private static boolean add(ClassElement subtype, List<String> names, Function<String, Optional<ClassElement>> classes,
                               Map<String, ClassElement> subtypes, List<String> visited) {
        boolean isAbstract = subtype.isInterface() || subtype.isAbstract();
        if (!isAbstract) {
            for (String name : names.isEmpty() ? List.of(defaultName(subtype)) : names) {
                subtypes.putIfAbsent(name, subtype);
            }
        }
        return (isAbstract || subtype.isSealed()) && !visited.contains(subtype.getName())
            && collect(subtype, classes, subtypes, visited) && isAbstract;
    }

    private static String defaultName(ClassElement type) {
        return type.stringValue(TYPE_NAME).filter(name -> !name.isEmpty()).orElseGet(() -> {
            String name = type.getName();
            return name.substring(Math.max(name.lastIndexOf('.'), name.lastIndexOf('$')) + 1);
        });
    }
}
