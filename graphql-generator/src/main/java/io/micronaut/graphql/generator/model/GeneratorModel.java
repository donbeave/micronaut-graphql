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
 * What a generator found in a schema, and for a client in its operations, for a {@link SourceEmitter} to write.
 * The generators build it, and emitters only read it: later versions may add components.
 *
 * <p>The names are valid in Java, and no two top-level types have the same one, nor do two types nested in the same
 * type. A nested type has another name than the types around it, the enums and the input objects, but it can have the
 * simple name of an operation or a fragment, such as for {@code book { ...Book }}: refer to those by their qualified
 * names. The descriptions are the ones of the schema, not escaped.</p>
 *
 * @param packageName the package of the enums, the input objects and the types of the operations
 * @param serdeable   whether to annotate the types with {@code @Serdeable}
 * @param nullability the nullability annotations to write
 * @param enums       the enums, sorted by Java name
 * @param inputs      the input objects, sorted by Java name
 * @param client      the operations of a client, or {@code null} if the sources are not those of a client
 * @param server      the output types of a server, or {@code null} if the sources are not those of a server
 * @since 6.0.0
 */
@Experimental
public record GeneratorModel(
    String packageName,
    boolean serdeable,
    NullabilityMode nullability,
    List<EnumModel> enums,
    List<InputModel> inputs,
    @Nullable ClientModel client,
    @Nullable ServerModel server
) {

    /**
     * Copies the lists.
     */
    public GeneratorModel {
        enums = List.copyOf(enums);
        inputs = List.copyOf(inputs);
    }
}
