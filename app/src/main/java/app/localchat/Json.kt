package app.localchat

import org.json.JSONArray
import org.json.JSONObject

/** Small helpers over Android's built-in org.json, shared by the feature files. */
object Json {
    fun objects(array: JSONArray?): List<JSONObject> = List(array?.length() ?: 0) { array!!.getJSONObject(it) }

    fun strings(array: JSONArray?): List<String> = List(array?.length() ?: 0) { array!!.getString(it) }

    fun array(values: List<String>) = JSONArray(values)
}
