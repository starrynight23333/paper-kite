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
          v-for="item in enrichedResults"
          :key="item.id"
          :item="item"
          @item-tap="copyItem"
          @item-longpress="showItemMenu"
        />
        </template>
        <EmptyState v-else icon="icon-search" title="没有找到匹配记录" :desc="`未找到包含「${keyword}」的记录`" />
      </view>
    </view>

    <!-- 标签管理面板 -->
    <view class="action-sheet-mask" v-if="showTagPicker" @click="closeTagPicker(false)"></view>
    <view class="action-sheet" v-if="showTagPicker">
      <text class="sheet-title">管理标签</text>
      <view class="sheet-item tag-option" v-for="tag in tags" :key="tag.id" @click="toggleRecordTagLocal(tag.id)">
        <view class="icon" :class="sheetTagIds.includes(tag.id) ? 'icon-checkbox-on icon-accent' : 'icon-checkbox-off icon-hint'" style="font-size:18px;margin-right:10px"></view>
        <text class="sheet-item-text">{{ tag.name }}</text>
      </view>
      <view class="sheet-item" @click="createTagFromPicker">
        <text class="sheet-item-text" style="color:var(--accent,#007AFF)">+ 新建标签</text>
      </view>
      <view class="sheet-item sheet-cancel" @click="closeTagPicker(true)">
        <text class="sheet-item-text">完成</text>
      </view>
    </view>
  </view>
</template>

<script>
import { searchRecords, toggleFavorite, softDelete, batchGetRecordTags, getRecordTags, setRecordTags } from '@/utils/db.js'
import { highlightText, debounce } from '@/utils/utils.js'
import { copyToClipboard } from '@/utils/clipboard-utils.js'
import logger from '@/utils/logger.js'
import { STORAGE_KEY_SEARCH_HISTORY, SEARCH_HISTORY_MAX } from '@/utils/constants.js'
import tagPickerMixin from '@/mixins/tagPicker.js'
import SearchBar from '@/components/SearchBar.vue'
import ClipItem from '@/components/ClipItem.vue'
import EmptyState from '@/components/EmptyState.vue'

