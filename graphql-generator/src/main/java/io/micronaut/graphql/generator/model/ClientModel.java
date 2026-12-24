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
 * The operations of a client, and the fragments they use.
 *
 * <p>The selections of the operations and of the fragments have the fields of the fragments that they spread
 * merged into them, and tell which fields and fragments they select themselves. So a style can write one type per
 * selection, or one per fragment.</p>
 *
 * @param serdeable       whether to annotate the types with {@code @Serdeable}
 * @param nullability     the nullability annotations to write
 * @param operations      the operations, sorted by Java name
 * @param fragments       the named fragments that the operations use, sorted by GraphQL name
 * @param clientInterface the interface to write for the operations, or {@code null} for none
 * @since 6.0.0
 */
@Experimental
public record ClientModel(
    boolean serdeable,
    NullabilityMode nullability,
    List<OperationModel> operations,
    List<FragmentModel> fragments,
    @Nullable ClientInterfaceModel clientInterface
) {

    /**
     * Copies the lists.
     */
    public ClientModel {
        operations = List.copyOf(operations);
        fragments = List.copyOf(fragments);
    }
}
