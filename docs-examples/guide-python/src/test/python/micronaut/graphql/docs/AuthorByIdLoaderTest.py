from typing import Annotated

from jakarta.inject import Inject
from java.lang import String
from micronaut.graphql.test import GraphQLTester
from micronaut.test.extensions.junit5.annotation import MicronautTest
from org.junit.jupiter.api import Test


@MicronautTest
class AuthorByIdLoaderTest:

    tester: Annotated[GraphQLTester, Inject]

    @Test
    def test_loads_authors_by_their_ids(self) -> None:
        (self.tester.document("{ writer(id: \"banks\") { name } }")
            .execute()
            .path("writer.name").entity(String).isEqualTo("Iain M. Banks"))
