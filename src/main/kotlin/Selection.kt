package udgu.dev.nerei.data
import udgu.dev.nerei.schedule.Base
@kotlinx.serialization.Serializable
data class Selection(
    val depKey: String,
    val specName: String,
    val course: Int?,
    val base: Base?,
    val group: String,

    val sub: String,
)
