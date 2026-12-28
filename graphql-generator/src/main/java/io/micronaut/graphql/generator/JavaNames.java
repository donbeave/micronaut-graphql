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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Java names for the names of a schema.
 *
 * @since 6.0.0
 */
@Internal
public final class JavaNames {

    // a record component must not have the name of these methods of Object (JLS 8.10.1)
    private static final Set<String> FORBIDDEN_COMPONENTS = Set.of(
        "clone", "finalize", "getClass", "hashCode", "notify", "notifyAll", "toString", "wait"
    );
    // contextual keywords that cannot name a type (JLS 3.9)
    private static final Set<String> RESTRICTED_TYPE_NAMES = Set.of("permits", "record", "sealed", "var", "yield");
    // the first identifier of a qualified name, which a type of the same simple name obscures (JLS 6.4.2)
    private static final Pattern QUALIFIED_NAME_ROOT = Pattern.compile("(?<![\\w$.])([A-Za-z_$][\\w$]*)\\s*\\.");

    private JavaNames() {
    }

    /**
     * Assigns a Java name to each GraphQL name: itself, or for a reserved word the name followed by as many
     * {@code _} as needed to differ from the other names, which keep their own, and from the reserved words.
     *
     * @param names    the GraphQL names
     * @param reserved whether a name is reserved
     * @return the Java names by GraphQL name, in the order of the names
     */
    public static Map<String, String> escape(List<String> names, Predicate<String> reserved) {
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
     * @param graphQLName the name of a field, a variable or an argument
     * @param used        the names taken so far, to which the result is added
     * @param reserved    further names that it must not have
     * @return the name of a record component or a parameter
     */
    public static String componentName(String graphQLName, Set<String> used, Set<String> reserved) {
        String name = graphQLName;
        if (isReservedComponentName(name) || reserved.contains(name)) {
            name = name + "_";
        }
        while (used.contains(name)) {
            name = name + "_";
        }
        used.add(name);
        return name;
    }

    /**
     * @param name a name
     * @return whether no record component can have the name
     */
    public static boolean isReservedComponentName(String name) {
        return SourceVersion.isKeyword(name) || FORBIDDEN_COMPONENTS.contains(name);
    }

    /**
     * @param type a Java type
     * @return the first identifier of each qualified name in it
     */
    public static Set<String> qualifiedNameRoots(String type) {
        Set<String> roots = new HashSet<>();
        Matcher matcher = QUALIFIED_NAME_ROOT.matcher(type);
        while (matcher.find()) {
            roots.add(matcher.group(1));
        }
        return roots;
    }

    /**
     * @param name a name
     * @return whether no type can have the name
     */
    public static boolean isReservedTypeName(String name) {
        return SourceVersion.isKeyword(name) || RESTRICTED_TYPE_NAMES.contains(name);
    }

    /**
     * @param name the name of a field or an operation
     * @return the name as the start of a type name
     */
    public static String capitalize(String name) {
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
}
