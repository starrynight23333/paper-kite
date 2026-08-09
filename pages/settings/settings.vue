<template>
  <view class="page">
    <!-- 捕获设置 -->
    <view class="section">
      <text class="section-title">剪贴板捕获</text>
      <view class="setting-row">
        <text class="setting-label">自动捕获</text>
        <switch :checked="autoMonitor" @change="onAutoMonitorChange" color="#007AFF" />
      </view>
      <view class="setting-row" v-if="autoMonitor">
        <text class="setting-label">捕获间隔</text>
        <picker :range="intervalOptions" :value="intervalIndex" @change="onIntervalChange">
          <text class="setting-value">{{ intervalOptions[intervalIndex] }}</text>
        </picker>
      </view>
      <view class="setting-row">
        <text class="setting-label">捕获状态</text>
        <text class="setting-value">{{ statusText }}</text>
      </view>
    </view>

    <!-- 通知设置 -->
    <view class="section">
      <text class="section-title">通知</text>
      <view class="setting-row">
        <text class="setting-label">通知栏常驻</text>
        <switch :checked="showNotification" @change="onNotificationChange" color="#007AFF" />
      </view>
    </view>

    <!-- 存储设置 -->
    <view class="section">
      <text class="section-title">存储管理</text>
      <view class="setting-row">
        <text class="setting-label">历史记录上限</text>
        <picker :range="limitOptions" :value="limitIndex" @change="onLimitChange">
          <text class="setting-value">{{ limitOptions[limitIndex] }}</text>
        </picker>
      </view>
      <view class="setting-row">
        <text class="setting-label">回收站自动清理</text>
        <picker :range="cleanDayOptions" :value="cleanDayIndex" @change="onCleanDayChange">
          <text class="setting-value">{{ cleanDayOptions[cleanDayIndex] }}天</text>
        </picker>
      </view>
    </view>

    <!-- 数据管理 -->
    <view class="section">
      <text class="section-title">数据管理</text>
      <view class="setting-row" @click="goExport">
        <text class="setting-label">备份数据</text>
        <view class="icon icon-chevron-right icon-hint" style="font-size:16px;margin-left:6px"></view>
      </view>
      <view class="setting-row" @click="exportLogs">
        <text class="setting-label">导出日志</text>
        <text class="setting-value-small">排查问题</text>
        <view class="icon icon-chevron-right icon-hint" style="font-size:16px;margin-left:6px"></view>
      </view>
    </view>

    <!-- 关于 -->
    <view class="section">
      <text class="section-title">关于</text>
      <view class="setting-row">
        <text class="setting-label">版本</text>
        <text class="setting-value">1.0.0</text>
      </view>
      <view class="setting-row">
        <text class="setting-label">开发者</text>
        <text class="setting-value">星夜晚鸿</text>
      </view>
      <view class="setting-row" @click="openLink('https://space.bilibili.com/390167273')">
        <text class="setting-label">哔哩哔哩</text>
        <view style="display:flex;align-items:center;gap:4px">
          <text class="setting-value" style="color:var(--accent,#007AFF)">@星夜晚鸿</text>
          <view class="icon icon-chevron-right icon-hint" style="font-size:14px"></view>
        </view>
      </view>
      <view class="setting-row" @click="openLink('https://github.com/starrynight23333/paper-kite')">
        <text class="setting-label">GitHub</text>
        <text class="setting-value" style="color:var(--accent,#007AFF)">starrynight23333/paper-kite</text>
        <view class="icon icon-chevron-right icon-hint" style="font-size:14px;margin-left:4px"></view>
      </view>
    </view>
  </view>
</template>

<script>
import {
  STORAGE_KEY_MONITOR, STORAGE_KEY_INTERVAL, STORAGE_KEY_LIMIT,
  STORAGE_KEY_NOTIFICATION, STORAGE_KEY_CLEAN_DAYS,
  DEFAULT_MONITOR, DEFAULT_INTERVAL, DEFAULT_LIMIT,
  DEFAULT_NOTIFICATION, autoCleanDays
} from '@/utils/constants.js'
import monitor from '@/utils/clipboard.js'
import { toggleNotification } from '@/utils/notification.js'
import { enforceLimit } from '@/utils/db.js'
import logger from '@/utils/logger.js'


