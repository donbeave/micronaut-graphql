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

import java.util.List;

/**
 * A named fragment, as it is wherever it is spread: a field that an operation always selects is still nullable here
 * when the fragment selects it conditionally.
 *
 * <p>The references to the types nested in the one of the fragment name the package of the model, whatever package
 * a style writes the fragments to.</p>
 *
 * @param graphQLName   the name of the fragment
 * @param possibleTypes the names of the object types that the fragment applies to, sorted
 * @param data          the selection of the fragment, whose Java name is the one of the type of the fragment
 * @since 6.0.0
 */
@Experimental
public record FragmentModel(String graphQLName, List<String> possibleTypes, SelectionModel data) {

    /**
     * Copies the list.
     */
    public FragmentModel {
        possibleTypes = List.copyOf(possibleTypes);
    }
}
