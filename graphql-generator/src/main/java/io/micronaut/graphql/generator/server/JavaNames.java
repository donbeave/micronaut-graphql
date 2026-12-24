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

import javax.lang.model.SourceVersion;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The Java names of the types and members of a schema. A name that Java does not accept gets a {@code _}, and so does
 * the name that this takes: {@code class} becomes {@code class_}, and {@code class_} becomes {@code class__}. So a name
 * depends on nothing else in the schema, and two names never become one.
 */
final class JavaNames {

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
    private final Set<String> hidingNames = new HashSet<>(List.of("Object", "Record", "Enum", "java", "io", "org"));

    /**
     * @param packageName the package of the generation
     * @param javaTypes   the Java types that the sources refer to
     */
    JavaNames(String packageName, Iterable<String> javaTypes) {
        hidingNames.add(root(packageName));
        for (String javaType : javaTypes) {
            String qualified = box(javaType);
            hidingNames.add(root(qualified));
            if (qualified.startsWith(JAVA_LANG)) {
                hidingNames.add(qualified.substring(JAVA_LANG.length()));
            }
        }
    }

    String type(String name) {
        return escape(name, candidate -> SourceVersion.isKeyword(candidate) || RESTRICTED_TYPE_NAMES.contains(candidate)
            || hidingNames.contains(candidate));
    }

    static String member(String graphQLName) {
        return escape(graphQLName, candidate -> SourceVersion.isKeyword(candidate) || OBJECT_METHODS.contains(candidate));
    }

    static String constant(String graphQLName) {
        return escape(graphQLName, SourceVersion::isKeyword);
    }

    private static String escape(String name, Predicate<String> reserved) {
        String base = name.replaceFirst("_+$", "");
        return reserved.test(name) || reserved.test(base) ? name + "_" : name;
    }

    static boolean isPrimitive(String javaType) {
        return BOXES.containsKey(javaType);
    }

    static boolean isQualified(String javaType) {
        return javaType.contains(".") && SourceVersion.isName(javaType);
    }

    static String box(String javaType) {
        return BOXES.getOrDefault(javaType, javaType);
    }

    private static String root(String qualifiedName) {
        int dot = qualifiedName.indexOf('.');
        return dot < 0 ? qualifiedName : qualifiedName.substring(0, dot);
    }
}
