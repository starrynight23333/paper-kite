<template>
  <view class="clip-item" :class="[itemClasses, { 'tap-flash': _tapFlash }]" :style="expanded ? 'overflow:visible' : ''" @tap.stop="handleClick" @longpress="handleLongPress">
    <view class="clip-left" :style="expanded ? 'overflow:visible' : ''">
      <view class="clip-body" :style="expanded ? 'overflow:visible' : ''">
        <text class="clip-title" v-if="item.title">{{ item.title }}</text>
        <!-- 搜索高亮模式：保持 v-html 渲染 -->
        <view class="clip-preview" :class="{ 'is-expanded': expanded }" v-if="isHtml" v-html="displayContent"></view>
        <!-- 展开 + URL 存在：分段渲染，链接可点击 -->
        <text class="clip-preview is-expanded" v-else-if="expanded && hasLinks">
          <text
            v-for="(seg, i) in contentLinks"
            :key="i"
            :class="{ 'url-link': seg.type === 'url' }"
            @tap.stop="seg.type === 'url' ? openLink(seg.text) : null"
          >{{ seg.text }}</text>
        </text>
        <!-- 普通模式：纯文本 -->
        <text class="clip-preview" :class="{ 'is-expanded': expanded }" v-else>{{ displayContent }}</text>
        <view class="clip-meta">
          <text class="clip-time">{{ formatTime(item.created_at) }}</text>
          <text class="clip-tag pin-tag" v-if="item.is_pinned">置顶</text>
          <text class="clip-tag fav-tag" v-if="item.is_favorite">收藏</text>
          <text class="clip-tag label-tag" v-for="tag in (item._tags || [])" :key="tag.id">{{ tag.name }}</text>
          <view class="clip-expand-row" @click.stop="toggleExpand">
            <view class="icon" :class="expanded ? 'icon-chevron-up' : 'icon-chevron-down'" style="font-size:10px;color:var(--accent,#007AFF);margin-right:2px"></view>
            <text class="clip-expand-text">{{ expanded ? '收起' : '展开' }}</text>
            <text class="clip-char-count"> · {{ (item.content || '').length }}字</text>
          </view>
        </view>
      </view>
    </view>
    <view class="clip-right" v-if="showCheckbox">
      <view class="checkbox-wrap">
        <view class="icon" :class="checked ? 'icon-checkbox-on icon-accent' : 'icon-checkbox-off icon-hint'" style="font-size:22px"></view>
      </view>
    </view>
  </view>
</template>

<script>
import { formatTime, parseLinks, openURL } from '@/utils/utils.js'

export default {
  emits: ['item-tap', 'item-longpress', 'toggle-fav', 'toggle-check', 'expand-change'],
  props: {
    item: { type: Object, required: true },
    showCheckbox: { type: Boolean, default: false },
    checked: { type: Boolean, default: false }
  },
  data() {
    return { expanded: false, _lastTap: 0, _tapFlash: false }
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
    contentLinks() {
      return parseLinks(this.item.content || '')
    },
    hasLinks() {
      return this.contentLinks.some(s => s.type === 'url')
    },
    isHtml() {
      const txt = this.expanded ? (this.item.content || '') : (this.item.preview || this.item.content || '')
      return txt.includes('<span class="highlight">')
    }
  },
  methods: {
    formatTime,
    openLink(url) {
      openURL(url)
    },
    toggleExpand() {
      this.expanded = !this.expanded
      this.$emit('expand-change', this.expanded)
    },
    handleClick() {
      if (this.showCheckbox) {
        this.$emit('toggle-check', this.item.id)
        return
      }
      this._tapFlash = true
      setTimeout(() => { this._tapFlash = false }, 150)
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
.tap-flash { opacity: 0.6; transition: opacity 0.15s ease; }
.clip-item.is-pinned { border-left-color: var(--pin-color, #007AFF); }
.clip-item.is-favorite { border-left-color: var(--star-color, #FF9500); }
.clip-item.is-pinned.is-favorite {
  border-left: 3px solid transparent;
  border-image: linear-gradient(to bottom, var(--pin-color, #007AFF), var(--star-color, #FF9500)) 1;
}
.clip-tag { font-size: 10px; padding: 1px 6px; border-radius: 8px; margin-left: 6px; vertical-align: middle; }
.pin-tag { color: #fff; background: var(--pin-color, #007AFF); }
.fav-tag { color: #fff; background: var(--star-color, #FF9500); }
.label-tag { color: var(--text-secondary, #999); background: var(--bg-primary, #f5f5f5); border: 1px solid var(--border-color, #eee); }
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
.url-link {
  color: var(--accent, #007AFF);
  text-decoration: underline;
  word-break: break-all;
}
.clip-meta { margin-top: 6px; }
.clip-time { font-size: 12px; color: var(--text-secondary, #999); }
.clip-expand-row { display: inline-flex; align-items: center; margin-top: 4px; padding: 2px 4px; border-radius: 4px; }
.clip-expand-text { font-size: 12px; color: var(--accent, #007AFF); }
.clip-char-count { font-size: 12px; color: var(--text-secondary, #999); }
.clip-right { flex-shrink: 0; margin-left: 10px; display: flex; flex-direction: column; align-items: flex-end; }
.checkbox-wrap { padding-top: 2px; }
</style>
