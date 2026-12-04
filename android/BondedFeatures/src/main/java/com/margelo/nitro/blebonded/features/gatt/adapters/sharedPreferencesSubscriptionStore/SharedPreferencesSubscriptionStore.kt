package com.margelo.nitro.blebonded.features.gatt.adapters.sharedPreferencesSubscriptionStore

import android.content.Context
import com.margelo.nitro.blebonded.features.gatt.application.interfaces.SubscriptionStore
import com.margelo.nitro.blebonded.features.gatt.domain.SavedSubscription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Answers [SubscriptionStore] with the app's private preferences, as JSON under one key. */
class SharedPreferencesSubscriptionStore(context: Context) : SubscriptionStore {
  private val preferences = context.applicationContext.getSharedPreferences("com.devsilk.bonded", Context.MODE_PRIVATE)

  override suspend fun load(): List<SavedSubscription> =
    withContext(Dispatchers.IO) {
      val json = preferences.getString(KEY, null) ?: return@withContext emptyList()
      runCatching {
        val array = JSONArray(json)
        (0 until array.length()).map {
          val item = array.getJSONObject(it)
          SavedSubscription(item.getString("device"), item.getString("service"), item.getString("characteristic"), item.getBoolean("isIndication"))
        }
      }.getOrDefault(emptyList())
    }

  override suspend fun save(subscriptions: List<SavedSubscription>) {
    withContext(Dispatchers.IO) {
      val array = JSONArray()
      subscriptions.forEach {
        array.put(
          JSONObject().put("device", it.device).put("service", it.service).put("characteristic", it.characteristic).put("isIndication", it.isIndication),
        )
      }
      preferences.edit().putString(KEY, array.toString()).apply()
    }
  }

  private companion object {
    const val KEY = "subscriptions"
  }
}
