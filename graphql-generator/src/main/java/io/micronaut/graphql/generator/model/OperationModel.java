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
 * An operation of a client.
 *
 * @param graphQLName the name of the operation
 * @param kind        the kind of the operation
 * @param document    the text to send: the operation and the fragments it uses
 * @param variables   the variables. No type of the selection is named {@code Variables}
 * @param data        the selection of the root fields, whose Java name is the one of the type of the operation. None
 *                    of its fields is named {@code OPERATION_NAME} or {@code DOCUMENT}
 * @since 6.0.0
 */
@Experimental
public record OperationModel(
    String graphQLName,
    OperationKind kind,
    String document,
    List<InputFieldModel> variables,
    SelectionModel data
) {

    /**
     * Copies the list.
     */
    public OperationModel {
        variables = List.copyOf(variables);
    }
}
