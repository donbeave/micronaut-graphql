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
 * An enum of the schema.
 *
 * @param javaName    the simple name of the Java type
 * @param graphQLName the name in the schema
 * @param description the description, if any
 * @param values      the values in the order of the schema
 * @since 6.0.0
 */
@Experimental
public record EnumModel(
    String javaName,
    String graphQLName,
    @Nullable String description,
    List<EnumValueModel> values
) {

    /**
     * Copies the list.
     */
    public EnumModel {
        values = List.copyOf(values);
    }

    /**
     * A value of an enum.
     *
     * @param javaName    the name of the Java constant
     * @param graphQLName the name in the schema
     * @param description the description, if any
     */
    public record EnumValueModel(String javaName, String graphQLName, @Nullable String description) {
    }
}
