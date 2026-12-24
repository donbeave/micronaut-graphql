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
 * What the sources of a {@link SourceEmitter} are for. Later versions may add constants.
 *
 * @since 6.0.0
 */
@Experimental
public enum SourceTarget {
    /**
     * A client: the types of its operations, from {@link GeneratorModel#client()}.
     */
    CLIENT,
    /**
     * A server: the types of its schema, from {@link GeneratorModel#server()}.
     */
    SERVER
}
