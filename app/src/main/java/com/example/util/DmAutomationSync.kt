package com.example.util

import kotlinx.coroutines.sync.Mutex

/**
 * Coordinates DM scanning, partner verification, confirmation delivery, and queue insertion
 * between foreground ViewModels and background WorkManager workers so concurrent cycles never
 * double-send welcome DMs or race on verification baselines.
 */
object DmAutomationSync {
    val scanAndVerifyMutex = Mutex()
    val sendDmMutex = Mutex()
}