export default {
  components: { SearchBar, ClipItem, EmptyState },
  mixins: [tagPickerMixin],
  data() {
    return {
      keyword: '',
      results: [],
      historyList: [],
      sheetItem: {},
      _doSearchDebounced: null
    }
  },
  computed: {
    enrichedResults() {
      if (!this.keyword) return this.results
      return this.results.map(item => {
        const content = item.content || ''
        return {
          ...item,
          _rawContent: content,
          content: highlightText(content, this.keyword),
          preview: highlightText(content.slice(0, 100).replace(/\n/g, ' '), this.keyword)
        }
      })
    }
  },
  onLoad() {
    this.loadHistory()
    this.loadTags()
    this._doSearchDebounced = debounce(this._doSearchCore.bind(this), 300)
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
        this._doSearchDebounced(kw)
      } else {
        this.results = []
      }
    },
    async _doSearchCore(kw) {
      const term = (kw || this.keyword).trim()
      if (!term) {
        this.results = []
        return
      }
      // 防止过期回调覆盖当前已清空的搜索框
      if (term !== this.keyword.trim()) return
      this.saveHistory(term)
      try {
        this.results = await searchRecords(term)
        // 加载标签
        if (this.results.length > 0) {
          const ids = this.results.map(r => r.id)
          const tagMap = await batchGetRecordTags(ids)
          for (const r of this.results) {
            r._tags = tagMap[r.id] || []
          }
        }
      } catch (e) {
        logger.error('search', 'Search error:', e)
      }
    },
    doSearch(kw) {
      const term = (kw || this.keyword).trim()
      if (!term) { this.results = []; return }
      this._doSearchDebounced(term)
    },
    quickSearch(kw) {
      this.keyword = kw
      this._doSearchCore(kw)
    },
    enrichSearchItem(item) {
      const content = item.content || ''
      if (!this.keyword) {
        return { ...item, preview: item.preview || content.slice(0, 100), _rawContent: content }
      }
      return {
        ...item,
        _rawContent: content,
        content: highlightText(content, this.keyword),
        preview: highlightText(content.slice(0, 100).replace(/\n/g, ' '), this.keyword)
      }
    },
    async copyItem(item) {
      // 复制原始内容，避免高亮 HTML 标签污染剪贴板
      await copyToClipboard(item._rawContent || item.content)
      logger.info('search', 'Copied', { id: item.id })
    },
    showItemMenu(item) {
      uni.showActionSheet({
        itemList: ['复制', '编辑', '收藏', '管理标签', '删除'],
        success: async (res) => {
          try {
            if (res.tapIndex === 0) {
              await copyToClipboard(item._rawContent || item.content)
              logger.info('search', 'Copied', { id: item.id })
            } else if (res.tapIndex === 1) {
              uni.navigateTo({ url: `/pages/detail/detail?id=${item.id}&edit=1` })
            } else if (res.tapIndex === 2) {
              const newFav = item.is_favorite ? 0 : 1
              await toggleFavorite(item.id, newFav)
              // 原地更新，不重搜
              item.is_favorite = newFav
              for (const r of this.results) {
                if (r.id === item.id) { r.is_favorite = newFav; break }
              }
              logger.info('search', newFav ? 'Favorited' : 'Unfavorited', { id: item.id })
              uni.showToast({ title: newFav ? '已收藏' : '已取消收藏', icon: 'none' })
            } else if (res.tapIndex === 3) {
              this.openTagPicker(item)
            } else if (res.tapIndex === 4) {
              await softDelete(item.id)
              // 原地从结果移除
              this.results = this.results.filter(r => r.id !== item.id)
              logger.info('search', 'Deleted', { id: item.id })
              uni.showToast({ title: '已移至回收站', icon: 'none' })
            }
          } catch (e) {
            logger.error('search', 'Action error:', e)
            uni.showToast({ title: '操作失败', icon: 'none' })
          }
        }
      })
    },
    async closeTagPicker(save) {
      if (save) {
        const orig = (this._sheetTagIdsOriginal || []).sort().join(',')
        const curr = [...this.sheetTagIds].sort().join(',')
        if (orig !== curr) {
          try {
            await setRecordTags(this.sheetItem.id, this.sheetTagIds)
            // 只更新当前记录已渲染的标签
            const recordTags = await getRecordTags(this.sheetItem.id)
            for (const r of this.results) {
              if (r.id === this.sheetItem.id) { r._tags = recordTags; break }
            }
            logger.info('search', 'Tags updated', { id: this.sheetItem.id, count: this.sheetTagIds.length })
          } catch (e) {
            logger.error('search', 'Update tags error:', e)
            uni.showToast({ title: '操作失败', icon: 'none' })
          }
        }
      }
      this.showTagPicker = false
    },
    goBack() {
      uni.navigateBack()
    }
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
.action-sheet-mask { position: fixed; top: 0; left: 0; right: 0; bottom: 0; background: rgba(0,0,0,0.4); z-index: 200; }
.action-sheet {
  position: fixed; bottom: 0; left: 0; right: 0; background: var(--card-bg, #fff);
  border-radius: 16px 16px 0 0; padding: 4px 0 0; z-index: 201;
}
.sheet-title { font-size: 13px; color: var(--text-hint, #ccc); text-align: center; padding: 8px 0 12px; }
.sheet-item { padding: 14px 20px; text-align: center; }
.sheet-item + .sheet-item { border-top: 1px solid var(--divider-color, #f0f0f0); }
.sheet-item:active { background: var(--bg-primary, #f5f5f5); }
.sheet-item-text { font-size: 16px; color: var(--text-primary, #333); }
.sheet-cancel.sheet-item { margin-top: 0; padding: 16px 20px; border-top: 8px solid var(--bg-primary, #f5f5f5); }
.tag-option { display: flex; align-items: center; justify-content: flex-start; }
</style>
