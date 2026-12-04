package com.margelo.nitro.blebonded.features.connection.adapters.sharedPreferencesActiveConnectionStore

import android.content.Context
import com.margelo.nitro.blebonded.features.connection.application.interfaces.ActiveConnectionStore
import com.margelo.nitro.blebonded.features.connection.domain.ActiveConnection
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Answers [ActiveConnectionStore] with the app's private preferences, as JSON under one key. */
class SharedPreferencesActiveConnectionStore(context: Context) : ActiveConnectionStore {
  private val preferences = context.applicationContext.getSharedPreferences("com.devsilk.bonded", Context.MODE_PRIVATE)

  override suspend fun load(): List<ActiveConnection> =
    withContext(Dispatchers.IO) {
      val json = preferences.getString(KEY, null) ?: return@withContext emptyList()
      runCatching {
        val array = JSONArray(json)
        (0 until array.length()).map {
          val item = array.getJSONObject(it)
          ActiveConnection(DeviceId(item.getString("id")), if (item.has("reconnectTimeoutMs")) item.getLong("reconnectTimeoutMs") else null)
        }
      }.getOrDefault(emptyList())
    }

  override suspend fun save(connections: List<ActiveConnection>) {
    withContext(Dispatchers.IO) {
      val array = JSONArray()
      connections.forEach { array.put(JSONObject().put("id", it.id.rawValue).putOpt("reconnectTimeoutMs", it.reconnectTimeoutMs)) }
      preferences.edit().putString(KEY, array.toString()).apply()
    }
  }

  private companion object {
    const val KEY = "activeConnections"
  }
}
