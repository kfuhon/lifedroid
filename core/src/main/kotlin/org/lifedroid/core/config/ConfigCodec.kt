package org.lifedroid.core.config

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/** Reads and writes [LifeDroidConfig] documents. */
object ConfigCodec {

    val json: Json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    sealed interface DecodeResult {
        data class Success(
            val config: LifeDroidConfig,
            /** Non-fatal findings, for example unknown keys that were ignored. */
            val warnings: List<String>,
        ) : DecodeResult

        data class Failure(val errors: List<String>) : DecodeResult
    }

    fun encode(config: LifeDroidConfig): String = json.encodeToString(LifeDroidConfig.serializer(), config)

    fun toJsonObject(config: LifeDroidConfig): JsonObject =
        json.encodeToJsonElement(LifeDroidConfig.serializer(), config).jsonObject

    /**
     * Decodes and validates a configuration document. Older schema versions are migrated.
     * Documents from a newer, unknown schema version are rejected rather than silently misread.
     */
    fun decode(text: String): DecodeResult {
        val element = try {
            json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            return DecodeResult.Failure(listOf("Not valid JSON: ${e.message?.lineSequence()?.firstOrNull()}"))
        }
        if (element !is JsonObject) return DecodeResult.Failure(listOf("The document must be a JSON object."))
        return decode(element)
    }

    fun decode(element: JsonObject): DecodeResult {
        val version = (element["schemaVersion"] as? JsonPrimitive)?.intOrNull ?: LifeDroidConfig.CURRENT_SCHEMA_VERSION
        if (version > LifeDroidConfig.CURRENT_SCHEMA_VERSION) {
            return DecodeResult.Failure(
                listOf(
                    "schemaVersion $version is newer than this version of LifeDroid supports " +
                        "(${LifeDroidConfig.CURRENT_SCHEMA_VERSION}). Update the app.",
                ),
            )
        }
        if (version < 1) return DecodeResult.Failure(listOf("schemaVersion must be at least 1."))

        val migrated = ConfigMigrations.migrate(element, version)
        val warnings = unknownKeys(migrated, toJsonObject(LifeDroidConfig()), "").map { "Unknown setting ignored: $it" }

        val config = try {
            json.decodeFromJsonElement(LifeDroidConfig.serializer(), migrated)
        } catch (e: SerializationException) {
            return DecodeResult.Failure(listOf(e.message?.lineSequence()?.firstOrNull() ?: "Invalid configuration."))
        } catch (e: IllegalArgumentException) {
            return DecodeResult.Failure(listOf(e.message ?: "Invalid configuration."))
        }

        val errors = ConfigValidator.validate(config)
        if (errors.isNotEmpty()) return DecodeResult.Failure(errors)
        return DecodeResult.Success(config.copy(schemaVersion = LifeDroidConfig.CURRENT_SCHEMA_VERSION), warnings)
    }

    private fun unknownKeys(actual: JsonObject, reference: JsonObject, prefix: String): List<String> =
        actual.flatMap { (key, value) ->
            val path = if (prefix.isEmpty()) key else "$prefix.$key"
            val ref = reference[key]
            when {
                ref == null -> listOf(path)
                ref is JsonObject && value is JsonObject -> unknownKeys(value, ref, path)
                else -> emptyList()
            }
        }

    /** Returns the element at a dotted path such as `collectors.location.intervalSeconds`. */
    fun get(root: JsonObject, path: String): JsonElement? {
        var current: JsonElement = root
        for (part in path.split('.')) {
            current = (current as? JsonObject)?.get(part) ?: return null
        }
        return current
    }

    /** Returns a copy of [root] with the element at [path] replaced. Intermediate objects are created. */
    fun set(root: JsonObject, path: String, value: JsonElement): JsonObject {
        val parts = path.split('.')
        fun go(obj: JsonObject, index: Int): JsonObject {
            val key = parts[index]
            val newValue = if (index == parts.lastIndex) {
                value
            } else {
                go(obj[key] as? JsonObject ?: JsonObject(emptyMap()), index + 1)
            }
            return JsonObject(obj + (key to newValue))
        }
        return go(root, 0)
    }

    /** Deep-merges [patch] into [base]. Objects are merged recursively; everything else is replaced. */
    fun merge(base: JsonObject, patch: JsonObject): JsonObject {
        val result = base.toMutableMap()
        for ((key, value) in patch) {
            val existing = result[key]
            result[key] = if (existing is JsonObject && value is JsonObject) merge(existing, value) else value
        }
        return JsonObject(result)
    }

    internal fun schemaVersionOf(element: JsonObject): Int =
        (element["schemaVersion"] as? JsonPrimitive)?.int ?: LifeDroidConfig.CURRENT_SCHEMA_VERSION
}

/** Migrations from older schema versions. Each step transforms version N into N + 1. */
internal object ConfigMigrations {
    private val steps: Map<Int, (JsonObject) -> JsonObject> = mapOf(
        // 1 → 2: Google Drive support was removed. Such configurations keep logging locally.
        1 to { config ->
            if (ConfigCodec.get(config, "upload.provider") == JsonPrimitive("google_drive")) {
                ConfigCodec.set(config, "upload.provider", JsonPrimitive("none"))
            } else {
                config
            }
        },
    )

    fun migrate(element: JsonObject, fromVersion: Int): JsonObject {
        var current = element
        for (version in fromVersion until LifeDroidConfig.CURRENT_SCHEMA_VERSION) {
            val step = steps[version] ?: error("No migration from schema version $version")
            current = step(current)
        }
        return current
    }
}
