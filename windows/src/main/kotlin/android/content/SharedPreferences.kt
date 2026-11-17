package android.content

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

interface SharedPreferences {
    fun getString(key: String, defValue: String?): String?
    fun getStringSet(key: String, defValues: Set<String>?): Set<String>?
    fun getInt(key: String, defValue: Int): Int
    fun getLong(key: String, defValue: Long): Long
    fun getFloat(key: String, defValue: Float): Float
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun contains(key: String): Boolean
    val all: Map<String, *>
    fun edit(): Editor

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putStringSet(key: String, values: Set<String>?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun putFloat(key: String, value: Float): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun remove(key: String): Editor
        fun clear(): Editor
        fun commit(): Boolean
        fun apply()
    }
}

/** Einstellungen als JSON-Datei unter %USERPROFILE%\.sunflix\prefs\<name>.json */
class FilePreferences private constructor(private val file: File) : SharedPreferences {
    companion object {
        private val instances = ConcurrentHashMap<String, FilePreferences>()
        private val dir = File(Context.home, "prefs").apply { mkdirs() }
        fun get(name: String): FilePreferences = instances.getOrPut(name) { FilePreferences(File(dir, "$name.json")) }
    }

    private val map: MutableMap<String, Any?> = ConcurrentHashMap<String, Any?>().also { m ->
        runCatching {
            if (file.exists()) {
                val o = JSONObject(file.readText())
                o.keys().forEach { k ->
                    val v = o.get(k)
                    m[k] = when (v) {
                        is JSONArray -> List(v.length()) { v.getString(it) }.toSet()
                        is JSONObject -> {
                            // Zahlen mit Typ: {"t":"L","v":123}
                            when (v.optString("t")) {
                                "L" -> v.getLong("v")
                                "F" -> v.getDouble("v").toFloat()
                                "I" -> v.getInt("v")
                                else -> v.toString()
                            }
                        }
                        else -> v
                    }
                }
            }
        }
    }

    @Synchronized
    private fun save() {
        val o = JSONObject()
        map.forEach { (k, v) ->
            when (v) {
                null -> {}
                is Set<*> -> o.put(k, JSONArray(v.map { it.toString() }))
                is Long -> o.put(k, JSONObject().put("t", "L").put("v", v))
                is Float -> o.put(k, JSONObject().put("t", "F").put("v", v.toDouble()))
                is Int -> o.put(k, JSONObject().put("t", "I").put("v", v))
                else -> o.put(k, v)
            }
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    override fun getString(key: String, defValue: String?) = map[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?) = (map[key] as? Set<String>) ?: defValues
    override fun getInt(key: String, defValue: Int) = (map[key] as? Number)?.toInt() ?: defValue
    override fun getLong(key: String, defValue: Long) = (map[key] as? Number)?.toLong() ?: defValue
    override fun getFloat(key: String, defValue: Float) = (map[key] as? Number)?.toFloat() ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = map[key] as? Boolean ?: defValue
    override fun contains(key: String) = map.containsKey(key)
    override val all: Map<String, *> get() = HashMap(map)

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = HashMap<String, Any?>()
        private val removed = HashSet<String>()
        private var clear = false
        override fun putString(key: String, value: String?) = chg { if (value == null) removed += key else changes[key] = value }
        override fun putStringSet(key: String, values: Set<String>?) = chg { if (values == null) removed += key else changes[key] = values.toSet() }
        override fun putInt(key: String, value: Int) = chg { changes[key] = value }
        override fun putLong(key: String, value: Long) = chg { changes[key] = value }
        override fun putFloat(key: String, value: Float) = chg { changes[key] = value }
        override fun putBoolean(key: String, value: Boolean) = chg { changes[key] = value }
        override fun remove(key: String) = chg { removed += key }
        override fun clear() = chg { clear = true }
        override fun commit(): Boolean {
            synchronized(this@FilePreferences) {
                if (clear) map.clear()
                removed.forEach { map.remove(it) }
                changes.forEach { (k, v) -> map[k] = v }
                save()
            }
            return true
        }
        override fun apply() { commit() }
        private inline fun chg(block: () -> Unit): SharedPreferences.Editor { block(); return this }
    }
}
