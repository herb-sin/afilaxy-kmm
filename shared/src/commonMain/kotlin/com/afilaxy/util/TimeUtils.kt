package com.afilaxy.util

import kotlin.time.Clock

object TimeUtils {
    fun currentTimeMillis(): Long = Clock.System.now().toEpochMilliseconds()
}
