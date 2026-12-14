package com.margelo.nitro.blebonded.features.background.application.interfaces

import kotlinx.coroutines.flow.Flow

/** Whether the app is in the background. */
interface BackgroundEnvironment {
  /** True each time the app goes to the background, false each time it returns. */
  fun backgroundChanges(): Flow<Boolean>
}
