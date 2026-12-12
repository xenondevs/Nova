package xyz.xenondevs.nova.compiler

import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.diagnostics.DiagnosticReporter
import org.jetbrains.kotlin.diagnostics.reportOn
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.FirPropertyChecker
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.hasAnnotation
import org.jetbrains.kotlin.fir.declarations.utils.hasBackingField
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirGetClassCall
import org.jetbrains.kotlin.fir.expressions.FirVarargArgumentsExpression
import org.jetbrains.kotlin.fir.resolve.providers.symbolProvider
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirFileSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirTypeAliasSymbol
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.abbreviatedType
import org.jetbrains.kotlin.fir.types.classId
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.customAnnotations
import org.jetbrains.kotlin.fir.types.lowerBoundIfFlexible
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

private val SERIALIZABLE_CLASS_ID = ClassId.topLevel(FqName("kotlinx.serialization.Serializable"))
private val TRANSIENT_CLASS_ID = ClassId.topLevel(FqName("kotlinx.serialization.Transient"))
private val CONTEXTUAL_CLASS_ID = ClassId.topLevel(FqName("kotlinx.serialization.Contextual"))
private val POLYMORPHIC_CLASS_ID = ClassId.topLevel(FqName("kotlinx.serialization.Polymorphic"))
private val USE_SERIALIZERS_CLASS_ID = ClassId.topLevel(FqName("kotlinx.serialization.UseSerializers"))
private val USE_CONTEXTUAL_CLASS_ID = ClassId.topLevel(FqName("kotlinx.serialization.UseContextualSerialization"))
private val KSERIALIZER_CLASS_ID = ClassId.topLevel(FqName("kotlinx.serialization.KSerializer"))

private val ALIAS_PACKAGE = FqName("xyz.xenondevs.nova.registry.alias")
private val SERIALIZATION_PACKAGE = FqName("xyz.xenondevs.nova.serialization.kotlinx")

private val WRAPPER_SUFFIXES: Map<ClassId, String> = mapOf(
    ClassId(FqName("xyz.xenondevs.nova.registry"), FqName("RegistryEntry.Paper"), false) to "Entry",
    ClassId(FqName("xyz.xenondevs.nova.registry"), FqName("RegistryElementHolder.Paper"), false) to "Holder",
    ClassId(FqName("xyz.xenondevs.nova.registry"), FqName("RegistryEntrySet.Paper"), false) to "EntrySet",
    ClassId.topLevel(FqName("io.papermc.paper.registry.set.RegistryKeySet")) to "KeySet",
    ClassId.topLevel(FqName("io.papermc.paper.registry.tag.TagKey")) to "TagKey",
    ClassId.topLevel(FqName("io.papermc.paper.registry.TypedKey")) to "Key",
)

private val BUILTIN_SERIALIZABLE_INTERFACES: Set<ClassId> = setOf(
    ClassId.topLevel(FqName("kotlin.collections.List")),
    ClassId.topLevel(FqName("kotlin.collections.MutableList")),
    ClassId.topLevel(FqName("kotlin.collections.Set")),
    ClassId.topLevel(FqName("kotlin.collections.MutableSet")),
    ClassId.topLevel(FqName("kotlin.collections.Collection")),
    ClassId.topLevel(FqName("kotlin.collections.MutableCollection")),
    ClassId.topLevel(FqName("kotlin.collections.Map")),
    ClassId.topLevel(FqName("kotlin.collections.MutableMap")),
    ClassId(FqName("kotlin.collections"), FqName("Map.Entry"), false),
)

