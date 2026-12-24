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
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The selection of an object, interface or union type, with the fields of its fragments merged into it.
 *
 * @param javaName    the simple name of the Java type
 * @param graphQLType the name of the type that the fields are selected on
 * @param fields      the fields, also those of fragments, in the order of the document
 * @since 6.0.0
 */
@Experimental
public record SelectionModel(
    String javaName,
    String graphQLType,
    List<SelectedField> fields
) {

    /**
     * Copies the list.
     */
    public SelectionModel {
        fields = List.copyOf(fields);
    }

    /**
     * A field of a selection.
     *
     * <p>Its type is nullable when some object of the response can lack it. That is one answer for the field, however
     * many times it is selected: a field under {@code @include} that a fragment always selects is always there.</p>
     *
     * @param field     the name, which is the key in the response, and the type
     * @param selection the selection of a field of an object, interface or union type, whose Java type is nested in the
     *                  one of this selection, or {@code null}
     */
    public record SelectedField(FieldModel field, @Nullable SelectionModel selection) {
    }
}
