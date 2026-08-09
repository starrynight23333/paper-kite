<template>
  <view class="page">
    <!-- 搜索入口 -->
    <view class="top-bar">
      <view class="trash-entry" @click="goRecycle">
        <view class="icon icon-trash" style="font-size:15px"></view>
        <text class="trash-count" v-if="trashCount > 0">{{ trashCount }}</text>
      </view>
      <view class="search-entry" @click="goSearch">
        <view class="icon icon-search icon-hint" style="font-size:15px;margin-right:8px"></view>
        <text class="search-entry-text">搜索剪贴板</text>
      </view>
      <view class="star-entry" @click="goFavorites">
        <view class="icon icon-star icon-accent" style="font-size:15px"></view>
      </view>
    </view>

    <!-- 标签筛选 Tab -->
    <view class="filter-bar">
      <scroll-view scroll-x class="filter-scroll" :show-scrollbar="false">
        <view class="filter-tabs">
          <text class="filter-tab" :class="{ active: activeTag === 0 }" @click="switchTag(0)">全部</text>
          <text
            class="filter-tab"
            v-for="tag in tags"
            :key="tag.id"
            :class="{ active: activeTag === tag.id }"
            @click="switchTag(tag.id)"
            @longpress="tagActionSheet(tag)"
          >{{ tag.name }}</text>
        </view>
      </scroll-view>
      <view class="filter-actions">
        <view class="filter-btn" @click="showCreateSheet">
          <view class="icon icon-new" style="font-size:18px;color:var(--text-secondary,#666)"></view>
        </view>
        <view class="filter-btn" v-if="records.length > 0" @click="toggleEditMode">
          <text v-if="editMode" style="font-size:14px;color:var(--accent,#007AFF)">完成</text>
          <view v-else class="icon icon-more" style="font-size:18px;color:var(--text-secondary,#666)"></view>
        </view>
        <view class="filter-btn" v-if="records.length > 0" @click="showSortPicker">
          <text style="font-size:12px;color:var(--accent,#007AFF)">{{ sortLabel }}</text>
        </view>
      </view>
    </view>

    <!-- 列表 -->
    <view class="list-wrap">
      <scroll-view class="list-scroll" scroll-y @scrolltolower="loadMore" :lower-threshold="150">
        <template v-if="groupedList.length > 0">
        <view v-for="group in groupedList" :key="group.label" class="date-group">
          <view class="date-header">{{ group.label }}</view>
          <ClipItem
            v-for="item in group.items"
            :key="item.id"
            :item="item"
            :showCheckbox="editMode"
            :checked="selectedIds.includes(item.id)"
            @item-tap="copyItem"
            @item-longpress="showActionSheet"
            @toggle-check="onToggleCheck"
          />
        </view>
        <view class="load-status">
          <text class="load-status-text" v-if="loadingMore && records.length > 0">加载中 ({{ records.length }} 条)...</text>
          <text class="load-status-text" v-else-if="loadingMore">加载中...</text>
          <text class="load-status-text" v-else-if="!hasMore && records.length > 0">— 已加载全部 ({{ records.length }} 条) —</text>
        </view>
        </template>
        <EmptyState v-else-if="activeTag === 0" icon="icon-clipboard" title="暂无剪切板记录" :desc="autoMonitor ? '复制文本后，打开 App 即可自动记录' : '开启自动捕获后，复制内容将自动保存'" />
        <EmptyState v-else icon="icon-tag" title="该标签下暂无记录" desc="尝试给记录添加此标签，或切换到其他标签" />
      </scroll-view>
    </view>

    <!-- 批量操作工具栏 -->
    <BatchToolbar
      :visible="editMode && selectedIds.length > 0"
      :selectedCount="selectedIds.length"
      :totalCount="records.length"
      :isAllSelected="selectedIds.length === records.length"
      :showCopy="true"
      :showJoin="true"
      :showMerge="selectedIds.length >= 2"
      @toggle-all="toggleSelectAll"
      @batch-delete="batchDelete"
      @batch-fav="batchFav"
      @batch-pin="batchPin"
      @batch-copy="batchCopy"
      @batch-join="batchJoin"
      @batch-merge="batchMerge"
      @cancel="exitEditMode"
    />

    <!-- 长按菜单 -->
    <view class="action-sheet-mask" v-if="showSheet" @click="showSheet = false"></view>
    <view class="action-sheet" v-if="showSheet" @click.stop>
      <view class="sheet-item" @click="sheetEdit">
        <view class="icon icon-edit" style="font-size:16px;margin-right:8px"></view><text>编辑</text>
      </view>
      <view class="sheet-item" @click="sheetCopy">
        <view class="icon icon-copy" style="font-size:16px;margin-right:8px"></view><text>复制</text>
      </view>
      <view class="sheet-item" @click="sheetPin">
        <view class="icon icon-pin" style="font-size:16px;margin-right:8px"></view><text>{{ sheetItem.is_pinned ? '取消置顶' : '置顶' }}</text>
      </view>
      <view class="sheet-item" @click="sheetFav">
        <view class="icon icon-star" style="font-size:16px;margin-right:8px"></view><text>{{ sheetItem.is_favorite ? '取消收藏' : '收藏' }}</text>
      </view>
      <view class="sheet-item" @click="sheetTags">
        <view class="icon icon-tag" style="font-size:16px;margin-right:8px"></view><text>管理标签</text>
      </view>
      <view class="sheet-item" @click="sheetSoftDelete">
        <view class="icon icon-trash" style="font-size:16px;margin-right:8px"></view><text>移至回收站</text>
      </view>
      <view class="sheet-item danger" @click="sheetHardDelete">
        <view class="icon icon-delete icon-warn" style="font-size:16px;margin-right:8px"></view><text>彻底删除</text>
      </view>
      <view class="sheet-item sheet-cancel" @click="showSheet = false">
        <text class="sheet-item-text">取消</text>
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

    <!-- 新建菜单 -->
    <view class="action-sheet-mask" v-if="showCreate" @click="showCreate = false"></view>
    <view class="action-sheet" v-if="showCreate">
      <text class="sheet-title">新建</text>
      <view class="sheet-item" @click="createText">
        <view class="icon icon-file" style="font-size:16px;margin-right:8px"></view><text>新建文本</text>
      </view>
      <view class="sheet-item" @click="createTag">
        <view class="icon icon-tag" style="font-size:16px;margin-right:8px"></view><text>新建标签</text>
      </view>
      <view class="sheet-item sheet-cancel" @click="showCreate = false">
        <text class="sheet-item-text">取消</text>
      </view>
    </view>
  </view>