internal object SerializablePropertyChecker : FirPropertyChecker(MppCheckerKind.Common) {
    
    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(declaration: FirProperty) {
        val containingClass = context.containingDeclarations.lastOrNull() as? FirClassSymbol<*> ?: return
        val classSerializable = containingClass.resolvedAnnotationsWithArguments.findAnnotation(SERIALIZABLE_CLASS_ID) ?: return
        // If the class specifies a custom serializer, its properties are not serialized by the generated serializer
        if (classSerializable.customSerializerClassId() != null)
            return
        
        if (!declaration.hasBackingField || declaration.delegate != null)
            return
        if (declaration.hasAnnotation(TRANSIENT_CLASS_ID, context.session))
            return
        
        val returnType = declaration.returnTypeRef.coneTypeOrNull ?: return
        val propertyCustomSerializer = declaration.annotations.findAnnotation(SERIALIZABLE_CLASS_ID)?.customSerializerClassId()
        val propertyHasExplicitRuntimeStrategy =
            declaration.hasAnnotation(CONTEXTUAL_CLASS_ID, context.session) ||
                declaration.hasAnnotation(POLYMORPHIC_CLASS_ID, context.session)
        
        // If the property itself has a custom serializer that isn't the generated serializer for the property's
        // own wrapper type, skip the entire property (including nested type arguments)
        if (propertyCustomSerializer != null) {
            val expectedGenerated = resolveGeneratedAlias(returnType.lowerBoundIfFlexible())?.serializerClassId
            if (propertyCustomSerializer != expectedGenerated)
                return
        }
        
        val fileCoveredTypes by lazy(LazyThreadSafetyMode.NONE) { collectFileCoveredTypes() }
        val reportSource = declaration.returnTypeRef.source ?: declaration.source
        val reportedAliases = HashSet<String>()
        val reportedInterfaces = HashSet<ClassId>()
        
        checkType(
            type = returnType,
            enclosingCustomSerializer = propertyCustomSerializer,
            enclosingHasRuntimeStrategy = propertyHasExplicitRuntimeStrategy,
            fileCoveredTypes = fileCoveredTypes,
            reportedAliases = reportedAliases,
            reportedInterfaces = reportedInterfaces,
            reportAlias = { aliasName, originalName ->
                reporter.reportOn(reportSource, NovaDiagnostics.SERIALIZABLE_REGISTRY_ALIAS, aliasName, originalName)
            },
            reportImplicitPolymorphic = { interfaceName ->
                reporter.reportOn(reportSource, NovaDiagnostics.IMPLICIT_POLYMORPHIC_INTERFACE, interfaceName)
            }
        )
    }
    
    context(context: CheckerContext)
    private fun checkType(
        type: ConeKotlinType,
        enclosingCustomSerializer: ClassId?,
        enclosingHasRuntimeStrategy: Boolean,
        fileCoveredTypes: Set<ClassId>,
        reportedAliases: MutableSet<String>,
        reportedInterfaces: MutableSet<ClassId>,
        reportAlias: (aliasName: String, originalName: String) -> Unit,
        reportImplicitPolymorphic: (interfaceName: String) -> Unit
    ) {
        val coneType = type.lowerBoundIfFlexible()
        
        // Already using a generated serializable alias
        if (coneType.abbreviatedType?.classId?.packageFqName == ALIAS_PACKAGE)
            return
        
        val typeCustomSerializer = coneType.customAnnotations.findAnnotation(SERIALIZABLE_CLASS_ID)?.customSerializerClassId()
        val typeHasRuntimeStrategy =
            coneType.customAnnotations.findAnnotation(CONTEXTUAL_CLASS_ID) != null ||
                coneType.customAnnotations.findAnnotation(POLYMORPHIC_CLASS_ID) != null
        
        val match = resolveGeneratedAlias(coneType)
        if (match != null) {
            val effectiveSerializer = typeCustomSerializer ?: enclosingCustomSerializer
            if (effectiveSerializer == null || effectiveSerializer == match.serializerClassId) {
                if (reportedAliases.add(match.aliasName)) {
                    reportAlias(match.aliasName, match.originalName)
                }
            }
            return
        }
        
        // If this container/type has its own custom serializer, don't inspect it or its type arguments
        if (typeCustomSerializer != null)
            return
        
        val classId = coneType.classId
        if (classId != null && classId !in BUILTIN_SERIALIZABLE_INTERFACES) {
            val classSymbol = context.session.symbolProvider.getClassLikeSymbolByClassId(classId) as? FirClassSymbol<*>
            if (classSymbol != null) {
                val declSerializable = classSymbol.resolvedAnnotationsWithArguments.findAnnotation(SERIALIZABLE_CLASS_ID)
                if (classSymbol.classKind == ClassKind.INTERFACE) {
                    val hasRuntimeStrategy = typeHasRuntimeStrategy || enclosingHasRuntimeStrategy
                    val declarationSerializable = declSerializable != null ||
                        classSymbol.resolvedAnnotationsWithArguments.findAnnotation(POLYMORPHIC_CLASS_ID) != null
                    if (!hasRuntimeStrategy && !declarationSerializable && classId !in fileCoveredTypes) {
                        if (reportedInterfaces.add(classId)) {
                            reportImplicitPolymorphic(classId.relativeClassName.asString())
                        }
                    }
                    return
                }
                
                // A non-generic custom serializer does not serialize the class's type arguments
                val declSerializerClassId = declSerializable?.customSerializerClassId()
                if (declSerializerClassId != null) {
                    val serializerSymbol = context.session.symbolProvider.getClassLikeSymbolByClassId(declSerializerClassId) as? FirClassSymbol<*>
                    if (serializerSymbol != null && serializerSymbol.typeParameterSymbols.isEmpty())
                        return
                }
            }
        }
        
        for (arg in coneType.typeArguments) {
            val argType = arg.type ?: continue
            checkType(
                type = argType,
                enclosingCustomSerializer = null,
                enclosingHasRuntimeStrategy = false,
                fileCoveredTypes = fileCoveredTypes,
                reportedAliases = reportedAliases,
                reportedInterfaces = reportedInterfaces,
                reportAlias = reportAlias,
                reportImplicitPolymorphic = reportImplicitPolymorphic
            )
        }
    }
    
