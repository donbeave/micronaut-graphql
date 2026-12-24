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
package io.micronaut.graphql.pagination;

import io.micronaut.data.model.CursoredPage;
import io.micronaut.data.model.CursoredPageable;
import io.micronaut.data.model.Pageable;
import io.micronaut.data.model.Sort;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.function.Function;

/**
 * Builds a {@link Connection} with Micronaut Data's keyset pagination, forward and backward. Requires
 * {@code micronaut-data-model}.
 *
 * <p>The cursor of an item holds the values of its sort keys, followed by the value of its identifier,
 * which Micronaut Data appends to the sort unless the sort already has it. A cursor comes back from the
 * client, so it is only ever read as the types given here.</p>
 *
 * <p>The sort keys must not be nullable, since no row compares with a null, and must not ignore case.</p>
 *
 * @since 6.0.0
 */
public final class KeysetPagination {

    private static final int MAX_CURSOR_LENGTH = 4096;
    private static final int MAX_DECIMAL_SCALE = 1000;
    private static final String PREFIX = "keyset:";

    private static final Map<Class<?>, Function<String, Object>> PARSERS = Map.ofEntries(
            Map.entry(String.class, value -> value),
            Map.entry(Short.class, Short::valueOf),
            Map.entry(Integer.class, Integer::valueOf),
            Map.entry(Long.class, Long::valueOf),
            Map.entry(BigDecimal.class, KeysetPagination::decimal),
            Map.entry(UUID.class, UUID::fromString),
            Map.entry(Instant.class, Instant::parse),
            Map.entry(LocalDate.class, LocalDate::parse),
            Map.entry(LocalDateTime.class, LocalDateTime::parse),
            Map.entry(OffsetDateTime.class, OffsetDateTime::parse)
    );

    private final Sort sort;
    private final List<Class<?>> types;
    private final int maxPageSize;

    private KeysetPagination(Sort sort, List<Class<?>> types, int maxPageSize) {
        this.sort = sort;
        this.types = types;
        this.maxPageSize = maxPageSize;
    }

    /**
     * @param sort  the sort of the connection
     * @param types the type of each value of a cursor: one per order of the sort, then the type of the
     *              identifier, if the sort does not have it. {@code String}, {@code Short}, {@code Integer},
     *              {@code Long}, their primitive types, {@code BigDecimal}, {@code UUID}, {@code Instant},
     *              {@code LocalDate}, {@code LocalDateTime} and {@code OffsetDateTime} are supported
     * @return the pagination, with pages of at most {@value DataConnections#DEFAULT_MAX_PAGE_SIZE} items
     * @throws IllegalArgumentException if a type is not supported, or there are fewer types than orders
     */
    public static KeysetPagination by(Sort sort, Class<?>... types) {
        if (types.length == 0 || types.length < sort.getOrderBy().size()) {
            throw new IllegalArgumentException("State the type of every sort key and of the identifier");
        }
        List<Class<?>> boxed = new ArrayList<>(types.length);
        for (Class<?> type : types) {
            Class<?> wrapper = type == short.class ? Short.class
                    : type == int.class ? Integer.class
                    : type == long.class ? Long.class
                    : type;
            if (!PARSERS.containsKey(wrapper)) {
                throw new IllegalArgumentException("A cursor cannot hold a value of type " + type.getName());
            }
            boxed.add(wrapper);
        }
        return new KeysetPagination(sort, List.copyOf(boxed), DataConnections.DEFAULT_MAX_PAGE_SIZE);
    }

    /**
     * @param size the maximum allowed page size
     * @return this pagination with that maximum
     * @throws IllegalArgumentException if it is not positive, or is {@link Integer#MAX_VALUE}
     */
    public KeysetPagination withMaxPageSize(int size) {
        if (size <= 0 || size == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid maximum page size: " + size);
        }
        return new KeysetPagination(sort, types, size);
    }

