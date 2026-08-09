<template>
  <view class="clip-item" :class="itemClasses" :style="expanded ? 'overflow:visible' : ''" @tap.stop="handleClick" @longpress="handleLongPress">
    <view class="clip-left" :style="expanded ? 'overflow:visible' : ''">
      <view class="clip-body" :style="expanded ? 'overflow:visible' : ''">
        <text class="clip-title" v-if="item.title">{{ item.title }}</text>
        <text class="clip-preview" :class="{ 'is-expanded': expanded }" v-if="!isHtml">{{ displayContent }}</text>
        <view class="clip-preview" :class="{ 'is-expanded': expanded }" v-else v-html="displayContent"></view>
        <view class="clip-meta">
          <text class="clip-time">{{ formatTime(item.created_at) }}</text>
          <view class="clip-expand-row" v-if="showExpandBtn" @click.stop="toggleExpand">
            <text class="clip-arrow">{{ expanded ? '▲' : '▼' }}</text>
            <text class="clip-expand-text">{{ expanded ? '收起' : '展开' }}</text>
            <text class="clip-char-count"> · {{ (item.content || '').length }}字</text>
          </view>
        </view>
      </view>
    </view>
    <view class="clip-right" v-if="showCheckbox">
      <view class="checkbox-wrap">
        <text class="checkbox" :class="{ checked: checked }">{{ checked ? '&#x2705;' : '&#x2B1C;' }}</text>
      </view>
    </view>
  </view>
</template>

<script>
import { formatTime } from '@/utils/utils.js'

export default {
  emits: ['item-tap', 'item-longpress', 'toggle-fav', 'toggle-check', 'expand-change'],
  props: {
    item: { type: Object, required: true },
    showCheckbox: { type: Boolean, default: false },
    checked: { type: Boolean, default: false }
  },
  data() {
    return { expanded: false, _lastTap: 0 }
  },
  computed: {
    itemClasses() {
      return {
        'is-pinned': this.item.is_pinned,
        'is-favorite': this.item.is_favorite
      }
    },
    displayContent() {
      if (this.expanded) return this.item.content || ''
      return this.item.preview || this.item.content || ''
    },
    isHtml() {
      const txt = this.expanded ? (this.item.content || '') : (this.item.preview || this.item.content || '')
      return txt.includes('<span class="highlight">')
    },
    showExpandBtn() {
      return true
    }
  },
  methods: {
    formatTime,
    toggleExpand() {
      this.expanded = !this.expanded
      this.$emit('expand-change', this.expanded)
    },
    handleClick() {
      if (this.showCheckbox) {
        this.$emit('toggle-check', this.item.id)
        return
      }
      const now = Date.now()
      if (now - this._lastTap < 300) {
        this.$emit('item-tap', this.item)
      }
      this._lastTap = now
    },
    handleLongPress() {
      if (!this.showCheckbox) {
        this.$emit('item-longpress', this.item)
      }
    }
  }
}
</script>

<style scoped>
.clip-item {
  display: flex; align-items: flex-start; padding: 14px 16px;
  background: var(--card-bg, #fff); margin: 0 12px 1px;
  border-radius: 4px; box-shadow: var(--shadow, 0 1px 3px rgba(0,0,0,0.06));
  transition: background 0.2s; border-left: 3px solid transparent;
}
.clip-item:active { opacity: 0.8; }
.clip-item.is-pinned { border-left-color: var(--pin-color, #007AFF); }
.clip-item.is-favorite { border-left-color: var(--star-color, #FF9500); }
.clip-item.is-pinned.is-favorite { border-left-color: var(--pin-color, #007AFF); }
.clip-left { flex: 1; display: flex; align-items: flex-start; overflow: hidden; min-width: 0; }
.clip-body { flex: 1; overflow: hidden; min-width: 0; }
.clip-title {
  font-size: 16px; font-weight: bold; color: var(--text-primary, #333);
  line-height: 1.4; display: block; margin-bottom: 4px;
}
.clip-preview {
  font-size: 15px; color: var(--text-primary, #333); line-height: 1.5;
  word-break: break-all; display: -webkit-box; -webkit-box-orient: vertical;
  -webkit-line-clamp: 2; overflow: hidden; max-height: 4.5em;
}
.clip-preview.is-expanded {
  display: block; -webkit-box-orient: unset; -webkit-line-clamp: unset;
  overflow: visible; max-height: none; white-space: pre-wrap;
}
.clip-meta { margin-top: 6px; }
.clip-time { font-size: 12px; color: var(--text-secondary, #999); }
.clip-expand-row { display: inline-flex; align-items: center; margin-top: 4px; padding: 2px 4px; border-radius: 4px; }
.clip-arrow { font-size: 10px; color: var(--accent, #007AFF); margin-right: 2px; }
.clip-expand-text { font-size: 12px; color: var(--accent, #007AFF); }
.clip-char-count { font-size: 12px; color: var(--text-secondary, #999); }
.clip-right { flex-shrink: 0; margin-left: 10px; display: flex; flex-direction: column; align-items: flex-end; }
.checkbox-wrap { padding-top: 2px; }
.checkbox { font-size: 20px; }
</style>
