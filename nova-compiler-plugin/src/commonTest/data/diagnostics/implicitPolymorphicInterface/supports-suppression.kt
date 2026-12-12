import kotlinx.serialization.Serializable

interface UnannotatedInterface

@Serializable
class LocalSuppression(
    @Suppress("NOVA_IMPLICIT_POLYMORPHIC_INTERFACE")
    val prop: UnannotatedInterface,
)

@Suppress("NOVA_IMPLICIT_POLYMORPHIC_INTERFACE")
@Serializable
class ClassSuppression(
    val prop: UnannotatedInterface,
)