</template>

<script>
import { STORAGE_KEY_MONITOR, DEFAULT_MONITOR } from '@/utils/constants.js'
import { getActiveRecordsPageWithTags, getAllRecords, getRecordsByTag, deleteTag, renameTag, getRecordTags, setRecordTags, batchGetRecordTags, insertRecord, findByContent, bumpRecordTime, addTagToRecord, togglePin, toggleFavorite, softDelete, hardDelete, batchSoftDelete, batchToggleFavorite, batchTogglePin, getTrashCount } from '@/utils/db.js'
import monitor from '@/utils/clipboard.js'
import { copyToClipboard } from '@/utils/clipboard-utils.js'
import { groupByDate, confirmAsync } from '@/utils/utils.js'
import logger from '@/utils/logger.js'
import editModeMixin from '@/mixins/editMode.js'
import tagPickerMixin from '@/mixins/tagPicker.js'
import ClipItem from '@/components/ClipItem.vue'
import EmptyState from '@/components/EmptyState.vue'
import BatchToolbar from '@/components/BatchToolbar.vue'

export default {
  components: { ClipItem, EmptyState, BatchToolbar },
  mixins: [editModeMixin, tagPickerMixin],
  data() {
    return {
      activeTag: 0,
      trashCount: 0,
      records: [],
      groupedList: [],
      sortField: 'created_at',
      sortOrder: 'desc',
      page: 0,
      pageSize: 30,
      hasMore: true,
      loadingMore: false,
      showSheet: false,
      sheetItem: {},
      showCreate: false,
      _allCache: null,
      _cacheValid: false,
      autoMonitor: DEFAULT_MONITOR
    }
  },
  computed: {
    sortLabel() {
      const map = {
        'created_at_desc': '时间↓',
        'created_at_asc': '时间↑',
        'length_desc': '长度↓',
        'length_asc': '长度↑'
      }
      return map[`${this.sortField}_${this.sortOrder}`] || '时间↓'
    }
  },
  onLoad() {
    monitor.start(content => {
      this.onNewClipboardContent(content)
    })
  },
  onShow() {
    this.autoMonitor = uni.getStorageSync(STORAGE_KEY_MONITOR) ?? DEFAULT_MONITOR
    // 恢复排序设置
    const savedField = uni.getStorageSync('sortField')
    const savedOrder = uni.getStorageSync('sortOrder')
    if (savedField) this.sortField = savedField
    if (savedOrder) this.sortOrder = savedOrder
    this.loadTags()
    // 仅缓存脏了或首次加载时才重载，避免从详情页返回时跳顶
    const detailDirty = getApp().globalData._indexDirty
    if (detailDirty) { getApp().globalData._indexDirty = false; this._cacheValid = false }
    if (!this._cacheValid || this.records.length === 0) {
      this.loadData()
    }
    this.loadTrashCount()
    monitor.resume()
  },
    switchTag(tagId) {
      this.activeTag = tagId
      this.page = 0
      this.records = []
      this.hasMore = true
      this.loadingMore = false
      this.loadData()
    },
    tagActionSheet(tag) {
      uni.showActionSheet({
        itemList: ['重命名', '删除'],
        itemColor: { 1: '#FF3B30' },
        success: async (res) => {
          if (res.tapIndex === 0) {
            this.renameTagAction(tag)
          } else if (res.tapIndex === 1) {
            uni.showModal({
              title: '删除标签',
              content: `确定删除标签「${tag.name}」吗？所有记录上的该标签将被移除。`,
              confirmColor: '#FF3B30',
              success: async (res2) => {
                if (res2.confirm) {
                  try {
                    await deleteTag(tag.id)
                    this.loadTags()
                    if (this.activeTag === tag.id) {
                      // 当前正在查看该标签 → 切回全部
                      this.switchTag(0)
                    } else {
                      // 原地清理已渲染记录上的该标签
                      for (const r of this.records) {
                        r._tags = (r._tags || []).filter(t => t.id !== tag.id)
                      }
                    }
                    logger.info('index', 'Tag deleted', { name: tag.name })
                    uni.showToast({ title: '标签已删除', icon: 'none' })
                  } catch (e) {
                    logger.error('index', 'Delete tag error:', e)
                    uni.showToast({ title: '删除失败', icon: 'none' })
                  }
                }
              }
            })
          }
        }
      })
    },
    renameTagAction(tag) {
      uni.showModal({
        title: '重命名标签',
        editable: true,
        placeholderText: '输入新名称',
        content: tag.name,
        success: async (res) => {
          if (res.confirm && res.content && res.content.trim() && res.content.trim() !== tag.name) {
            try {
              await renameTag(tag.id, res.content.trim())
              this.loadTags()
              // 同步更新已渲染记录上的标签名
              for (const r of this.records) {
                const t = (r._tags || []).find(x => x.id === tag.id)
                if (t) t.name = res.content.trim()
              }
              logger.info('index', 'Tag renamed', { id: tag.id, from: tag.name, to: res.content.trim() })
            } catch (e) {
              logger.error('index', 'Rename tag error:', e)
              uni.showToast({ title: '重命名失败', icon: 'none' })
            }
          }
        }
      })
    },
    async onNewClipboardContent({ content }) {
      try {
        const exist = await findByContent(content)
        if (exist) {
          await bumpRecordTime(exist.id)
          this._cacheValid = false
          logger.info('index', 'Clipboard: duplicate bumped', { len: content.length })
          // 仅在首页+全部标签刷新，避免翻页/筛选时跳顶
          if (this.page <= 1 && this.activeTag === 0) {
            this.loadData()
          }
        } else {
          await insertRecord(content, { categoryId: 0 })
          this._cacheValid = false
          logger.info('index', 'Clipboard: new content saved', { len: content.length })
          // 仅在首页 + 全部标签时刷新，避免打断浏览
          if (this.page <= 1 && this.activeTag === 0) {
            this.loadData()
          }
        }
      } catch (e) {
        logger.error('index', 'Save clipboard error:', e)
      }
    },
    async loadData() {
      if (this.loadingMore) return
      try {
        this.loadingMore = true

        // 长度排序 / 升序：使用缓存避免每次切标签都全量查询
        if (this.sortField === 'length' || this.sortOrder === 'asc') {
          if (!this._cacheValid || !this._allCache) {
            this._allCache = await getAllRecords()
            this._cacheValid = true
          }
          let records = this._allCache
          // 标签筛选
          if (this.activeTag > 0) {
            const allTagIds = await this._getAllRecordIdsForTag(this.activeTag)
            records = records.filter(r => allTagIds.has(r.id))
          }
          if (this.sortField === 'length') {
            records.sort((a, b) => {
              const diff = (a.content || '').length - (b.content || '').length
              return this.sortOrder === 'desc' ? -diff : diff
            })
          } else {
            records.sort((a, b) => new Date(a.created_at) - new Date(b.created_at))
          }
          this.records = records
          this.hasMore = false
          await this.loadRecordTags()
          this.groupedList = groupByDate(this.records)
          this.loadingMore = false
          return
        }

        // 降序：分页加载首页
        const rows = await getActiveRecordsPageWithTags(this.pageSize, 0, this.activeTag)
        this.records = rows
        this.page = 1
        this.hasMore = rows.length >= this.pageSize
        await this.loadRecordTags()
        this.groupedList = groupByDate(this.records)
        this.loadingMore = false
      } catch (e) {
        logger.error('index', 'Load data error:', e)
        this.loadingMore = false
      }
    },
    async loadMore() {
      if (!this.hasMore || this.loadingMore || this.sortField === 'length') return
      try {
        this.loadingMore = true
        const offset = this.page * this.pageSize
        const rows = await getActiveRecordsPageWithTags(this.pageSize, offset, this.activeTag)

        if (rows.length > 0) {
          // 只拉取新加载记录的标签
          const newIds = rows.map(r => r.id)
          const newTagMap = await batchGetRecordTags(newIds)
          for (const r of rows) {
            r._tags = newTagMap[r.id] || []
          }
          this.records = this.records.concat(rows)
          this.page++
          this.groupedList = groupByDate(this.records)
        }
        this.hasMore = rows.length >= this.pageSize
        this.loadingMore = false
      } catch (e) {
        logger.error('index', 'Load more error:', e)
        this.loadingMore = false
      }
    },
    async loadRecordTags() {
      if (this.records.length === 0) return
      const ids = this.records.map(r => r.id)
      const tagMap = await batchGetRecordTags(ids)
      for (const r of this.records) {
        r._tags = tagMap[r.id] || []
      }
    },
    async _getAllRecordIdsForTag(tagId) {
      const rows = await getRecordsByTag(tagId, 0, 0)
      return new Set(rows.map(r => r.id))
    },
    async copyItem(item) {
      if (this.editMode) return
      await copyToClipboard(item.content)
      logger.info('index', 'Copied', { id: item.id })
    },
    showCreateSheet() {
      this.showCreate = true
    },
    createText() {
      this.showCreate = false
      uni.navigateTo({ url: '/pages/detail/detail?mode=new' })
    },
    showActionSheet(item) {
      this.sheetItem = item
      this.showSheet = true
    },
    async sheetCopy() {
      this.showSheet = false
      await this.copyItem(this.sheetItem)
    },
    async sheetPin() {
      this.showSheet = false
      try {
        const newVal = !this.sheetItem.is_pinned
        await togglePin(this.sheetItem.id, newVal)
        // 原地更新状态，不重载整个列表
        this.sheetItem.is_pinned = newVal ? 1 : 0
        for (const r of this.records) {
          if (r.id === this.sheetItem.id) { r.is_pinned = newVal ? 1 : 0; break }
        }
        this._cacheValid = false
        this.groupedList = groupByDate(this.records)
        logger.info('index', newVal ? 'Pinned' : 'Unpinned', { id: this.sheetItem.id })
        uni.showToast({ title: newVal ? '已置顶' : '已取消置顶', icon: 'none' })
      } catch (e) {
        logger.error('index', 'Pin error:', e)
        uni.showToast({ title: '操作失败', icon: 'none' })
      }
    },
    async sheetFav() {
      this.showSheet = false
      try {
        const newVal = !this.sheetItem.is_favorite
        await toggleFavorite(this.sheetItem.id, newVal)
        // 原地更新状态，不重载整个列表
        this.sheetItem.is_favorite = newVal ? 1 : 0
        for (const r of this.records) {
          if (r.id === this.sheetItem.id) { r.is_favorite = newVal ? 1 : 0; break }
        }
        this._cacheValid = false
        getApp().globalData._favDirty = true
        logger.info('index', newVal ? 'Favorited' : 'Unfavorited', { id: this.sheetItem.id })
        uni.showToast({ title: newVal ? '已收藏' : '已取消收藏', icon: 'none' })
      } catch (e) {
        logger.error('index', 'Fav error:', e)
        uni.showToast({ title: '操作失败', icon: 'none' })
      }
    },
    async sheetTags() {
      this.showSheet = false
      this.openTagPicker()
    },
    async closeTagPicker(save) {
      if (save) {
        // 只在标签有变化时才写 DB
        const orig = (this._sheetTagIdsOriginal || []).sort().join(',')
        const curr = [...this.sheetTagIds].sort().join(',')
        if (orig !== curr) {
          try {
            await setRecordTags(this.sheetItem.id, this.sheetTagIds)
            this._cacheValid = false
            // 原地更新该条记录的标签，不重载整个列表
            const recordTags = await getRecordTags(this.sheetItem.id)
            for (const r of this.records) {
              if (r.id === this.sheetItem.id) { r._tags = recordTags; break }
            }
            logger.info('index', 'Tags updated', { id: this.sheetItem.id, count: this.sheetTagIds.length })
          } catch (e) {
            logger.error('index', 'Update tags error:', e)
            uni.showToast({ title: '操作失败', icon: 'none' })
          }
        }
      }
      this.showTagPicker = false
    },
    sheetEdit() {
      this.showSheet = false
      uni.navigateTo({ url: `/pages/detail/detail?id=${this.sheetItem.id}&edit=1` })
    },
    async sheetSoftDelete() {
      this.showSheet = false
      try {
        await softDelete(this.sheetItem.id)
        this._cacheValid = false
        getApp().globalData._favDirty = true
        // 原地移除，不重载整个列表
        this.records = this.records.filter(r => r.id !== this.sheetItem.id)
        this.groupedList = groupByDate(this.records)
        this.loadTrashCount()
        logger.info('index', 'Moved to trash', { id: this.sheetItem.id })
        uni.showToast({ title: '已移至回收站', icon: 'none', duration: 1500 })
      } catch (e) {
        logger.error('index', 'Soft delete error:', e)
        uni.showToast({ title: '操作失败', icon: 'none' })
      }
    },
    async sheetHardDelete() {
      this.showSheet = false
      try {
        const res = await confirmAsync('确认彻底删除', '彻底删除后无法恢复，确定继续吗？')
        if (!res.confirm) return
        await hardDelete(this.sheetItem.id)
        this._cacheValid = false
        getApp().globalData._favDirty = true
        // 原地移除，不重载整个列表
        this.records = this.records.filter(r => r.id !== this.sheetItem.id)
        this.groupedList = groupByDate(this.records)
        this.loadTrashCount()
        logger.info('index', 'Hard deleted', { id: this.sheetItem.id })
        uni.showToast({ title: '已彻底删除', icon: 'none', duration: 1500 })
      } catch (e) {
        logger.error('index', 'Hard delete error:', e)
        uni.showToast({ title: '删除失败', icon: 'none' })
      }
    },
      uni.navigateTo({ url: '/pages/favorites/favorites' })
    },
    async batchDelete() {
      if (this.selectedIds.length === 0) return
      try {
        const res = await confirmAsync('确认删除', `确定要删除选中的 ${this.selectedIds.length} 条记录吗？`)
        if (!res.confirm) return
        await batchSoftDelete(this.selectedIds)
        this._cacheValid = false
        getApp().globalData._favDirty = true
        // 原地移除，不重载整个列表
        const idSet = new Set(this.selectedIds)
        this.records = this.records.filter(r => !idSet.has(r.id))
        this.groupedList = groupByDate(this.records)
        this.hasMore = true
        logger.info('index', 'Batch deleted', { count: this.selectedIds.length })
        uni.showToast({ title: `已删除 ${this.selectedIds.length} 条`, icon: 'none' })
        this.exitEditMode()
        this.loadTrashCount()
      } catch (e) {
        logger.error('index', 'Batch delete error:', e)
        uni.showToast({ title: '删除失败', icon: 'none' })
      }
    },
    async batchFav() {
      if (this.selectedIds.length === 0) return
      try {
        // 选中项已全部收藏 → 取消收藏；否则 → 收藏
        const selected = this.records.filter(r => this.selectedIds.includes(r.id))
        const allFav = selected.every(r => r.is_favorite)
        await batchToggleFavorite(this.selectedIds, !allFav)
        // 原地更新状态，不重载整个列表
        const newVal = allFav ? 0 : 1
        const idSet = new Set(this.selectedIds)
        for (const r of this.records) {
          if (idSet.has(r.id)) r.is_favorite = newVal
        }
        this._cacheValid = false
        getApp().globalData._favDirty = true
        this.groupedList = groupByDate(this.records)
        logger.info('index', allFav ? 'Batch unfavorited' : 'Batch favorited', { count: this.selectedIds.length })
        uni.showToast({ title: allFav ? `已取消收藏 ${this.selectedIds.length} 条` : `已收藏 ${this.selectedIds.length} 条`, icon: 'none' })
        this.exitEditMode()
      } catch (e) {
        logger.error('index', 'Batch fav error:', e)
        uni.showToast({ title: '操作失败', icon: 'none' })
      }
    },
    async batchPin() {
      if (this.selectedIds.length === 0) return
      try {
        const selected = this.records.filter(r => this.selectedIds.includes(r.id))
        const allPinned = selected.every(r => r.is_pinned)
        await batchTogglePin(this.selectedIds, !allPinned)
        // 原地更新状态，不重载整个列表
        const newVal = allPinned ? 0 : 1
        const idSet = new Set(this.selectedIds)
        for (const r of this.records) {
          if (idSet.has(r.id)) r.is_pinned = newVal
        }
        this._cacheValid = false
        this.groupedList = groupByDate(this.records)
        logger.info('index', allPinned ? 'Batch unpinned' : 'Batch pinned', { count: this.selectedIds.length })
        uni.showToast({ title: allPinned ? `已取消置顶 ${this.selectedIds.length} 条` : `已置顶 ${this.selectedIds.length} 条`, icon: 'none' })
        this.exitEditMode()
      } catch (e) {
        logger.error('index', 'Batch pin error:', e)
        uni.showToast({ title: '操作失败', icon: 'none' })
      }
    },
    async batchCopy() {
      if (this.selectedIds.length === 0) return
      const texts = this.records
        .filter(r => this.selectedIds.includes(r.id))
        .map(r => (r.content || '').replace(/[\r\n]+$/, ''))
        .join('\n')
      await copyToClipboard(texts)
      logger.info('index', 'Batch copied', { count: this.selectedIds.length })
      this.exitEditMode()
    },
    batchJoin() {
      if (this.selectedIds.length === 0) return
      const items = this.records.filter(r => this.selectedIds.includes(r.id))
      const contents = items.map(it => (it.content || '').replace(/[\r\n]+$/, ''))
      uni.showActionSheet({
        itemList: ['空格', '逗号', '自定义分隔符'],
        success: async (res) => {
          const seps = [' ', ',', '__custom__']
          const sep = seps[res.tapIndex]
          if (sep === '__custom__') {
            uni.showModal({
              title: '输入分隔符',
              editable: true,
              placeholderText: '输入分隔字符',
              success: async (r) => {
                if (!r.confirm) return
                const customSep = r.content || ''
                const joined = contents.join(customSep)
                await copyToClipboard(joined)
                logger.info('index', 'Batch joined', { count: this.selectedIds.length })
                this.exitEditMode()
              }
            })
            return
          }
          const joined = contents.join(sep)
          await copyToClipboard(joined)
          logger.info('index', 'Batch joined', { count: this.selectedIds.length })
          this.exitEditMode()
        }
      })
    },
    batchMerge() {
      if (this.selectedIds.length < 2) return
      const items = this.records.filter(r => this.selectedIds.includes(r.id))
        .sort((a, b) => new Date(a.created_at) - new Date(b.created_at))
      const contents = items.map(it => (it.content || '').replace(/[\r\n]+$/, ''))
      uni.showActionSheet({
        itemList: ['换行分隔', '空格分隔', '逗号分隔', '自定义分隔符'],
        success: async (res) => {
          const seps = ['\n', ' ', ',', '__custom__']
          const sep = seps[res.tapIndex]
          if (sep === '__custom__') {
            uni.showModal({
              title: '输入分隔符',
              editable: true,
              placeholderText: '输入分隔字符',
              success: async (r) => {
                if (!r.confirm) return
                const customSep = r.content || ''
                await this._doMerge(items, contents, customSep)
              }
            })
            return
          }
          await this._doMerge(items, contents, sep)
        }
      })
    },
    async _doMerge(items, contents, separator) {
      try {
        const merged = contents.join(separator)
        const title = items[0].title ? `${items[0].title} 等 ${items.length} 条合并` : ''
        // 收集被合并记录的所有标签
        const tagIds = [...new Set(items.flatMap(it => (it._tags || []).map(t => t.id)))]
        // 查重：已有相同内容则刷新时间
        const exist = await findByContent(merged)
        if (exist) {
          await bumpRecordTime(exist.id)
          for (const tagId of tagIds) { await addTagToRecord(exist.id, tagId) }
          logger.info('index', 'Merge: duplicate bumped', { id: exist.id })
        } else {
          const newId = await insertRecord(merged, { title })
          if (tagIds.length > 0) await setRecordTags(newId, tagIds)
        }
        await batchSoftDelete(items.map(it => it.id))
        this._cacheValid = false
        getApp().globalData._favDirty = true
        logger.info('index', 'Records merged', { count: items.length, ids: items.map(it => it.id) })
        uni.showToast({ title: `已合并 ${items.length} 条记录`, icon: 'success' })
        this.exitEditMode()
        this.loadData()
        this.loadTrashCount()
      } catch (e) {
        logger.error('index', 'Merge error:', e)
        uni.showToast({ title: '合并失败', icon: 'none' })
      }
    },
    showSortPicker() {
      uni.showActionSheet({
        itemList: ['时间↓', '时间↑', '长度↓', '长度↑'],
        success: (res) => {
          if (res.tapIndex === 0) { this.sortField = 'created_at'; this.sortOrder = 'desc' }
          else if (res.tapIndex === 1) { this.sortField = 'created_at'; this.sortOrder = 'asc' }
          else if (res.tapIndex === 2) { this.sortField = 'length'; this.sortOrder = 'desc' }
          else if (res.tapIndex === 3) { this.sortField = 'length'; this.sortOrder = 'asc' }
          uni.setStorageSync('sortField', this.sortField)
          uni.setStorageSync('sortOrder', this.sortOrder)
          logger.info('index', 'Sort changed', { field: this.sortField, order: this.sortOrder })
          this.page = 0
          this.records = []
          this.hasMore = true
          this.loadData()
        }
      })
    },
    goSearch() {
      uni.navigateTo({ url: '/pages/search/search' })
    },
    goRecycle() {
      uni.navigateTo({ url: '/pages/recycle/recycle' })
    },
    async loadTrashCount() {
      try {
        this.trashCount = await getTrashCount()
      } catch (_) {
        this.trashCount = 0
      }
    }
  }
}
</script>

