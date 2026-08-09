<script>
import monitor from '@/utils/clipboard.js'
import { initDB, cleanExpiredDeleted, enforceLimit } from '@/utils/db.js'
import { autoCleanDays } from '@/utils/constants.js'
import logger from '@/utils/logger.js'

export default {
  globalData: {
    _indexDirty: false,
    _favDirty: false
  },
  async onLaunch() {
    try {
      logger.info('app', 'App launched')
      await initDB()
      logger.info('app', 'DB initialized')
      const days = uni.getStorageSync('autoCleanDays') || autoCleanDays
      await cleanExpiredDeleted(days)
      await enforceLimit()
    } catch (e) {
      logger.error('app', 'DB init failed', e)
    }
  },
  onShow() {
    monitor.resume()
    if (uni.getStorageSync('showNotification') === true) {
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
@import '@/static/icons.css';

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

switch { transform: scale(0.85); }
</style>