    context(context: CheckerContext)
    private fun collectFileCoveredTypes(): Set<ClassId> {
        val fileSymbol = context.containingDeclarations.firstOrNull() as? FirFileSymbol ?: return emptySet()
        val fileAnnotations = fileSymbol.resolvedAnnotationsWithArguments
        val covered = HashSet<ClassId>()
        for (annotation in fileAnnotations) {
            when (annotation.resolvedType.classId) {
                USE_CONTEXTUAL_CLASS_ID -> {
                    for (classId in annotation.classLiteralArguments()) {
                        covered += classId
                    }
                }
                
                USE_SERIALIZERS_CLASS_ID -> {
                    for (serializerClassId in annotation.classLiteralArguments()) {
                        val serializerSymbol = context.session.symbolProvider
                            .getClassLikeSymbolByClassId(serializerClassId) as? FirClassSymbol<*>
                            ?: continue
                        val serializedType = serializerSymbol.resolvedSuperTypes
                            .firstNotNullOfOrNull { it.findSupertype(KSERIALIZER_CLASS_ID) }
                            ?.typeArguments?.firstOrNull()?.type?.lowerBoundIfFlexible()
                            ?: continue
                        serializedType.classId?.let(covered::add)
                    }
                }
            }
        }
        return covered
    }
    
    context(context: CheckerContext)
    private fun resolveGeneratedAlias(coneType: ConeKotlinType): AliasMatch? {
        val wrapperClassId = coneType.classId ?: return null
        val suffix = WRAPPER_SUFFIXES[wrapperClassId] ?: return null
        val elementClassId = coneType.typeArguments.firstOrNull()?.type?.lowerBoundIfFlexible()?.classId ?: return null
        
        val elementTypeName = elementClassId.relativeClassName.asString().replace(".", "")
        val aliasName = "$elementTypeName$suffix"
        val aliasClassId = ClassId(ALIAS_PACKAGE, Name.identifier(aliasName))
        if (context.session.symbolProvider.getClassLikeSymbolByClassId(aliasClassId) !is FirTypeAliasSymbol)
            return null
        
        val serializerClassId = ClassId(SERIALIZATION_PACKAGE, Name.identifier("${aliasName}Serializer"))
        val originalName = "${wrapperClassId.relativeClassName.asString()}<${elementClassId.relativeClassName.asString()}>"
        return AliasMatch(aliasName, originalName, serializerClassId)
    }
    
    private data class AliasMatch(
        val aliasName: String,
        val originalName: String,
        val serializerClassId: ClassId,
    )
    
}

private fun List<FirAnnotation>.findAnnotation(classId: ClassId): FirAnnotation? =
    firstOrNull { it.resolvedType.classId == classId }

private fun FirAnnotation.customSerializerClassId(): ClassId? {
    val arg = argumentMapping.mapping.values.firstOrNull() ?: return null
    val classCall = arg as? FirGetClassCall ?: return null
    return classCall.targetClassId()
}

private fun FirAnnotation.classLiteralArguments(): List<ClassId> {
    val result = ArrayList<ClassId>()
    fun collect(expr: FirExpression) {
        when (expr) {
            is FirGetClassCall -> expr.targetClassId()?.let(result::add)
            is FirVarargArgumentsExpression -> expr.arguments.forEach(::collect)
            else -> Unit
        }
    }
    argumentMapping.mapping.values.forEach(::collect)
    return result
}

private fun FirGetClassCall.targetClassId(): ClassId? =
    resolvedType.typeArguments.firstOrNull()?.type?.lowerBoundIfFlexible()?.classId
