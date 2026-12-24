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

import io.micronaut.core.annotation.Internal;

import javax.lang.model.SourceVersion;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Java names of the types and members of a schema. A name that Java does not accept gets a {@code _}, and so does
 * the name that this takes: {@code class} becomes {@code class_}, and {@code class_} becomes {@code class__}. So a name
 * depends on nothing else in the schema, and two names never become one.
 *
 * @since 6.0.0
 */
@Internal
public final class JavaNames {

    /**
     * The java.lang types that a scalar can name without their package.
     */
    public static final Set<String> LANG_TYPES = Set.of("String", "Integer", "Double", "Boolean", "Object");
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
    // a record component must not have the name of these methods of Object (JLS 8.10.1)
    private static final Set<String> OBJECT_METHODS = Set.of(
        "clone", "finalize", "getClass", "hashCode", "notify", "notifyAll", "toString", "wait");
    // contextual keywords that cannot name a type (JLS 3.9)
    private static final Set<String> RESTRICTED_TYPE_NAMES = Set.of("permits", "record", "sealed", "var", "yield");
    private static final String JAVA_LANG = "java.lang.";

    // the java.lang types that the sources use, and the first identifier of each qualified name in them: a type of
    // that name would hide them
    private final Set<String> reservedTypeNames = new HashSet<>(List.of("Object", "Record", "Enum", "java", "io", "org"));

    /**
     * @param packageName the package of the generation
     * @param javaTypes   the Java types that the sources refer to
     */
    public JavaNames(String packageName, Iterable<String> javaTypes) {
        reservedTypeNames.add(root(packageName));
        for (String javaType : javaTypes) {
            String qualified = box(javaType);
            reservedTypeNames.add(root(qualified));
            if (qualified.startsWith(JAVA_LANG)) {
                reservedTypeNames.add(qualified.substring(JAVA_LANG.length()));
            }
        }
    }

    /**
     * @param name a simple name
     * @return whether a Java type can have it
     */
    public static boolean isTypeName(String name) {
        return SourceVersion.isIdentifier(name) && !SourceVersion.isKeyword(name) && !RESTRICTED_TYPE_NAMES.contains(name);
    }

    /**
     * @param name the name of a type
     * @return the simple name of its Java type
     */
    public String type(String name) {
        return type(name, reservedTypeNames);
    }

    /**
     * @param name     the name of a type
     * @param reserved the names that it must not become, besides those that no type can have
     * @return the simple name of its Java type
     */
    public static String type(String name, Collection<String> reserved) {
        return escape(name, RESTRICTED_TYPE_NAMES, reserved);
    }

    /**
     * @param graphQLName the name of a field or an argument
     * @return the name of a record component, a method or a parameter
     */
    public static String member(String graphQLName) {
        return member(graphQLName, Set.of());
    }

    /**
     * @param graphQLName the name of a field or an argument
     * @param reserved    the names that it must not become, besides those that no member can have
     * @return the name of a record component, a method or a parameter
     */
    public static String member(String graphQLName, Collection<String> reserved) {
        return escape(graphQLName, OBJECT_METHODS, reserved);
    }

    /**
     * @param graphQLName the name of an enum value
     * @return the name of the enum constant
     */
    public static String constant(String graphQLName) {
        return escape(graphQLName);
    }

    /**
     * @param name     a name
     * @param reserved the names that it must not become, besides the keywords
     * @return the name, with more {@code _} at its end than any reserved name that differs from it only in those
     */
    @SafeVarargs
    private static String escape(String name, Collection<String>... reserved) {
        String base = withoutSuffix(name);
        int suffix = SourceVersion.isKeyword(name) || SourceVersion.isKeyword(base) ? 1 : 0;
        for (Collection<String> names : reserved) {
            for (String other : names) {
                if (withoutSuffix(other).equals(base)) {
                    suffix = Math.max(suffix, other.length() - base.length() + 1);
                }
            }
        }
        return name + "_".repeat(suffix);
    }

    private static String withoutSuffix(String name) {
        int end = name.length();
        while (end > 0 && name.charAt(end - 1) == '_') {
            end--;
        }
        return name.substring(0, end);
    }

    /**
     * @param javaType a Java type
     * @return whether it is a primitive
     */
    public static boolean isPrimitive(String javaType) {
        return BOXES.containsKey(javaType);
    }

    /**
     * @param javaType a Java type
     * @return whether it is the qualified name of a class
     */
    public static boolean isQualified(String javaType) {
        return javaType.contains(".") && SourceVersion.isName(javaType);
    }

    /**
     * @param javaType a Java type
     * @return the qualified name of its class, for a primitive or one of {@link #LANG_TYPES}, or else the type itself
     */
    public static String box(String javaType) {
        return LANG_TYPES.contains(javaType) ? JAVA_LANG + javaType : BOXES.getOrDefault(javaType, javaType);
    }

    private static String root(String qualifiedName) {
        int dot = qualifiedName.indexOf('.');
        return dot < 0 ? qualifiedName : qualifiedName.substring(0, dot);
    }
}
