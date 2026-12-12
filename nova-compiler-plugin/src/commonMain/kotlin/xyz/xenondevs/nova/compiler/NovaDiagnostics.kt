package xyz.xenondevs.nova.compiler

import org.jetbrains.kotlin.diagnostics.KtDiagnosticFactory0
import org.jetbrains.kotlin.diagnostics.KtDiagnosticFactory1
import org.jetbrains.kotlin.diagnostics.KtDiagnosticFactory2
import org.jetbrains.kotlin.diagnostics.KtDiagnosticFactoryToRendererMap
import org.jetbrains.kotlin.diagnostics.KtDiagnosticsContainer
import org.jetbrains.kotlin.diagnostics.Severity
import org.jetbrains.kotlin.diagnostics.SourceElementPositioningStrategies
import org.jetbrains.kotlin.diagnostics.rendering.BaseDiagnosticRendererFactory
import org.jetbrains.kotlin.diagnostics.rendering.CommonRenderers

internal object NovaDiagnostics : KtDiagnosticsContainer() {
    
    val REGISTRY_ENTRY_COMPARISON = diagnostic("NOVA_REGISTRY_ENTRY_COMPARISON")
    val MATERIAL_USAGE = diagnostic("NOVA_MATERIAL_USAGE")
    val KEY_TO_STRING = diagnostic("NOVA_KEY_TO_STRING")
    
    val SERIALIZABLE_REGISTRY_ALIAS = KtDiagnosticFactory2<String, String>(
        "NOVA_SERIALIZABLE_REGISTRY_ALIAS",
        Severity.WARNING,
        SourceElementPositioningStrategies.DEFAULT,
        Any::class,
        NovaDiagnosticMessages
    )
    
    val IMPLICIT_POLYMORPHIC_INTERFACE = KtDiagnosticFactory1<String>(
        "NOVA_IMPLICIT_POLYMORPHIC_INTERFACE",
        Severity.WARNING,
        SourceElementPositioningStrategies.DEFAULT,
        Any::class,
        NovaDiagnosticMessages
    )
    
    private fun diagnostic(name: String) = KtDiagnosticFactory0(
        name,
        Severity.WARNING,
        SourceElementPositioningStrategies.DEFAULT,
        Any::class,
        NovaDiagnosticMessages
    )
    
    override fun getRendererFactory(): BaseDiagnosticRendererFactory = NovaDiagnosticMessages
    
}

private object NovaDiagnosticMessages : BaseDiagnosticRendererFactory() {
    
    override val MAP by KtDiagnosticFactoryToRendererMap("NovaDiagnostics") { map ->
        map.put(
            NovaDiagnostics.REGISTRY_ENTRY_COMPARISON,
            "Nova: Do not compare RegistryEntry<T> with T. Compare entries or their values instead."
        )
        map.put(
            NovaDiagnostics.MATERIAL_USAGE,
            "Nova: Do not use Material. Use ItemType or BlockType instead."
        )
        map.put(
            NovaDiagnostics.KEY_TO_STRING,
            "Nova: Do not call Key.toString(), including through string interpolation. Use asString() instead."
        )
        map.put(
            NovaDiagnostics.SERIALIZABLE_REGISTRY_ALIAS,
            "Nova: Use {0} instead of {1} in @Serializable classes.",
            CommonRenderers.STRING,
            CommonRenderers.STRING
        )
        map.put(
            NovaDiagnostics.IMPLICIT_POLYMORPHIC_INTERFACE,
            "Nova: Interface {0} has no compile-time serializer and will use runtime polymorphic serialization. Add @Serializable(with = ...), @Polymorphic, or @Contextual.",
            CommonRenderers.STRING
        )
    }
    
}
