package io.github.clovercmd.otozuku.data

import org.json.JSONArray
import org.json.JSONObject

/** JSON export/import for routines and profiles. Data never leaves the device unless shared. */
object Backup {
    fun export(routines: List<RoutineEntity>, profiles: List<ProfileEntity>): String {
        val root = JSONObject()
        root.put("app", "Otozuku")
        root.put("version", 1)
        root.put("routines", JSONArray().apply {
            routines.forEach { r ->
                put(JSONObject().apply {
                    put("name", r.name)
                    put("enabled", r.enabled)
                    put("triggerType", r.triggerType)
                    put("triggerValue", r.triggerValue)
                    put("conditionType", r.conditionType)
                    put("actions", JSONArray().apply {
                        r.actions().forEach { a ->
                            put(JSONObject().apply {
                                put("type", a.type.name)
                                put("value", a.value)
                            })
                        }
                    })
                })
            }
        })
        root.put("profiles", JSONArray().apply {
            profiles.filter { !it.builtin }.forEach { p ->
                put(JSONObject().apply {
                    put("name", p.name)
                    put("description", p.description)
                    put("actions", JSONArray().apply {
                        p.actions().forEach { a ->
                            put(JSONObject().apply {
                                put("type", a.type.name)
                                put("value", a.value)
                            })
                        }
                    })
                })
            }
        })
        return root.toString(2)
    }

    data class ImportResult(val routines: List<RoutineEntity>, val profiles: List<ProfileEntity>)

    /** Throws IllegalArgumentException with an Indonesian message on invalid input. */
    fun import(json: String): ImportResult {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw IllegalArgumentException("File bukan JSON yang valid.")
        }
        if (root.optString("app") != "Otozuku") {
            throw IllegalArgumentException("File ini bukan cadangan Otozuku.")
        }
        fun parseActions(array: JSONArray?): List<OtoAction> {
            if (array == null) return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                val type = runCatching { ActionType.valueOf(obj.optString("type")) }
                    .getOrNull() ?: return@mapNotNull null
                OtoAction(type, obj.optString("value"))
            }
        }
        val routines = mutableListOf<RoutineEntity>()
        val routineArray = root.optJSONArray("routines")
        if (routineArray != null) {
            for (i in 0 until routineArray.length()) {
                val obj = routineArray.optJSONObject(i) ?: continue
                val name = obj.optString("name")
                if (name.isBlank()) continue
                routines += RoutineEntity(
                    name = name,
                    enabled = obj.optBoolean("enabled", true),
                    triggerType = obj.optString("triggerType", TriggerType.MANUAL.name),
                    triggerValue = obj.optString("triggerValue"),
                    conditionType = obj.optString("conditionType", ConditionType.NONE.name),
                    actionsEncoded = ActionCodec.encode(parseActions(obj.optJSONArray("actions"))),
                )
            }
        }
        val profiles = mutableListOf<ProfileEntity>()
        val profileArray = root.optJSONArray("profiles")
        if (profileArray != null) {
            for (i in 0 until profileArray.length()) {
                val obj = profileArray.optJSONObject(i) ?: continue
                val name = obj.optString("name")
                if (name.isBlank()) continue
                profiles += ProfileEntity(
                    name = name,
                    description = obj.optString("description"),
                    actionsEncoded = ActionCodec.encode(parseActions(obj.optJSONArray("actions"))),
                    builtin = false,
                )
            }
        }
        return ImportResult(routines, profiles)
    }
}
