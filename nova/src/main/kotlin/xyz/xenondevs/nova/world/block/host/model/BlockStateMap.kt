package xyz.xenondevs.nova.world.block.host.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Reads a real vanilla blockstate file and answers "which models, at which
 * rotation, does this state show?".
 *
 * ## Why this exists
 *
 * Every family used to carry a hand-written table mapping its state to a model
 * name and a yaw. Those tables were transcriptions of the vanilla blockstate
 * files, and transcriptions drift: iron bars, for instance, are not a post plus
 * four sides at all. Vanilla uses `post_ends`, a conditional `post`, `cap`,
 * `cap_alt`, `side` and `side_alt`, chosen by combinations of all four
 * connections. A hand-written "post + one side per connection" table can never
 * reproduce that, so custom bars never matched the block they sit on.
 *
 * The vanilla files for the twelve host blocks ship in the addon jar under
 * `vanilla_blockstates/`, are parsed here, and the resulting model list is used
 * directly. The display and the host block are then driven by the *same* source,
 * so they cannot disagree.
 *
 * Both blockstate formats are supported:
 *
 *  - `variants`: a map of property predicates to a model; the most specific
 *    predicate whose every listed property matches wins.
 *  - `multipart`: a list of parts, each applied when its `when` clause matches.
 *    `when` may contain `OR`/`AND` lists, and a value may be a `|`-separated set
 *    of alternatives.
 */
object BlockStateMap {

    /**
     * Raw vanilla blockstate JSON by block name (`warped_stairs`).
     *
     * Filled by [install] from the pack-build lookup file, so the engine ships no
     * vanilla data of its own: the files come from the game's own assets.
     */
    @Volatile
    private var sources: Map<String, String> = emptyMap()

    /** Replaces the blockstate sources and drops everything parsed from the previous ones. */
    fun install(newSources: Map<String, String>) {
        synchronized(cache) {
            sources = newSources
            cache.clear()
        }
    }

    fun isInstalled(): Boolean = sources.isNotEmpty()

