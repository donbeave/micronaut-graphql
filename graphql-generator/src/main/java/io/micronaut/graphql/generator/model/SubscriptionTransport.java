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
 * How a client interface runs its subscriptions: the constants of the
 * {@code subscriptionTransport} of {@code @GraphQLClient}.
 *
 * @since 6.0.0
 */
@Experimental
public enum SubscriptionTransport {

    /**
     * Over a WebSocket.
     */
    WEBSOCKET,

    /**
     * Over server-sent events.
     */
    SSE;

    /**
     * Parses {@code WEBSOCKET} or {@code SSE} case-insensitively.
     *
     * @param value the name, or {@code null}
     * @return the transport, or {@code null} for a {@code null} or blank value
     * @throws IllegalArgumentException if the value is not one of them
     */
    public static @Nullable SubscriptionTransport parse(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return switch (value.strip().toUpperCase(Locale.ROOT)) {
            case "WEBSOCKET" -> WEBSOCKET;
            case "SSE" -> SSE;
            default -> throw new IllegalArgumentException(
                "Invalid GraphQL subscription transport '" + value + "'. Expected one of: WEBSOCKET, SSE");
        };
    }
}
