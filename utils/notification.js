// #ifdef APP-PLUS
import logger from './logger.js'
let _notificationId = 1001

export function show() {
  try {
    const Context = plus.android.importClass('android.content.Context')
    const NotificationManager = plus.android.importClass('android.app.NotificationManager')
    const NotificationChannel = plus.android.importClass('android.app.NotificationChannel')
    const NotificationBuilder = plus.android.importClass('android.app.Notification$Builder')
    const Intent = plus.android.importClass('android.content.Intent')
    const PendingIntent = plus.android.importClass('android.app.PendingIntent')
    const Build = plus.android.importClass('android.os.Build')

    const main = plus.android.runtimeMainActivity()
    const manager = main.getSystemService(Context.NOTIFICATION_SERVICE)

    if (Build.VERSION.SDK_INT >= 26) {
      const channel = new NotificationChannel(
        'clipboard_monitor',
        '剪切板捕获',
        NotificationManager.IMPORTANCE_LOW
      )
      channel.setDescription('剪切板捕获服务通知')
      channel.setShowBadge(false)
      manager.createNotificationChannel(channel)
      // Replace with setDescription for older APIs
    }

    const intent = main.getIntent()
    const pendingIntent = PendingIntent.getActivity(
      main, 0, intent,
      Build.VERSION.SDK_INT >= 23
        ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
        : PendingIntent.FLAG_UPDATE_CURRENT
    )

    const builder = new NotificationBuilder(main, 'clipboard_monitor')
    builder.setContentTitle('剪贴板')
    try {
      builder.setContentText('剪切板捕获中')
    } catch(_) {
      builder.setTicker('剪切板捕获中')
    }
    builder.setSmallIcon(main.getApplicationInfo().icon)
    builder.setOngoing(true)
    builder.setContentIntent(pendingIntent)
    builder.setPriority(NotificationManager.IMPORTANCE_LOW)

    manager.notify(_notificationId, builder.build())
  } catch (e) {
    logger.error('notification', 'Notification error:', e)
  }
}

export function cancel() {
  try {
    const Context = plus.android.importClass('android.content.Context')
    const main = plus.android.runtimeMainActivity()
    const manager = main.getSystemService(Context.NOTIFICATION_SERVICE)
    manager.cancel(_notificationId)
  } catch (_) {}
}

export function toggleNotification(enable) {
  if (enable) {
    show()
  } else {
    cancel()
  }
}
// #endif

// #ifndef APP-PLUS
export function show() {}
export function cancel() {}
export function toggleNotification(enable) {}
// #endif
