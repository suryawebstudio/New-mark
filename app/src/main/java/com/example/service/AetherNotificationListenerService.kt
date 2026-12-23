package com.example.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NotificationSnapshot(
    val key: String,
    val appPackage: String,
    val title: String,
    val text: String,
    val postTime: Long
)

class AetherNotificationListenerService : NotificationListenerService() {

    companion object {
        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        private val _notifications = MutableStateFlow<List<NotificationSnapshot>>(emptyList())
        val notifications: StateFlow<List<NotificationSnapshot>> = _notifications.asStateFlow()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        _connected.value = true
        refreshNotifications()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _connected.value = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshNotifications()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshNotifications()
    }

    fun refreshNotifications() {
        val list = try {
            activeNotifications.orEmpty()
                .filter { it.packageName != packageName }
                .mapNotNull { sbn ->
                    val extras = sbn.notification?.extras ?: return@mapNotNull null
                    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                    val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                    if (title.isBlank() && text.isBlank()) return@mapNotNull null
                    NotificationSnapshot(
                        key = sbn.key,
                        appPackage = sbn.packageName,
                        title = title,
                        text = text,
                        postTime = sbn.postTime
                    )
                }
                .sortedByDescending { it.postTime }
                .take(20)
        } catch (_: SecurityException) {
            emptyList()
        }
        _notifications.value = list
    }
}