    /** One model to draw, with the rotation the blockstate asks for. */
    data class Part(
        val model: String,
        val xRot: Float = 0f,
        val yRot: Float = 0f,
        val uvLock: Boolean = false
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Parsed once per block; a wall of fences resolves thousands of states. */
    private val cache = HashMap<String, Definition>()

    private sealed interface Definition {
        fun resolve(state: Map<String, String>): List<Part>

        class Variants(val entries: List<Pair<Map<String, String>, List<Part>>>) : Definition {
            override fun resolve(state: Map<String, String>): List<Part> {
                for ([predicate, parts] in entries) {
                    if (predicate.all { [k, v] -> state[k] == v })
                        return parts
                }
                return emptyList()
            }
        }

        class Multipart(val parts: List<Pair<Condition?, List<Part>>>) : Definition {
            override fun resolve(state: Map<String, String>): List<Part> {
                val out = ArrayList<Part>(4)
                for ([cond, models] in parts) {
                    if (cond == null || cond.test(state)) out += models
                }
                return out
            }
        }

        /** Returned for an unknown or unreadable block. */
        object Empty : Definition {
            override fun resolve(state: Map<String, String>): List<Part> = emptyList()
        }
    }

    /** A `when` clause: a leaf predicate, or an `OR`/`AND` of nested clauses. */
    private sealed interface Condition {
        fun test(state: Map<String, String>): Boolean

        /** Values may be `a|b`, meaning "either". */
        class Leaf(val checks: Map<String, List<String>>) : Condition {
            override fun test(state: Map<String, String>): Boolean =
                checks.all { [key, allowed] -> state[key] in allowed }
        }

        class Or(val any: List<Condition>) : Condition {
            override fun test(state: Map<String, String>) = any.any { it.test(state) }
        }

        class And(val all: List<Condition>) : Condition {
            override fun test(state: Map<String, String>) = all.all { it.test(state) }
        }
    }

    /**
     * Models shown by [blockName] in [state].
     *
     * [state] uses vanilla property names and vanilla value spellings, for
     * example `facing=north`, `half=top`, `north=low`.
     */
    fun partsFor(blockName: String, state: Map<String, String>): List<Part> =
        definition(blockName).resolve(state)

    /**
     * Every distinct [Part] the file can emit, rotation and uvlock included.
     *
     * [allModels] loses the rotation, which is what the uvlock baker needs, so
     * this returns the parts whole.
     */
    fun allParts(blockName: String): Set<Part> {
        val out = LinkedHashSet<Part>()
        when (val def = definition(blockName)) {
            is Definition.Variants -> def.entries.forEach { [unused, parts] -> out += parts }
            is Definition.Multipart -> def.parts.forEach { [unused, parts] -> out += parts }
            Definition.Empty -> {}
        }
        return out
    }

    /** Every model name the file can emit, used to generate item definitions. */
    fun allModels(blockName: String): Set<String> {
        val out = LinkedHashSet<String>()
        when (val def = definition(blockName)) {
            is Definition.Variants -> def.entries.forEach { [unused, parts] -> parts.forEach { out += it.model } }
            is Definition.Multipart -> def.parts.forEach { [unused, parts] -> parts.forEach { out += it.model } }
            Definition.Empty -> {}
        }
        return out
    }

    private fun definition(blockName: String): Definition = synchronized(cache) {
        cache.getOrPut(blockName) { parse(sources[blockName]) }
    }

    private fun parse(text: String?): Definition {
        if (text == null) return Definition.Empty
        val root = json.parseToJsonElement(text).jsonObject

        return when {
            root.containsKey("multipart") -> parseMultipart(root["multipart"]!!.jsonArray)
            root.containsKey("variants") -> parseVariants(root["variants"]!!.jsonObject)
            else -> Definition.Empty
        }
    }

    private fun parseVariants(obj: JsonObject): Definition {
        val entries = ArrayList<Pair<Map<String, String>, List<Part>>>(obj.size)
        for ([key, value] in obj) {
            val predicate = if (key.isEmpty()) emptyMap() else key.split(',')
                .mapNotNull { part ->
                    val i = part.indexOf('=')
                    if (i < 0) null else part.substring(0, i) to part.substring(i + 1)
                }.toMap()
            entries += predicate to parseApply(value)
        }
        // Most specific first: a shorter predicate is a superset and would
        // otherwise shadow the exact match.
        entries.sortByDescending { it.first.size }
        return Definition.Variants(entries)
    }

    private fun parseMultipart(arr: JsonArray): Definition {
        val parts = ArrayList<Pair<Condition?, List<Part>>>(arr.size)
        for (element in arr) {
            val obj = element.jsonObject
            val apply = obj["apply"] ?: continue
            val condition = obj["when"]?.let { parseCondition(it.jsonObject) }
            parts += condition to parseApply(apply)
        }
        return Definition.Multipart(parts)
    }

    private fun parseCondition(obj: JsonObject): Condition {
        obj["OR"]?.let { return Condition.Or(it.jsonArray.map { e -> parseCondition(e.jsonObject) }) }
        obj["AND"]?.let { return Condition.And(it.jsonArray.map { e -> parseCondition(e.jsonObject) }) }
        return Condition.Leaf(obj.mapValues { [unused, v] -> v.jsonPrimitive.content.split('|') })
    }

    /**
     * `apply` is either one model or a weighted list; the first entry is used,
     * because a display shows a single deterministic model and vanilla's random
     * pick cannot be reproduced by a static item model anyway.
     */
    private fun parseApply(element: JsonElement): List<Part> {
        val obj = when (element) {
            is JsonArray -> element.firstOrNull()?.jsonObject ?: return emptyList()
            is JsonObject -> element
            else -> return emptyList()
        }
        val model = obj["model"]?.jsonPrimitive?.content ?: return emptyList()
        return listOf(
            Part(
                model = model.substringAfter(':').removePrefix("block/"),
                xRot = (obj["x"] as? JsonPrimitive)?.content?.toFloatOrNull() ?: 0f,
                yRot = (obj["y"] as? JsonPrimitive)?.content?.toFloatOrNull() ?: 0f,
                uvLock = (obj["uvlock"] as? JsonPrimitive)?.content?.toBoolean() ?: false
            )
        )
    }
}
