package com.margelo.nitro.blebonded.features.connection.adapters.sharedPreferencesActiveConnectionStore

import android.content.Context
import com.margelo.nitro.blebonded.features.connection.application.interfaces.ActiveConnectionStore
import com.margelo.nitro.blebonded.features.connection.domain.ActiveConnection
import com.margelo.nitro.blebonded.features.connection.domain.AndroidConnectionOverrides
import com.margelo.nitro.blebonded.features.connection.domain.ConnectionPriority
import com.margelo.nitro.blebonded.features.connection.domain.ServiceCacheRefresh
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
          ActiveConnection(
            DeviceId(item.getString("id")),
            item.longOrNull("reconnectTimeoutMs"),
            item.optJSONObject("android")?.toOverrides() ?: AndroidConnectionOverrides(),
            if (item.has("priority")) ConnectionPriority.valueOf(item.getString("priority")) else null,
          )
        }
      }.getOrDefault(emptyList())
    }

  override suspend fun save(connections: List<ActiveConnection>) {
    withContext(Dispatchers.IO) {
      val array = JSONArray()
      connections.forEach {
        array.put(
          JSONObject()
            .put("id", it.id.rawValue)
            .putOpt("reconnectTimeoutMs", it.reconnectTimeoutMs)
            .put("android", it.android.toJson())
            .putOpt("priority", it.priority?.name),
        )
      }
      preferences.edit().putString(KEY, array.toString()).apply()
    }
  }

  private fun AndroidConnectionOverrides.toJson() =
    JSONObject()
      .putOpt("retryTransientErrors", retryTransientErrors)
      .putOpt("closeGattOnDisconnect", closeGattOnDisconnect)
      .putOpt("waitForBonding", waitForBonding)
      .putOpt("discoveryDelayMs", discoveryDelayMs)
      .putOpt("highPriorityDuringSetup", highPriorityDuringSetup)
      .putOpt("refreshServiceCache", refreshServiceCache?.name)
      .putOpt("mtu", mtu)

  private fun JSONObject.toOverrides() =
    AndroidConnectionOverrides(
      retryTransientErrors = booleanOrNull("retryTransientErrors"),
      closeGattOnDisconnect = booleanOrNull("closeGattOnDisconnect"),
      waitForBonding = booleanOrNull("waitForBonding"),
      discoveryDelayMs = longOrNull("discoveryDelayMs"),
      highPriorityDuringSetup = booleanOrNull("highPriorityDuringSetup"),
      refreshServiceCache = if (has("refreshServiceCache")) ServiceCacheRefresh.valueOf(getString("refreshServiceCache")) else null,
      mtu = if (has("mtu")) getInt("mtu") else null,
    )

  private fun JSONObject.longOrNull(key: String) = if (has(key)) getLong(key) else null

  private fun JSONObject.booleanOrNull(key: String) = if (has(key)) getBoolean(key) else null

  private companion object {
    const val KEY = "activeConnections"
  }
}
