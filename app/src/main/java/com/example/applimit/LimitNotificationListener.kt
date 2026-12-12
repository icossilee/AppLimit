package com.example.applimit

import android.service.notification.NotificationListenerService

/**
 * 미디어 세션을 읽어 재생을 멈추기 위해 필요한 서비스입니다.
 * 알림 내용은 읽거나 저장하지 않습니다.
 */
class LimitNotificationListener : NotificationListenerService()
