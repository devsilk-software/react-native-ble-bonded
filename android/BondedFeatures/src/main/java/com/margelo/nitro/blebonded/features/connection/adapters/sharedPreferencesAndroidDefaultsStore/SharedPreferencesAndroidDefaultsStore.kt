package com.margelo.nitro.blebonded.features.connection.adapters.sharedPreferencesAndroidDefaultsStore

import android.content.Context
import com.margelo.nitro.blebonded.features.connection.application.interfaces.AndroidDefaultsStore
import com.margelo.nitro.blebonded.features.connection.domain.AndroidConnectionOptions
import com.margelo.nitro.blebonded.features.connection.domain.ServiceCacheRefresh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Answers [AndroidDefaultsStore] with the app's private preferences, as JSON under one key. */
class SharedPreferencesAndroidDefaultsStore(context: Context) : AndroidDefaultsStore {
  private val preferences = context.applicationContext.getSharedPreferences("com.devsilk.bonded", Context.MODE_PRIVATE)

  override suspend fun load(): AndroidConnectionOptions? =
    withContext(Dispatchers.IO) {
      val json = preferences.getString(KEY, null) ?: return@withContext null
      runCatching {
        val item = JSONObject(json)
        AndroidConnectionOptions(
          retryTransientErrors = item.getBoolean("retryTransientErrors"),
          closeGattOnDisconnect = item.getBoolean("closeGattOnDisconnect"),
          waitForBonding = item.getBoolean("waitForBonding"),
          discoveryDelayMs = item.getLong("discoveryDelayMs"),
          highPriorityDuringSetup = item.getBoolean("highPriorityDuringSetup"),
          refreshServiceCache = ServiceCacheRefresh.valueOf(item.getString("refreshServiceCache")),
          mtu = item.getInt("mtu"),
        )
      }.getOrNull()
    }

  override suspend fun save(defaults: AndroidConnectionOptions) {
    withContext(Dispatchers.IO) {
      val json =
        JSONObject()
          .put("retryTransientErrors", defaults.retryTransientErrors)
          .put("closeGattOnDisconnect", defaults.closeGattOnDisconnect)
          .put("waitForBonding", defaults.waitForBonding)
          .put("discoveryDelayMs", defaults.discoveryDelayMs)
          .put("highPriorityDuringSetup", defaults.highPriorityDuringSetup)
          .put("refreshServiceCache", defaults.refreshServiceCache.name)
          .put("mtu", defaults.mtu)
      preferences.edit().putString(KEY, json.toString()).apply()
    }
  }

  private companion object {
    const val KEY = "androidDefaults"
  }
}
