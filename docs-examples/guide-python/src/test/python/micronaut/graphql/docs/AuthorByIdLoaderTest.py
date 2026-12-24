from typing import Annotated

from jakarta.inject import Inject
from micronaut.context.annotation import Property
from micronaut.test.extensions.junit5.annotation import MicronautTest
from org.junit.jupiter.api import Test

from .AuthorByIdLoader import AuthorByIdLoader


@MicronautTest
@Property(name="spec.name", value="AuthorByIdLoaderTest")
class AuthorByIdLoaderTest:

    loader: Annotated[AuthorByIdLoader, Inject]

    @Test
    def test_loads_authors_by_their_ids(self) -> None:
        authors = self.loader.load({"banks"}).toCompletableFuture().join()
        assert authors["banks"].name == "Iain M. Banks"
