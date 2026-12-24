package example.kotlin

import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.annotation.Argument
import io.micronaut.graphql.annotation.Batched
import io.micronaut.graphql.annotation.ContextValue
import io.micronaut.graphql.annotation.Field
import io.micronaut.graphql.annotation.GraphQLApi
import io.micronaut.graphql.annotation.Mutation
import io.micronaut.graphql.annotation.Query
import io.micronaut.graphql.annotation.Source

@Introspected
data class Volume(val id: String, val title: String)

interface VolumeByIdContract<T> {
    @Query
    fun volume(id: String): T?
}

interface VolumeContract {
    @Query
    fun volumes(@Argument("first") limit: Int?): List<Volume>

    @Query
    fun volumeDefault(): String = "default"

    @Query
    suspend fun volumeSuspend(@Argument("name") other: String): String

    @Query
    fun volumeTenant(@ContextValue("tenant") tenant: String?): String

    @Field
    fun shout(@Source volume: Volume, upper: Boolean?): String

    @Field
    @Batched
    fun batchedTitle(@Source volumes: List<Volume>): List<String>

    @Mutation
    fun addVolume(title: String): Volume
}

abstract class VolumeCountContract {
    @Query
    abstract fun volumeCount(): Int
}

@GraphQLApi
class VolumeApi : VolumeContract, VolumeByIdContract<Volume> {
    override fun volume(id: String): Volume = Volume(id, "byId")

    override fun volumes(limit: Int?): List<Volume> = listOf(Volume("1", "limit=$limit"))

    override suspend fun volumeSuspend(other: String): String = "suspend $other"

    override fun volumeTenant(tenant: String?): String = "tenant=$tenant"

    override fun shout(volume: Volume, upper: Boolean?): String = "${volume.title}:$upper"

    override fun batchedTitle(volumes: List<Volume>): List<String> = volumes.map { "batched ${it.title}" }

    override fun addVolume(title: String): Volume = Volume("2", title)
}

@GraphQLApi
class VolumeCountApi : VolumeCountContract() {
    override fun volumeCount(): Int = 1
}