    /**
     * Answers the {@code first} and {@code after}, or {@code last} and {@code before}, arguments of a
     * connection field. Without any, it is the first 10 items. The query is asked for one item more than
     * the page holds, which tells whether another page follows in the direction of paging. In the other
     * direction, there is one if a cursor was given.
     *
     * @param first  the number of items after {@code after}, or {@code null} for the default of 10
     * @param after  the cursor of the item to start after, or {@code null} to start at the first item
     * @param last   the number of items before {@code before}, or {@code null} for the default of 10
     * @param before the cursor of the item to end before, or {@code null} to end at the last item
     * @param query  runs the query of a pageable, such as a repository method
     * @param <T>    the type of the items
     * @return the connection, in the order of the sort
     * @throws IllegalArgumentException if arguments of both directions are given, a number is not positive
     *                                  or exceeds the maximum page size, or a cursor is not one of this sort's types
     * @throws IllegalStateException    if a sort value of an item is null, or not of its stated type
     */
    public <T> Connection<T> connection(@Nullable Integer first,
                                        @Nullable String after,
                                        @Nullable Integer last,
                                        @Nullable String before,
                                        Function<CursoredPageable, CursoredPage<T>> query) {
        boolean backward = last != null || before != null;
        if (backward && (first != null || after != null)) {
            throw new IllegalArgumentException("Give first and after, or last and before, not both");
        }
        int size = DataConnections.pageSize(backward ? "last" : "first", backward ? last : first, maxPageSize);
        String cursor = backward ? before : after;
        CursoredPage<T> page = query.apply(CursoredPageable.from(
                0,
                cursor == null ? null : decode(cursor),
                backward ? Pageable.Mode.CURSOR_PREVIOUS : Pageable.Mode.CURSOR_NEXT,
                size + 1,
                sort,
                false));
        List<T> content = page.getContent();
        boolean more = content.size() > size;
        // a backward page is in the order of the sort too, so its extra item is the first one
        int start = backward && more ? content.size() - size : 0;
        int end = Math.min(content.size(), start + size);
        List<Edge<T>> edges = new ArrayList<>(end - start);
        for (int i = start; i < end; i++) {
            int index = i;
            Pageable.Cursor itemCursor = page.getCursor(i)
                    .orElseThrow(() -> new IllegalStateException("The page has no cursor for item " + index));
            edges.add(new Edge<>(content.get(i), encode(itemCursor)));
        }
        boolean fromCursor = cursor != null && !edges.isEmpty();
        return Connection.of(edges, backward ? fromCursor : more, backward ? more : fromCursor);
    }

    private String encode(Pageable.Cursor cursor) {
        if (cursor.size() != types.size()) {
            throw new IllegalStateException("A cursor has " + cursor.size() + " values, but " + types.size() + " types are stated");
        }
        StringJoiner values = new StringJoiner(",", PREFIX, "");
        for (int i = 0; i < types.size(); i++) {
            Object value = cursor.get(i);
            if (!types.get(i).isInstance(value)) {
                throw new IllegalStateException("Value " + i + " of a cursor must be of type " + types.get(i).getSimpleName()
                        + ", not " + (value == null ? "null" : value.getClass().getSimpleName()));
            }
            values.add(URLEncoder.encode(value.toString(), StandardCharsets.UTF_8));
        }
        String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(values.toString().getBytes(StandardCharsets.UTF_8));
        if (encoded.length() > MAX_CURSOR_LENGTH) {
            throw new IllegalStateException("The sort values are too long for a cursor");
        }
        return encoded;
    }

    private Pageable.Cursor decode(String cursor) {
        if (cursor.length() > MAX_CURSOR_LENGTH) {
            throw new IllegalArgumentException("Invalid cursor: " + cursor.substring(0, 64) + "...");
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] values = decoded.substring(Math.min(PREFIX.length(), decoded.length())).split(",", -1);
            if (!decoded.startsWith(PREFIX) || values.length != types.size()) {
                throw new IllegalArgumentException("Invalid cursor: " + cursor);
            }
            List<Object> elements = new ArrayList<>(values.length);
            for (int i = 0; i < values.length; i++) {
                elements.add(PARSERS.get(types.get(i)).apply(URLDecoder.decode(values[i], StandardCharsets.UTF_8)));
            }
            return Pageable.Cursor.of(elements);
        } catch (RuntimeException e) {
            // the parsers fail with exceptions of several types
            throw new IllegalArgumentException("Invalid cursor: " + cursor, e);
        }
    }

    private static BigDecimal decimal(String value) {
        BigDecimal decimal = new BigDecimal(value);
        // a driver writes a decimal out in full, so a huge exponent costs memory
        if (Math.abs((long) decimal.scale()) > MAX_DECIMAL_SCALE) {
            throw new IllegalArgumentException("The scale of a decimal is too large");
        }
        return decimal;
    }
}
