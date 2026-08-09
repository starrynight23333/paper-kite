<template>
  <view class="page">
    <SearchBar
      :value="keyword"
      :showCancel="true"
      @input="onKeywordInput"
      @search="doSearch"
      @cancel="goBack"
    />

    <!-- 搜索历史 -->
    <view class="search-history" v-if="!keyword && historyList.length > 0">
      <view class="history-header">
        <text class="history-title">搜索历史</text>
        <view class="history-clear" @tap="clearHistory"><text>清除</text></view>
      </view>
      <view class="history-tags">
        <text
          v-for="(h, idx) in historyList"
          :key="idx"
          class="history-tag"
          @click="quickSearch(h)"
        >{{ h }}</text>
      </view>
    </view>

    <!-- 搜索结果 -->
    <view class="list-wrap" v-if="keyword">
      <view class="list-scroll">
        <template v-if="results.length > 0">
        <ClipItem
          v-for="item in results"
          :key="item.id"
          :item="{ ...item, preview: highlightedText(item) }"
          @item-tap="copyItem"
          @expand-change="onExpandChange"
        />
        </template>
        <EmptyState v-else icon="&#x1F50D;" title="没有找到匹配记录" :desc="`未找到包含「${keyword}」的记录`" />
      </view>
    </view>
  </view>
</template>

<script>
import { searchRecords } from '@/utils/db.js'
import { highlightText } from '@/utils/utils.js'
import { STORAGE_KEY_SEARCH_HISTORY, SEARCH_HISTORY_MAX } from '@/utils/constants.js'
import monitor from '@/utils/clipboard.js'
import SearchBar from '@/components/SearchBar.vue'
import ClipItem from '@/components/ClipItem.vue'
import EmptyState from '@/components/EmptyState.vue'

export default {
  components: { SearchBar, ClipItem, EmptyState },
  data() {
    return {
      keyword: '',
      results: [],
      historyList: []
    }
  },
  onLoad() {
    this.loadHistory()
  },
  methods: {
    loadHistory() {
      try {
        this.historyList = uni.getStorageSync(STORAGE_KEY_SEARCH_HISTORY) || []
      } catch (_) {
        this.historyList = []
      }
    },
    clearHistory() {
      this.historyList = []
      uni.removeStorageSync(STORAGE_KEY_SEARCH_HISTORY)
    },
    saveHistory(kw) {
      if (!kw.trim()) return
      let list = this.historyList.filter(h => h !== kw)
      list.unshift(kw)
      if (list.length > SEARCH_HISTORY_MAX) list = list.slice(0, SEARCH_HISTORY_MAX)
      this.historyList = list
      uni.setStorageSync(STORAGE_KEY_SEARCH_HISTORY, list)
    },
    onKeywordInput(kw) {
      this.keyword = kw
      if (kw.trim()) {
        this.doSearch(kw)
      } else {
        this.results = []
      }
    },
    async doSearch(kw) {
      const term = (kw || this.keyword).trim()
      if (!term) {
        this.results = []
        return
      }
      this.saveHistory(term)
      try {
        this.results = await searchRecords(term)
      } catch (e) {
        console.error('Search error:', e)
      }
    },
    quickSearch(kw) {
      this.keyword = kw
      this.doSearch(kw)
    },
    highlightedText(item) {
      if (!this.keyword) return item.preview || item.content.slice(0, 100)
      return highlightText(item.content, this.keyword)
    },
    async copyItem(item) {
      try {
        monitor.markSelfCopy()
        await uni.setClipboardData({ data: item.content })
        uni.showToast({ title: '已复制', icon: 'success', duration: 1500 })
      } catch (e) {
        uni.showToast({ title: '复制失败', icon: 'none', duration: 1500 })
      }
    },
    goBack() {
      uni.navigateBack()
    },
    onExpandChange() {},
  }
}
</script>

<style scoped>
.page { display: flex; flex-direction: column; height: 100vh; background: var(--bg-primary, #f5f5f5); }
.search-history { padding: 16px; }
.history-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.history-title { font-size: 15px; color: var(--text-primary, #333); }
.history-clear { font-size: 13px; color: var(--text-secondary, #999); }
.history-tags { display: flex; flex-wrap: wrap; gap: 8px; }
.history-tag {
  font-size: 13px;
  color: var(--text-secondary, #999);
  background: var(--card-bg, #fff);
  padding: 6px 14px;
  border-radius: 14px;
  border: 1px solid var(--border-color, #eee);
}
.history-tag:active { opacity: 0.6; }
.list-scroll { height: 100%; overflow-y: auto; -webkit-overflow-scrolling: touch; }
.list-wrap { flex: 1; overflow: hidden; }
</style>
