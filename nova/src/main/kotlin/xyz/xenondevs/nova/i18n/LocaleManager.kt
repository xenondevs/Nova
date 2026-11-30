package xyz.xenondevs.nova.i18n

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.renderer.TranslatableComponentRenderer
import net.kyori.adventure.translation.Translator
import net.minecraft.locale.Language
import net.minecraft.network.chat.FormattedText
import net.minecraft.util.FormattedCharSequence
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerLocaleChangeEvent
import xyz.xenondevs.commons.provider.MutableProvider
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.mutableProvider
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.resources.ResourceGeneration
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder
import xyz.xenondevs.nova.resources.lookup.ResourceLookups
import xyz.xenondevs.nova.util.PlayerMapManager
import xyz.xenondevs.nova.util.component.adventure.MessageFormatConverter
import xyz.xenondevs.nova.util.component.adventure.toMinecraftLocaleCode
import xyz.xenondevs.nova.util.data.readJson
import xyz.xenondevs.nova.util.data.useZip
import xyz.xenondevs.nova.util.formatSafely
import xyz.xenondevs.nova.util.registerEvents
import java.text.MessageFormat
import java.util.*
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.walk

object LocaleManager : Listener {
    
    private val RENDERER = TranslatableComponentRenderer.usingTranslationSource(NovaTranslator)
    private val playerLocales: MutableMap<Player, MutableProvider<Locale>> = PlayerMapManager.createMap()
    private var vanillaTranslations: Map<String, Map<String, String>> = emptyMap()
    
    @InternalInit(stage = PRE_WORLD)
    private fun registerListener() {
        registerEvents()
    }
    
    @InternalInit(
        stage = POST_WORLD,
        dispatcher = ASYNC,
        runAfter = [ResourceGeneration.PostWorld::class]
    )
    private suspend fun loadLanguages() = withContext(Dispatchers.IO) {
        if (ResourcePackBuilder.MCASSETS_ZIP.exists()) {
            vanillaTranslations = ResourcePackBuilder.MCASSETS_ZIP.useZip { root ->
                root.resolve("assets/minecraft/lang/").walk()
                    .filter { !it.isDirectory() && it.extension.equals("json", true) }
                    .filter { it.name != "deprecated.json" }
                    .associate { file -> file.nameWithoutExtension to async { file.readJson<Map<String, String>>() } }
                    .mapValues { [_, v] -> v.await() }
            }
        }
        
        Language.inject(NovaLanguage)
    }
    
    /**
     * Checks whether Nova is aware of a translation for [key] in [lang].
     */
    fun hasTranslation(lang: String, key: String): Boolean {
        if (ResourceLookups.language[lang.lowercase()]?.contains(key) == true)
            return true
        return vanillaTranslations[lang.lowercase()]?.contains(key) == true
    }
    
    /**
     * Gets the format string for [key] in [lang], or null if none was found.
     */
    fun getFormatStringOrNull(lang: String, key: String): String? {
        return ResourceLookups.language[lang.lowercase()]?.get(key)
            ?: vanillaTranslations[lang.lowercase()]?.get(key)
    }
    
    /**
     * Gets the format string for [key] in [lang], falling back the format string
     * to `en_us` or the [key] itself if none was found.
     */
    fun getFormatString(lang: String, key: String): String {
        var formatString = getFormatStringOrNull(lang, key)
        if (formatString == null && lang != "en_us")
            formatString = getFormatStringOrNull("en_us", key)
        return formatString ?: key
    }
    
    /**
     * Gets the translation for [key] in [lang] using [args], or null if there is no format string.
     */
    fun getTranslationOrNull(lang: String, key: String, vararg args: Any): String? {
        return getFormatStringOrNull(lang, key)?.let { String.formatSafely(it, *args) }
    }
    
    /**
     * Gets the translation for [key] in [lang] using [args], falling back the translation
     * to `en_us` or the [key] itself if none was found.
     */
    fun getTranslation(lang: String, key: String, vararg args: Any): String {
        var translation = getTranslationOrNull(lang, key, *args)
        if (translation == null && lang != "en_us")
            translation = getTranslationOrNull("en_us", key, *args)
        return translation ?: key
    }
    
    /**
     * Renders the translatable parts of [component] in the given [locale].
     */
    fun render(component: Component, locale: Locale): Component {
        return RENDERER.render(component, locale)
    }
    
    /**
     * Gets a provider containing the [player's locale][Player.locale]
     * that updates when the player changes their language.
     */
    fun getLocaleProvider(player: Player): Provider<Locale> =
        playerLocales.getOrPut(player) { mutableProvider(player.locale()) }
    
    @EventHandler
    private fun handlePlayerLocaleChange(event: PlayerLocaleChangeEvent) {
        playerLocales[event.player]?.set(event.locale())
    }
    
    private object NovaLanguage : Language() {
        
        private val delegate = getInstance()
        
        override fun getOrDefault(key: String): String {
            return getTranslationOrNull("en_us", key) ?: delegate.getOrDefault(key)
        }
        
        override fun getOrDefault(key: String, fallback: String): String {
            return getTranslationOrNull("en_us", key) ?: delegate.getOrDefault(key, fallback)
        }
        
        override fun has(key: String): Boolean {
            return hasTranslation("en_us", key) || delegate.has(key)
        }
        
        override fun isDefaultRightToLeft(): Boolean {
            return delegate.isDefaultRightToLeft
        }
        
        override fun getVisualOrder(text: FormattedText): FormattedCharSequence {
            return delegate.getVisualOrder(text)
        }
        
    }
    
    private object NovaTranslator : Translator {
        
        override fun name(): Key = Key.key("nova", "translator")
        
        override fun translate(key: String, locale: Locale): MessageFormat? {
            return getFormatStringOrNull(locale.toMinecraftLocaleCode(), key)
                ?.let(MessageFormatConverter::formatStringToMessageFormat)
        }
        
    }
    
}
