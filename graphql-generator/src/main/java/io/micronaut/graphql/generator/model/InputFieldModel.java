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
 * A value that a client sends and a server receives: a field of an input object, or a variable of an operation.
 *
 * @param field    the name and type
 * @param presence what a {@code null} means
 * @since 6.0.0
 */
@Experimental
public record InputFieldModel(FieldModel field, Presence presence) {

    /**
     * What becomes of a value that is {@code null}. Later versions may add constants.
     */
    public enum Presence {

        /**
         * It is sent as {@code null}.
         */
        WRITE,

        /**
         * It is left out: for the fields of a {@code @oneOf} input, which takes one field, and the nullable input
         * fields that have a default value, which an explicit {@code null} would replace.
         */
        OMIT_NULL,

        /**
         * It differs from a value that is left out, so the Java type is an {@code io.micronaut.graphql.InputValue} of
         * the type of the field, which says whether there is a value.
         */
        OMITTABLE
    }
}
