<template>
  <view class="page">
    <!-- 搜索入口 -->
    <view class="top-bar">
      <view class="trash-entry" @click="goRecycle">
        <text class="trash-icon">&#x1D5D1;</text>
        <text class="trash-count" v-if="trashCount > 0">{{ trashCount }}</text>
      </view>
      <view class="search-entry" @click="goSearch">
        <text class="search-entry-icon">&#x1F50D;</text>
        <text class="search-entry-text">搜索剪切板历史</text>
      </view>
      <view class="star-entry" @click="goFavorites">
        <text class="star-entry-icon">&#x2B50;</text>
      </view>
    </view>

    <!-- 分类筛选 Tab -->
    <view class="filter-bar">
      <scroll-view scroll-x class="filter-scroll" :show-scrollbar="false">
        <view class="filter-tabs">
          <text class="filter-tab" :class="{ active: activeCategory === 0 }" @click="switchCategory(0)">全部</text>
          <text
            class="filter-tab"
            v-for="cat in categories"
            :key="cat.id"
            :class="{ active: activeCategory === cat.id }"
            @click="switchCategory(cat.id)"
            @longpress="deleteCategoryConfirm(cat)"
          >{{ cat.name }}</text>
        </view>
      </scroll-view>
      <view class="filter-actions">
        <view class="filter-btn" @click="showCreateSheet">
          <text class="filter-btn-icon">+</text>
        </view>
        <view class="filter-btn" v-if="records.length > 0" @click="toggleEditMode">
          <text class="filter-btn-icon">{{ editMode ? '完成' : '⋯' }}</text>
        </view>
      </view>
    </view>

    <!-- 列表 -->
    <view class="list-wrap">
      <view class="list-scroll">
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
            @expand-change="onExpandChange"
          />
        </view>
        </template>
        <EmptyState v-else icon="&#x1F4CB;" title="暂无剪切板记录" desc="复制文本后，打开 App 即可自动记录" />
      </view>
    </view>

    <!-- 批量操作工具栏 -->
    <BatchToolbar
      :visible="editMode && selectedIds.length > 0"
      :selectedCount="selectedIds.length"
      :totalCount="records.length"
      :isAllSelected="selectedIds.length === records.length"
      @toggle-all="toggleSelectAll"
      @batch-delete="batchDelete"
      @batch-fav="batchFav"
      @batch-pin="batchPin"
      @cancel="exitEditMode"
    />

    <!-- 长按菜单 -->
    <view class="action-sheet-mask" v-if="showSheet" @click="showSheet = false"></view>
    <view class="action-sheet" v-if="showSheet" @click.stop>
      <text class="sheet-title">操作</text>
      <view class="sheet-item" @click="sheetEdit">
        <text class="sheet-item-text">&#x270F; 编辑</text>
      </view>
      <view class="sheet-item" @click="sheetCopy">
        <text class="sheet-item-text">&#x1F4CB; 复制</text>
      </view>
      <view class="sheet-item" @click="sheetPin">
        <text class="sheet-item-text">&#x1F4CC; {{ sheetItem.is_pinned ? '取消置顶' : '置顶' }}</text>
      </view>
      <view class="sheet-item" @click="sheetFav">
        <text class="sheet-item-text">&#x2B50; {{ sheetItem.is_favorite ? '取消收藏' : '收藏' }}</text>
      </view>
      <view class="sheet-item" @click="sheetCategory">
        <text class="sheet-item-text">&#x1F3F7; 移动到分类</text>
      </view>
      <view class="sheet-item" @click="sheetSoftDelete">
        <text class="sheet-item-text">&#x1D5D1; 移至回收站</text>
      </view>
      <view class="sheet-item danger" @click="sheetHardDelete">
        <text class="sheet-item-text">&#x1F5D1; 彻底删除</text>
      </view>
      <view class="sheet-item sheet-cancel" @click="showSheet = false">
        <text class="sheet-item-text">取消</text>
      </view>
    </view>

    <!-- 分类选择面板 -->
    <view class="action-sheet-mask" v-if="showCatPicker" @click="showCatPicker = false"></view>
    <view class="action-sheet" v-if="showCatPicker">
      <text class="sheet-title">移动到分类</text>
      <view class="sheet-item" v-for="cat in categories" :key="cat.id" @click="moveToCategory(cat.id)">
        <text class="sheet-item-text">{{ cat.name }}</text>
      </view>
      <view class="sheet-item" @click="moveToCategory(0)">
        <text class="sheet-item-text">无分类</text>
      </view>
      <view class="sheet-item sheet-cancel" @click="showCatPicker = false">
        <text class="sheet-item-text">取消</text>
      </view>
    </view>

    <!-- 新建菜单 -->
    <view class="action-sheet-mask" v-if="showCreate" @click="showCreate = false"></view>
    <view class="action-sheet" v-if="showCreate">
      <text class="sheet-title">新建</text>
      <view class="sheet-item" @click="createText">
        <text class="sheet-item-text">&#x1F4DD; 新建文本</text>
      </view>
      <view class="sheet-item" @click="createCategory">
        <text class="sheet-item-text">&#x1F3F7; 新建分类</text>
      </view>
      <view class="sheet-item sheet-cancel" @click="showCreate = false">
        <text class="sheet-item-text">取消</text>
      </view>
    </view>
  </view>
