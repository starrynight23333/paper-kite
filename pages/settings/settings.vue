<template>
  <view class="page">
    <!-- 监听设置 -->
    <view class="section">
      <text class="section-title">剪贴板监听</text>
      <view class="setting-row">
        <text class="setting-label">自动监听</text>
        <switch :checked="autoMonitor" @change="onAutoMonitorChange" color="#007AFF" />
      </view>
      <view class="setting-row" v-if="autoMonitor">
        <text class="setting-label">监听间隔</text>
        <picker :range="intervalOptions" :value="intervalIndex" @change="onIntervalChange">
          <text class="setting-value">{{ intervalOptions[intervalIndex] }}s</text>
        </picker>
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
        <text class="setting-arrow">&#x203A;</text>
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
        <text class="setting-label">说明</text>
        <text class="setting-value">纯文本剪切板管理工具</text>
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


export default {
  data() {
    return {
      autoMonitor: DEFAULT_MONITOR,
      intervalOptions: [1, 5, 10, 30, 60],
      intervalIndex: 0,
      limitOptions: ['100', '500', '1000', '无限制'],
      limitIndex: 1,

      cleanDayOptions: [7, 14, 30],
      cleanDayIndex: 2,
      showNotification: DEFAULT_NOTIFICATION
    }
  },
  onShow() {
    this.loadSettings()
  },
  methods: {
    loadSettings() {
      this.autoMonitor = uni.getStorageSync(STORAGE_KEY_MONITOR) ?? DEFAULT_MONITOR
      const interval = uni.getStorageSync(STORAGE_KEY_INTERVAL) || DEFAULT_INTERVAL
      this.intervalIndex = Math.max(0, [1000, 5000, 10000, 30000, 60000].indexOf(interval))
      const limit = uni.getStorageSync(STORAGE_KEY_LIMIT) || DEFAULT_LIMIT
      this.limitIndex = Math.max(0, [100, 500, 1000, 0].indexOf(limit))
      const clean = uni.getStorageSync(STORAGE_KEY_CLEAN_DAYS) || autoCleanDays
      this.cleanDayIndex = Math.max(0, this.cleanDayOptions.indexOf(clean))
      this.showNotification = uni.getStorageSync(STORAGE_KEY_NOTIFICATION) ?? DEFAULT_NOTIFICATION
    },
    onAutoMonitorChange(e) {
      const val = e.detail.value
      this.autoMonitor = val
      uni.setStorageSync(STORAGE_KEY_MONITOR, val)
      if (val) {
        monitor.resume()
      } else {
        monitor.stop()
      }
    },
    onIntervalChange(e) {
      const val = [1000, 5000, 10000, 30000, 60000][e.detail.value]
      this.intervalIndex = e.detail.value
      uni.setStorageSync(STORAGE_KEY_INTERVAL, val)
      monitor.restart()
    },
    onLimitChange(e) {
      const val = [100, 500, 1000, 0][e.detail.value]
      this.limitIndex = e.detail.value
      uni.setStorageSync(STORAGE_KEY_LIMIT, val)
    },

    onCleanDayChange(e) {
      const val = this.cleanDayOptions[e.detail.value]
      this.cleanDayIndex = e.detail.value
      uni.setStorageSync(STORAGE_KEY_CLEAN_DAYS, val)
    },
    onNotificationChange(e) {
      const val = e.detail.value
      this.showNotification = val
      uni.setStorageSync(STORAGE_KEY_NOTIFICATION, val)
      toggleNotification(val)
    },
    goExport() {
      uni.navigateTo({ url: '/pages/export/export' })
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
.setting-value.danger { color: var(--danger, #FF3B30); }
.setting-arrow { font-size: 22px; color: var(--text-hint, #ccc); margin-left: 6px; }
</style>
