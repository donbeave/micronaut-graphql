# tag::imports[]
from java.util.concurrent import CompletableFuture, CompletionStage
from jakarta.inject import Named, Singleton
from micronaut.context.annotation import Requires
from org.dataloader import MappedBatchLoader

from .Author import Author
# end::imports[]


@Requires(property="spec.name", value="AuthorByIdLoaderTest")
# tag::clazz[]
@Singleton
@Named("authorById")
class AuthorByIdLoader(MappedBatchLoader[str, Author]):

    _authors = {
        "banks": Author("banks", "Iain M. Banks"),
        "leckie": Author("leckie", "Ann Leckie"),
    }

    def load(self, ids: set[str]) -> CompletionStage[dict[str, Author]]:
        return CompletableFuture.completedFuture(
            {author_id: self._authors[str(author_id)] for author_id in ids if str(author_id) in self._authors}
        )
# end::clazz[]