</template>

<script>
import { getActiveRecords, getCategories, addCategory, deleteCategory, updateRecordCategory, insertRecord, findByContent, togglePin, toggleFavorite, softDelete, hardDelete, batchSoftDelete, batchToggleFavorite, batchTogglePin, getTrashCount } from '@/utils/db.js'
import monitor from '@/utils/clipboard.js'
import { groupByDate } from '@/utils/utils.js'
import ClipItem from '@/components/ClipItem.vue'
import EmptyState from '@/components/EmptyState.vue'
import BatchToolbar from '@/components/BatchToolbar.vue'

export default {
  components: { ClipItem, EmptyState, BatchToolbar },
  data() {
    return {
      activeCategory: 0,
      categories: [],
      trashCount: 0,
      records: [],
      groupedList: [],
      editMode: false,
      selectedIds: [],
      showSheet: false,
      sheetItem: {},
      showCatPicker: false,
      showCreate: false
    }
  },
  onLoad() {
    monitor.start(content => {
      this.onNewClipboardContent(content)
    })
  },
  onShow() {
    this.loadCategories()
    this.loadData()
    this.loadTrashCount()
    monitor.resume()
  },
  onUnload() {
    // monitor runs for entire app lifecycle
  },
  methods: {
    async loadCategories() {
      try {
        this.categories = await getCategories()
      } catch (e) {
        console.error('Load categories error:', e)
      }
    },
    switchCategory(catId) {
      this.activeCategory = catId
      this.loadData()
    },
    deleteCategoryConfirm(cat) {
      uni.showModal({
        title: '删除分类',
        content: `确定删除分类「${cat.name}」吗？分类下的记录将变为"未分类"。`,
        confirmColor: '#FF3B30',
        success: async (res) => {
          if (res.confirm) {
            await deleteCategory(cat.id)
            if (this.activeCategory === cat.id) {
              this.activeCategory = 0
            }
            this.loadCategories()
            this.loadData()
            uni.showToast({ title: '分类已删除', icon: 'none' })
          }
        }
      })
    },
    async onNewClipboardContent({ content }) {
      try {
        const exist = await findByContent(content)
        if (!exist) {
          await insertRecord(content, { categoryId: this.activeCategory })
          this.loadData()
        }
      } catch (e) {
        console.error('Save clipboard error:', e)
      }
    },
    async loadData() {
      try {
        this.records = await getActiveRecords(null, this.activeCategory)
        this.groupedList = groupByDate(this.records)
      } catch (e) {
        console.error('Load data error:', e)
      }
    },
    async copyItem(item) {
      if (this.editMode) return
      try {
        monitor.markSelfCopy()
        await uni.setClipboardData({ data: item.content })
        uni.showToast({ title: '已复制', icon: 'success', duration: 1500 })
      } catch (e) {
        uni.showToast({ title: '复制失败', icon: 'none', duration: 1500 })
      }
    },
    showCreateSheet() {
      this.showCreate = true
    },
    createText() {
      this.showCreate = false
      uni.navigateTo({ url: '/pages/detail/detail?mode=new' })
    },
    createCategory() {
      this.showCreate = false
      uni.showModal({
        title: '新建分类',
        editable: true,
        placeholderText: '输入分类名称',
        success: async (res) => {
          if (res.confirm && res.content && res.content.trim()) {
            await addCategory(res.content.trim())
            this.loadCategories()
            uni.showToast({ title: '分类已创建', icon: 'success' })
          }
        }
      })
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
      const newVal = !this.sheetItem.is_pinned
      await togglePin(this.sheetItem.id, newVal)
      this.loadData()
      uni.showToast({ title: newVal ? '已置顶' : '已取消置顶', icon: 'none' })
    },
    async sheetFav() {
      this.showSheet = false
      const newVal = !this.sheetItem.is_favorite
      await toggleFavorite(this.sheetItem.id, newVal)
      this.loadData()
      uni.showToast({ title: newVal ? '已收藏' : '已取消收藏', icon: 'none' })
    },
    sheetCategory() {
      this.showSheet = false
      this.showCatPicker = true
    },
    async moveToCategory(catId) {
      this.showCatPicker = false
      await updateRecordCategory(this.sheetItem.id, catId)
      this.loadData()
      uni.showToast({ title: '已移动', icon: 'success' })
    },
    sheetEdit() {
      this.showSheet = false
      uni.navigateTo({ url: `/pages/detail/detail?id=${this.sheetItem.id}&edit=1` })
    },
    async sheetSoftDelete() {
      this.showSheet = false
      await softDelete(this.sheetItem.id)
      this.loadData()
      this.loadTrashCount()
      uni.showToast({ title: '已移至回收站', icon: 'none', duration: 1500 })
    },
    async sheetHardDelete() {
      this.showSheet = false
      const res = await new Promise(r => uni.showModal({
        title: '确认彻底删除',
        content: '彻底删除后无法恢复，确定继续吗？',
        confirmColor: '#FF3B30',
        success: r
      }))
      if (!res.confirm) return
      await hardDelete(this.sheetItem.id)
      this.loadData()
      uni.showToast({ title: '已彻底删除', icon: 'none', duration: 1500 })
    },
    onExpandChange() {},
    goFavorites() {
      uni.navigateTo({ url: '/pages/favorites/favorites' })
    },
    toggleEditMode() {
      this.editMode = !this.editMode
      this.selectedIds = []
    },
    exitEditMode() {
      this.editMode = false
      this.selectedIds = []
    },
    onToggleCheck(id) {
      const idx = this.selectedIds.indexOf(id)
      if (idx > -1) this.selectedIds.splice(idx, 1)
      else this.selectedIds.push(id)
    },
    toggleSelectAll() {
      if (this.selectedIds.length === this.records.length) {
        this.selectedIds = []
      } else {
        this.selectedIds = this.records.map(r => r.id)
      }
    },
    async batchDelete() {
      if (this.selectedIds.length === 0) return
      const res = await new Promise(r => uni.showModal({
        title: '确认删除',
        content: `确定要删除选中的 ${this.selectedIds.length} 条记录吗？`,
        confirmColor: '#FF3B30',
        success: r
      }))
      if (!res.confirm) return
      await batchSoftDelete(this.selectedIds)
      uni.showToast({ title: `已删除 ${this.selectedIds.length} 条`, icon: 'none' })
      this.exitEditMode()
      this.loadData()
      this.loadTrashCount()
    },
    async batchFav() {
      if (this.selectedIds.length === 0) return
      await batchToggleFavorite(this.selectedIds, true)
      uni.showToast({ title: `已收藏 ${this.selectedIds.length} 条`, icon: 'none' })
      this.exitEditMode()
      this.loadData()
    },
    async batchPin() {
      if (this.selectedIds.length === 0) return
      await batchTogglePin(this.selectedIds, true)
      uni.showToast({ title: `已置顶 ${this.selectedIds.length} 条`, icon: 'none' })
      this.exitEditMode()
      this.loadData()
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
.trash-icon { font-size: 15px; }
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
.star-entry-icon { font-size: 15px; }
.search-entry-icon { font-size: 15px; margin-right: 8px; color: var(--text-hint, #ccc); }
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
.filter-btn-icon { font-size: 18px; color: var(--text-secondary, #666); }
.list-wrap { flex: 1; overflow: hidden; }
.list-scroll { height: 100%; overflow-y: auto; -webkit-overflow-scrolling: touch; }
.date-group { margin-bottom: 8px; }
.date-header { font-size: 13px; color: var(--text-secondary, #999); padding: 10px 16px 6px; }
.action-sheet-mask { position: fixed; top: 0; left: 0; right: 0; bottom: 0; background: rgba(0,0,0,0.4); z-index: 200; }
.action-sheet {
  position: fixed; bottom: 0; left: 0; right: 0; background: var(--card-bg, #fff);
  border-radius: 16px 16px 0 0; padding: 10px 0 30px; z-index: 201;
}
.sheet-title { font-size: 13px; color: var(--text-hint, #ccc); text-align: center; padding: 8px 0 12px; }
.sheet-item { padding: 14px 20px; text-align: center; border-top: 1px solid var(--divider-color, #f0f0f0); }
.sheet-item:active { background: var(--bg-primary, #f5f5f5); }
.sheet-item-text { font-size: 16px; color: var(--text-primary, #333); }
.sheet-item.danger .sheet-item-text { color: var(--danger, #FF3B30); }
.sheet-cancel { margin-top: 8px; border-top: 8px solid var(--bg-primary, #f5f5f5); }
</style>
