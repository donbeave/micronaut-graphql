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
package io.micronaut.graphql.pagination

import io.micronaut.context.ApplicationContext
import io.micronaut.data.model.CursoredPage
import io.micronaut.data.model.Pageable
import io.micronaut.data.model.Sort
import spock.lang.AutoCleanup
import spock.lang.Specification

import java.time.Instant

class KeysetPaginationSpec extends Specification {

    static final Instant DAY = Instant.parse("2026-01-01T00:00:00.123456Z")

    @AutoCleanup
    ApplicationContext context = ApplicationContext.run([
            'spec.name'                          : 'KeysetPaginationSpec',
            'datasources.default.dialect'        : 'H2',
            'datasources.default.schema-generate': 'CREATE_DROP'])
    KeysetBookRepository repository = context.getBean(KeysetBookRepository)

    KeysetPagination byTitle = KeysetPagination.by(Sort.of(Sort.Order.asc("title")), String, long)

    private void add(String... titles) {
        titles.each { repository.save(new KeysetBook(null, it, DAY)) }
    }

    private Connection<KeysetBook> page(Map args, KeysetPagination pagination = byTitle) {
        pagination.connection(args.first, args.after, args.last, args.before, repository.&find)
    }

    private static List<String> titles(Connection<KeysetBook> connection) {
        connection.edges*.node*.title
    }

    private static List<Boolean> flags(Connection<KeysetBook> connection) {
        [connection.pageInfo.hasNextPage, connection.pageInfo.hasPreviousPage]
    }

    void "a client reads forward past equal sort values while rows are added"() {
        given: "titles that the sort cannot tell apart, and cursor characters"
        add("b", "b", "b", "d,&= +%", "e", "f")

        when:
        def first = page(first: 2)

        then:
        titles(first) == ["b", "b"]
        flags(first) == [true, false]

        when: "a row is added before the page that was read"
        add("a")
        def second = page(first: 2, after: first.pageInfo.endCursor)

        then: "nothing is repeated or skipped"
        titles(second) == ["b", "d,&= +%"]
        flags(second) == [true, true]

        when: "the last page is full"
        def third = page(first: 2, after: second.pageInfo.endCursor)

        then:
        titles(third) == ["e", "f"]
        flags(third) == [false, true]
        (first.edges + second.edges)*.node*.id.unique().size() == 4

        when:
        def beyond = page(first: 2, after: third.pageInfo.endCursor)

        then:
        titles(beyond) == []
        flags(beyond) == [false, false]
    }

    void "a client reads backward, in the order of the sort"() {
        given:
        add("a", "b", "c", "d", "e", "f")

        when:
        def last = page(last: 2)

        then:
        titles(last) == ["e", "f"]
        flags(last) == [false, true]

        when:
        def middle = page(last: 2, before: last.pageInfo.startCursor)

        then:
        titles(middle) == ["c", "d"]
        flags(middle) == [true, true]

        when: "the first page is full"
        def first = page(last: 2, before: middle.pageInfo.startCursor)

        then:
        titles(first) == ["a", "b"]
        flags(first) == [true, false]

        and: "a cursor of a backward page works forward"
        titles(page(first: 2, after: first.pageInfo.endCursor)) == ["c", "d"]
    }

    void "a sort of several keys and directions keeps the types of its values"() {
        given:
        def pagination = KeysetPagination.by(Sort.of(Sort.Order.desc("added"), Sort.Order.asc("title")), Instant, String, Long)
        repository.save(new KeysetBook(null, "old", DAY))
        repository.save(new KeysetBook(null, "new", DAY.plusSeconds(1)))
        repository.save(new KeysetBook(null, "older", DAY.minusSeconds(1)))

        when:
        def first = page([first: 1], pagination)
        def second = page([first: 1, after: first.pageInfo.endCursor], pagination)
        def third = page([first: 1, after: second.pageInfo.endCursor], pagination)

        then:
        [first, second, third].collectMany { titles(it) } == ["new", "old", "older"]
        !third.pageInfo.hasNextPage
    }

    void "arguments that a client gets wrong are refused: #args"() {
        when:
        byTitle.connection(args.first, args.after, args.last, args.before, { throw new AssertionError("queried") })

        then:
        IllegalArgumentException e = thrown()
        e.message.startsWith(message)

        where:
        args                                     | message
        [first: 1, last: 1]                      | "Give first and after, or last and before"
        [after: cursor("a,1"), before: "x"]      | "Give first and after, or last and before"
        [first: 0]                               | "first must be positive"
        [last: 1001]                             | "last must not exceed 1000"
        [after: "!"]                             | "Invalid cursor"
        [before: ""]                             | "Invalid cursor"
        [after: DataConnections.offsetCursor(1)] | "Invalid cursor"
        [after: cursor("a")]                     | "Invalid cursor"
        [after: cursor("a,1,2")]                 | "Invalid cursor"
        [after: cursor("a,one")]                 | "Invalid cursor"
        [after: cursor("%zz,1")]                 | "Invalid cursor"
        [after: "a" * 4097]                      | "Invalid cursor: " + "a" * 64 + "..."
    }

    void "a decimal of a huge exponent is refused"() {
        when:
        page([after: cursor("1e999999999,1")], KeysetPagination.by(Sort.of(Sort.Order.asc("title")), BigDecimal, Long))

        then:
        IllegalArgumentException e = thrown()
        e.message.startsWith("Invalid cursor")
    }

    void "a sort value that a cursor cannot hold fails the page: #value"() {
        given:
        CursoredPage<String> result = CursoredPage.of(["a"], Pageable.from(0, 2), [Pageable.Cursor.of(value, 1L)], null)

        when:
        byTitle.connection(1, null, null, null, { result })

        then:
        IllegalStateException e = thrown()
        e.message.contains(message)

        where:
        value      | message
        null       | "not null"
        5          | "must be of type String, not Integer"
        "x" * 4000 | "too long"
    }

    void "a pagination is only made of types a cursor supports"() {
        when:
        KeysetPagination.by(Sort.of(Sort.Order.asc("title")), *types)

        then:
        thrown(IllegalArgumentException)

        where:
        types << [[], [Object], [URL, Long]]
    }

    private static String cursor(String values) {
        Base64.urlEncoder.withoutPadding().encodeToString(("keyset:" + values).getBytes("UTF-8"))
    }
}
