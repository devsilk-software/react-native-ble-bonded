package com.margelo.nitro.blebonded.features.background.adapters.systemBackgroundEnvironment

import com.margelo.nitro.blebonded.features.background.application.interfaces.BackgroundEnvironment
import com.margelo.nitro.blebonded.infrastructure.lifecycle.AppForeground
import kotlinx.coroutines.flow.Flow

/** Answers [BackgroundEnvironment] with the app's activity lifecycle. */
class SystemBackgroundEnvironment(private val foreground: AppForeground) : BackgroundEnvironment {
  override fun backgroundChanges(): Flow<Boolean> = foreground.backgroundChanges()
}
