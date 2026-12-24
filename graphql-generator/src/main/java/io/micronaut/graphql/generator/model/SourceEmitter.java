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
 * Writes the sources of a {@link GeneratorModel} in one style, such as records or one class per fragment.
 *
 * <p>Implementations are discovered via {@link java.util.ServiceLoader} and selected by their
 * target and name.</p>
 *
 * <p>A style that does not handle {@link InputFieldModel.Presence#OMITTABLE} ignores the {@code inputValues} option
 * without any error.</p>
 *
 * @since 6.0.0
 */
@Experimental
public interface SourceEmitter {

    /**
     * @return the name of the style, for example {@code "records"}. Two emitters of one target must not share a name
     */
    String name();

    /**
     * @return what the sources are for. Emitters of different targets can have the same name
     */
    SourceTarget target();

    /**
     * Emits the source files of a model.
     *
     * <p>The type references of the model name the package of the model. A style that writes types to a subpackage
     * has to replace it in the references to them, also in those to their nested types.</p>
     *
     * @param model the model
     * @return the files, in the package of the model or its subpackages, or in the packages of the contracts of a server
     * @throws IllegalArgumentException if the model lacks the part that the style writes, such as
     *                                  {@link GeneratorModel#client()}
     */
    List<SourceFile> emit(GeneratorModel model);
}
