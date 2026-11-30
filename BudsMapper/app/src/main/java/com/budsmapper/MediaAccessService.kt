package com.budsmapper

import android.service.notification.NotificationListenerService

/**
 * Intentionally empty. Android only lets an app look up other apps' media players
 * (to pause, play or skip them reliably) if it holds notification access, and that
 * access is granted through this component. The app never reads notifications.
 */
class MediaAccessService : NotificationListenerService()
