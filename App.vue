<script>
import monitor from '@/utils/clipboard.js'
import { initDB, cleanExpiredDeleted, enforceLimit } from '@/utils/db.js'
import { autoCleanDays } from '@/utils/constants.js'

export default {
  async onLaunch() {
    try {
      await initDB()
      const days = uni.getStorageSync('autoCleanDays') || autoCleanDays
      await cleanExpiredDeleted(days)
      await enforceLimit()
    } catch (e) {
      console.error('DB init failed:', e)
    }
  },
  onShow() {
    monitor.resume()
    if (uni.getStorageSync('showNotification') !== false) {
      import('@/utils/notification.js').then(notif => {
        notif.show()
      }).catch(() => {})
    }
  },
  onHide() {
  }
}
</script>

<style lang="scss">
@import '@/uni.scss';

page {
  background-color: #F5F5F5;
  color: #333333;
  font-size: 14px;
  font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
}

::-webkit-scrollbar { display: none; width: 0; height: 0; }

.fade-enter-active, .fade-leave-active { transition: opacity 0.2s ease; }
.fade-enter-from, .fade-leave-to { opacity: 0; }

.highlight {
  color: var(--accent, #007AFF) !important;
  font-weight: bold;
  background: var(--accent-light, #E8F4FD);
  border-radius: 2px;
  padding: 0 2px;
}

.text-center { text-align: center; }
.mt-8 { margin-top: 8px; }
.mt-16 { margin-top: 16px; }
.mb-8 { margin-bottom: 8px; }
.p-16 { padding: 16px; }
switch { transform: scale(0.85); }
</style>