export default {
  data() {
    return {
      autoMonitor: DEFAULT_MONITOR,
      intervalOptions: ['5秒', '10秒', '30秒', '1分钟', '2分钟', '5分钟'],
      intervalValues: [5000, 10000, 30000, 60000, 120000, 300000],
      intervalIndex: 0,
      limitOptions: ['100', '500', '1000', '无限制'],
      limitIndex: 1,

      cleanDayOptions: [7, 14, 30],
      cleanDayIndex: 2,
      showNotification: DEFAULT_NOTIFICATION,
      now: Date.now()
    }
  },
  computed: {
    statusText() {
      this.now // 触发响应式更新
      const s = monitor.getStatus()
      if (!s.enabled) return '已关闭'
      if (!s.hasCallback) return '等待页面就绪...'
      if (!s.running) return '已暂停'
      const ago = Math.floor((Date.now() - s.lastCheckTime) / 1000)
      if (s.lastCheckTime === 0) return '启动中...'
      const agoStr = ago < 5 ? '刚刚' : ago < 60 ? `${ago}秒前` : `${Math.floor(ago / 60)}分钟前`
      return `运行中 · 上次检查 ${agoStr} · 间隔 ${s.interval / 1000}s`
    }
  },
  onShow() {
    this.loadSettings()
    this._statusTimer = setInterval(() => { this.now = Date.now() }, 2000)
  },
  onHide() {
    if (this._statusTimer) { clearInterval(this._statusTimer); this._statusTimer = null }
  },
  onUnload() {
    if (this._statusTimer) { clearInterval(this._statusTimer); this._statusTimer = null }
  },
  methods: {
    loadSettings() {
      this.autoMonitor = uni.getStorageSync(STORAGE_KEY_MONITOR) ?? DEFAULT_MONITOR
      const interval = uni.getStorageSync(STORAGE_KEY_INTERVAL) ?? DEFAULT_INTERVAL
      this.intervalIndex = Math.max(0, this.intervalValues.indexOf(interval))
      const limit = uni.getStorageSync(STORAGE_KEY_LIMIT) ?? DEFAULT_LIMIT
      this.limitIndex = Math.max(0, [100, 500, 1000, 0].indexOf(limit))
      const clean = uni.getStorageSync(STORAGE_KEY_CLEAN_DAYS) ?? autoCleanDays
      this.cleanDayIndex = Math.max(0, this.cleanDayOptions.indexOf(clean))
      this.showNotification = uni.getStorageSync(STORAGE_KEY_NOTIFICATION) ?? DEFAULT_NOTIFICATION
    },
    onAutoMonitorChange(e) {
      const val = e.detail.value
      this.autoMonitor = val
      uni.setStorageSync(STORAGE_KEY_MONITOR, val)
      logger.info('settings', val ? 'Capture enabled' : 'Capture disabled')
      if (val) {
        monitor.resume()
      } else {
        monitor.pause()
      }
    },
    onIntervalChange(e) {
      const val = this.intervalValues[e.detail.value]
      this.intervalIndex = e.detail.value
      uni.setStorageSync(STORAGE_KEY_INTERVAL, val)
      logger.info('settings', 'Interval changed', { seconds: val / 1000 })
      monitor.restart()
    },
    onLimitChange(e) {
      const val = [100, 500, 1000, 0][e.detail.value]
      this.limitIndex = e.detail.value
      uni.setStorageSync(STORAGE_KEY_LIMIT, val)
      logger.info('settings', 'Record limit changed', { limit: val })
      enforceLimit().catch(() => {})
    },
    onCleanDayChange(e) {
      const val = this.cleanDayOptions[e.detail.value]
      this.cleanDayIndex = e.detail.value
      uni.setStorageSync(STORAGE_KEY_CLEAN_DAYS, val)
      logger.info('settings', 'Clean days changed', { days: val })
    },
    onNotificationChange(e) {
      const val = e.detail.value
      this.showNotification = val
      uni.setStorageSync(STORAGE_KEY_NOTIFICATION, val)
      logger.info('settings', val ? 'Notification enabled' : 'Notification disabled')
      toggleNotification(val)
    },
    goExport() {
      uni.navigateTo({ url: '/pages/export/export' })
    },
    openLink(url) {
      // #ifdef APP-PLUS
      plus.runtime.openURL(url)
      // #endif
    },
    exportLogs() {
      const text = logger.dumpAll()
      if (!text) {
        uni.showToast({ title: '暂无日志', icon: 'none' })
        return
      }
      logger.info('settings', 'Logs exported')
      // #ifdef APP-PLUS
      plus.share.sendWithSystem({ type: 'text', content: text }, () => {}, () => {})
      // #endif
      // #ifndef APP-PLUS
      uni.setClipboardData({ data: text })
      uni.showToast({ title: '日志已复制到剪贴板', icon: 'none' })
      // #endif
    }
  }
}
</script>

<style scoped>
.page { min-height: 100vh; background: var(--bg-primary, #f5f5f5); padding-bottom: 20px; }
.section { margin-top: 16px; }
.section-title { font-size: 13px; color: var(--text-secondary, #999); padding: 0 16px 8px; display: block; }
.setting-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 14px 16px;
  background: var(--card-bg, #fff);
  border-bottom: 1px solid var(--divider-color, #f0f0f0);
}
.setting-row:active { background: var(--bg-primary, #f5f5f5); }
.setting-label { font-size: 15px; color: var(--text-primary, #333); }
.setting-value { font-size: 14px; color: var(--text-secondary, #999); }
.setting-value-small { font-size: 12px; color: var(--text-hint, #ccc); margin-left: auto; margin-right: 4px; }
</style>
