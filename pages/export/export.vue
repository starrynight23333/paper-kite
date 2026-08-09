<template>
  <view class="page">
    <view class="section">
      <text class="section-title">导出数据</text>
      <view class="export-card">
        <text class="export-desc">将剪切板历史导出为文件，可用于备份或分享到电脑。</text>
        <view class="export-scope">
          <text class="scope-label">导出范围：</text>
          <view class="scope-radios">
            <text class="scope-radio" :class="{ active: exportScope === 'all' }" @click="exportScope = 'all'">全部</text>
            <text class="scope-radio" :class="{ active: exportScope === 'favorites' }" @click="exportScope = 'favorites'">仅收藏</text>
          </view>
        </view>
        <view class="export-btns">
          <view class="export-btn" @click="exportAsTxt">
            <view class="icon icon-file" style="font-size:28px;display:block;margin-bottom:6px;color:var(--accent,#007AFF)"></view>
            <text class="export-btn-title">导出 TXT</text>
            <text class="export-btn-desc">纯文本，人类可读</text>
          </view>
          <view class="export-btn" @click="exportAsJson">
            <view class="icon icon-download" style="font-size:28px;display:block;margin-bottom:6px;color:var(--accent,#007AFF)"></view>
            <text class="export-btn-title">导出 JSON</text>
            <text class="export-btn-desc">结构化数据，可导入恢复</text>
          </view>
        </view>
      </view>
    </view>

    <view class="section">
      <text class="section-title">导入数据</text>
      <view class="import-card">
        <text class="export-desc">从之前导出的 JSON 备份文件恢复数据，自动去重。</text>
        <view class="import-btn" @click="doImport">
          <text class="import-btn-text">选择 JSON 文件导入</text>
        </view>
      </view>
    </view>
  </view>
</template>

<script>
import { exportTxt, exportJson, openFilePicker, importJson } from '@/utils/export.js'
import logger from '@/utils/logger.js'


export default {
  data() {
    return {
      exportScope: 'all'
    }
  },
  methods: {
    async exportAsTxt() {
      uni.showLoading({ title: '生成中...' })
      try {
        await exportTxt(this.exportScope)
        logger.info('export', 'Exported TXT', { scope: this.exportScope })
      } catch (e) {
        logger.error('export', 'Export TXT error:', e)
        uni.showToast({ title: '导出失败', icon: 'none' })
        uni.hideLoading()
      }
    },
    async exportAsJson() {
      uni.showLoading({ title: '生成中...' })
      try {
        await exportJson(this.exportScope)
        logger.info('export', 'Exported JSON', { scope: this.exportScope })
      } catch (e) {
        logger.error('export', 'Export JSON error:', e)
        uni.showToast({ title: '导出失败', icon: 'none' })
        uni.hideLoading()
      }
    },
    async doImport() {
      try {
        const filePath = await openFilePicker()
        if (!filePath) return
        uni.showLoading({ title: '导入中...' })
        const count = await importJson(filePath)
        uni.hideLoading()
        if (count > 0) {
          getApp().globalData._indexDirty = true
          getApp().globalData._favDirty = true
          logger.info('export', 'Imported records', { count })
          uni.showModal({ title: '导入成功', content: `成功导入 ${count} 条记录`, showCancel: false, confirmText: '确定' })
        } else if (count === 0) {
          uni.showModal({ title: '导入结果', content: '文件中无新记录需要导入（已存在或为空）', showCancel: false, confirmText: '确定' })
        } else {
          uni.showModal({ title: '导入失败', content: '导入过程中发生错误，请检查文件格式', showCancel: false, confirmText: '确定' })
        }
      } catch (e) {
        logger.error('export', 'Import error:', e)
        uni.hideLoading()
        uni.showModal({ title: '导入失败', content: '读取文件或解析数据失败，请确认文件是有效的 JSON 备份', showCancel: false, confirmText: '确定' })
      }
    }
  }
}
</script>

<style scoped>
.page { min-height: 100vh; background: var(--bg-primary, #f5f5f5); padding-bottom: 20px; }
.section { margin-top: 16px; }
.section-title { font-size: 13px; color: var(--text-secondary, #999); padding: 0 16px 8px; display: block; }
.export-card, .import-card {
  background: var(--card-bg, #fff);
  margin: 0 12px;
  padding: 16px;
  border-radius: var(--radius-lg, 12px);
  box-shadow: var(--shadow);
}
.export-desc { font-size: 14px; color: var(--text-secondary, #999); line-height: 1.6; display: block; margin-bottom: 16px; }
.export-scope { display: flex; align-items: center; margin-bottom: 16px; }
.scope-label { font-size: 14px; color: var(--text-primary, #333); margin-right: 10px; }
.scope-radios { display: flex; gap: 8px; }
.scope-radio {
  font-size: 13px;
  color: var(--text-secondary, #999);
  padding: 4px 12px;
  border-radius: 14px;
  background: var(--bg-primary, #f5f5f5);
}
.scope-radio.active { background: var(--accent, #007AFF); color: #fff; }
.export-btns { display: flex; gap: 12px; }
.export-btn {
  flex: 1;
  padding: 16px 12px;
  background: var(--bg-primary, #f5f5f5);
  border-radius: var(--radius-md, 8px);
  text-align: center;
  border: 1px solid var(--border-color, #eee);
}
.export-btn:active { opacity: 0.7; }
.export-btn-title { font-size: 15px; color: var(--text-primary, #333); display: block; margin-bottom: 4px; }
.export-btn-desc { font-size: 11px; color: var(--text-hint, #ccc); display: block; }
.import-btn {
  text-align: center;
  padding: 14px;
  background: var(--accent, #007AFF);
  border-radius: var(--radius-md, 8px);
}
.import-btn:active { opacity: 0.8; }
.import-btn-text { font-size: 15px; color: #fff; font-weight: bold; }
</style>
