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
 * The selection of an object, interface or union type, with the fields of all its fragments merged into it.
 *
 * @param javaName    the simple name of the Java type
 * @param graphQLType the name of the type that the fields are selected on. Where fragments on different types select
 *                    different fields under one key, it is the type of the first: {@code Author} for
 *                    {@code ... on Book { by: author { name } } ... on Magazine { by: publisher { name } }}. The
 *                    fields are those of all of them
 * @param fields      the fields, also those of fragments, in the order of the document
 * @param fragments   the named fragments that the selection spreads itself, not those that its fragments spread
 * @since 6.0.0
 */
@Experimental
public record SelectionModel(
    String javaName,
    String graphQLType,
    List<SelectedField> fields,
    List<FragmentSpreadModel> fragments
) {

    /**
     * Copies the lists.
     */
    public SelectionModel {
        fields = List.copyOf(fields);
        fragments = List.copyOf(fragments);
    }

    /**
     * A field of a selection.
     *
     * <p>Its type is nullable when some object of the response can lack it. That is one answer for the field, however
     * many times it is selected: a field under {@code @include} that a fragment always selects is always there.</p>
     *
     * @param field     the name, which is the key in the response, and the type
     * @param direct    whether the selection has the field itself or in an inline fragment, rather than only through
     *                  named fragments
     * @param selection the selection of a field of an object, interface or union type, whose Java type is nested in the
     *                  one of this selection, or {@code null}
     */
    public record SelectedField(FieldModel field, boolean direct, @Nullable SelectionModel selection) {
    }

    /**
     * A spread of a named fragment.
     *
     * <p>The model does not say on what a conditional spread depends, and a response does not either. An object that
     * lacks a field of the fragment that is not nullable, itself or in a nested selection, lacks the fragment. When all
     * the fields are nullable, a missing one can be due to the condition of the spread or to one of its own, so a style
     * can tell which fields are there, but not whether the fragment applied.</p>
     *
     * @param graphQLName the name of the fragment, one of {@link ClientModel#fragments()}
     * @param conditional whether an object of the selection can lack the fragment, for a directive or its type. Not when
     *                    another fragment of the selection always spreads it too
     */
    public record FragmentSpreadModel(String graphQLName, boolean conditional) {
    }
}
