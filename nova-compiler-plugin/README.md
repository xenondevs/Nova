# nova-compiler-plugin

K2 FIR compiler inspections for Nova and Nova addons.

The inspections are reported as compiler warnings during normal Kotlin compilation.

## Inspections

- `NOVA_REGISTRY_ENTRY_COMPARISON`: Comparing a `RegistryEntry<T>` with `T` or a subtype of `T`.
- `NOVA_MATERIAL_USAGE`: Using Bukkit's legacy `Material` API instead of `ItemType` or `BlockType`.
- `NOVA_KEY_TO_STRING`: Calling `Key.toString()` explicitly or through string interpolation instead of `asString()`.
  `NamespacedKey` is excluded because its string representation is defined.
- `NOVA_SERIALIZABLE_REGISTRY_ALIAS`: Using raw Paper registry wrapper types (including with `@Contextual` or the generated serializer) in `@Serializable` classes instead of the generated type aliases in `xyz.xenondevs.nova.registry.alias`.
- `NOVA_IMPLICIT_POLYMORPHIC_INTERFACE`: Using an unannotated interface without a compile-time serializer in a `@Serializable` class, which `kotlinx.serialization` silently treats as runtime `@Polymorphic`.
  Add `@Serializable(with = ...)`, `@Polymorphic`, or `@Contextual`.

Inspections can be suppressed using Kotlin's standard `@Suppress` annotation and the diagnostic
name, for example `@Suppress("NOVA_MATERIAL_USAGE")`.
