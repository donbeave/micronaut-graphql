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
package io.micronaut.graphql.generator.model;

import io.micronaut.core.annotation.Experimental;

/**
 * The Java type of a field, with its nullability.
 *
 * @since 6.0.0
 */
@Experimental
public sealed interface TypeRef {

    /**
     * A primitive, which is never null.
     *
     * @param name the keyword, such as {@code long}
     */
    record Primitive(String name) implements TypeRef {
    }

    /**
     * A class or interface. A type of the generated sources is in {@link GeneratorModel#packageName()}, also when it is
     * nested in the type of a fragment: a style that writes that type to a subpackage has to adapt the name.
     *
     * @param qualifiedName the qualified name, with {@code $} before the name of a nested type of the generated sources
     * @param nested        whether the type is a nested type of the generated sources
     * @param nullable      whether the value can be {@code null}
     */
    record ClassRef(String qualifiedName, boolean nested, boolean nullable) implements TypeRef {
    }

    /**
     * A {@link java.util.List}.
     *
     * @param element  the type of the elements
     * @param nullable whether the list itself can be {@code null}
     */
    record ListRef(TypeRef element, boolean nullable) implements TypeRef {
    }
}
