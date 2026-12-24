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

import java.util.Locale;

/**
 * How a method of a client interface gives its result. Later versions may add constants.
 *
 * @since 6.0.0
 */
@Experimental
public enum ResultKind {

    /**
     * The value itself.
     */
    PLAIN,

    /**
     * A {@link java.util.concurrent.CompletionStage} of the value.
     */
    COMPLETION_STAGE,

    /**
     * A Reactive Streams publisher of the values.
     */
    PUBLISHER;

    /**
     * Parses {@code plain}, {@code CompletionStage} or {@code Publisher} case-insensitively, defaulting {@code null}
     * or blank values to {@link #PLAIN}.
     *
     * @param value the name, or {@code null}
     * @return the parsed {@link ResultKind}
     * @throws IllegalArgumentException if the value is not one of them
     */
    public static ResultKind parse(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return PLAIN;
        }
        return switch (value.strip().toUpperCase(Locale.ROOT).replace("_", "")) {
            case "PLAIN" -> PLAIN;
            case "COMPLETIONSTAGE" -> COMPLETION_STAGE;
            case "PUBLISHER" -> PUBLISHER;
            default -> throw new IllegalArgumentException(
                "Invalid GraphQL result type '" + value + "'. Expected one of: plain, CompletionStage, Publisher");
        };
    }
}