<style scoped>
.page { display: flex; flex-direction: column; height: 100vh; background: var(--bg-primary, #f5f5f5); }
.top-bar { display: flex; align-items: center; margin: 10px 12px; gap: 8px; }
.trash-entry {
  display: flex; align-items: center; padding: 6px 10px;
  background: var(--card-bg, #fff); border-radius: 20px;
  border: 1px solid var(--border-color, #eee); flex-shrink: 0;
}
.trash-count {
  font-size: 11px; color: #fff; background: var(--danger, #FF3B30);
  font-weight: bold; margin-left: 4px; min-width: 16px; height: 16px;
  line-height: 16px; text-align: center; border-radius: 8px; padding: 0 4px;
}
.search-entry {
  display: flex; align-items: center; flex: 1; padding: 8px 14px;
  background: var(--card-bg, #fff); border-radius: 20px; border: 1px solid var(--border-color, #eee);
}
.star-entry {
  display: flex; align-items: center; padding: 6px 10px;
  background: var(--card-bg, #fff); border-radius: 20px;
  border: 1px solid var(--border-color, #eee); flex-shrink: 0;
}
.search-entry-text { font-size: 14px; color: var(--text-hint, #ccc); flex: 1; }
.filter-bar { display: flex; align-items: center; padding: 4px 0 8px; }
.filter-scroll { flex: 1; min-width: 0; }
.filter-tabs { display: flex; gap: 8px; padding: 0 12px; white-space: nowrap; }
.filter-tab {
  font-size: 13px; color: var(--text-secondary, #999); padding: 4px 14px;
  border-radius: 14px; background: var(--card-bg, #fff); border: 1px solid var(--border-color, #eee);
  white-space: nowrap; flex-shrink: 0;
}
.filter-tab.active { color: #fff; background: var(--accent, #007AFF); border-color: var(--accent, #007AFF); }
.filter-actions { display: flex; gap: 4px; align-items: center; flex-shrink: 0; padding-right: 8px; }
.filter-btn { padding: 4px 6px; }
.list-wrap { flex: 1; overflow: hidden; }
.list-scroll { height: 100%; overflow-y: auto; -webkit-overflow-scrolling: touch; }
.date-group { margin-bottom: 8px; }
.date-header { font-size: 13px; color: var(--text-secondary, #999); padding: 10px 16px 6px; }
.load-status { padding: 16px; text-align: center; }
.load-status-text { font-size: 13px; color: var(--text-hint, #ccc); }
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
.sheet-item.danger .sheet-item-text { color: var(--danger, #FF3B30); }
.sheet-cancel.sheet-item { margin-top: 0; padding: 16px 20px; border-top: 8px solid var(--bg-primary, #f5f5f5); }
.tag-option { display: flex; align-items: center; justify-content: flex-start; }
</style>
