<template>
  <view class="page">
    <view class="filter-bar">
      <text class="filter-title" v-if="!editMode">回收站</text>
      <view class="filter-more" v-if="records.length > 0" @click="toggleEditMode">
        <text class="filter-more-text">{{ editMode ? '完成' : '⋯' }}</text>
      </view>
    </view>

    <view class="list-wrap">
      <view class="list-scroll">
        <template v-if="records.length > 0">
        <ClipItem
          v-for="item in records"
          :key="item.id"
          :item="item"
          :showCheckbox="editMode"
          :checked="selectedIds.includes(item.id)"
          @item-tap="showItemAction"
          @item-longpress="showItemAction"
          @toggle-check="onToggleCheck"
        />
        <view class="trash-note">
          <text class="trash-note-text">回收站记录将在 {{ cleanDays }} 天后自动清理</text>
        </view>
        <view class="clear-trash-wrap">
          <view class="clear-trash-btn" @click="clearAllTrash">
            <text class="clear-trash-text">清空回收站</text>
          </view>
        </view>
        </template>
        <EmptyState v-else icon="icon-trash" title="回收站为空" desc="删除的记录会出现在这里" />
      </view>
    </view>

    <BatchToolbar
      :visible="editMode && selectedIds.length > 0"
      :selectedCount="selectedIds.length"
      :totalCount="records.length"
      :isAllSelected="selectedIds.length === records.length"
      :showPin="false"
      :showFav="false"
      :showRestore="true"
      @toggle-all="toggleSelectAll"
      @batch-restore="batchRestore"
      @batch-delete="batchHardDelete"
      @cancel="exitEditMode"
    />
  </view>
</template>

<script>
import { getDeletedRecords, restoreRecord, batchRestore, hardDelete, batchHardDelete } from '@/utils/db.js'
import { confirmAsync } from '@/utils/utils.js'
import logger from '@/utils/logger.js'
import editModeMixin from '@/mixins/editMode.js'
import ClipItem from '@/components/ClipItem.vue'
import EmptyState from '@/components/EmptyState.vue'
import BatchToolbar from '@/components/BatchToolbar.vue'

export default {
  components: { ClipItem, EmptyState, BatchToolbar },
  mixins: [editModeMixin],
  data() {
    return {
      records: [],
      cleanDays: 30
    }
  },
  onShow() {
    this.cleanDays = uni.getStorageSync('autoCleanDays') || 30
    this.loadData()
  },
  methods: {
    async loadData() {
      try {
        this.records = await getDeletedRecords()
      } catch (e) {
        logger.error('recycle', 'Load trash error:', e)
      }
    },
    showItemAction(item) {
      if (this.editMode) return
      uni.showActionSheet({
        itemList: ['恢复', '彻底删除'],
        success: async (res) => {
          try {
            if (res.tapIndex === 0) {
              await restoreRecord(item.id)
              getApp().globalData._indexDirty = true
              getApp().globalData._favDirty = true
              logger.info('recycle', 'Restored', { id: item.id })
              uni.showToast({ title: '已恢复', icon: 'success' })
              this.loadData()
            } else if (res.tapIndex === 1) {
              const r = await confirmAsync('确认彻底删除', '彻底删除后无法恢复，确定继续吗？')
              if (!r.confirm) return
              await hardDelete(item.id)
              getApp().globalData._indexDirty = true
              getApp().globalData._favDirty = true
              logger.info('recycle', 'Hard deleted', { id: item.id })
              uni.showToast({ title: '已彻底删除', icon: 'none' })
              this.loadData()
            }
          } catch (e) {
            logger.error('recycle', 'Action error:', e)
            uni.showToast({ title: '操作失败', icon: 'none' })
          }
        }
      })
    },
    async batchRestore() {
      if (this.selectedIds.length === 0) return
      try {
        await batchRestore(this.selectedIds)
        getApp().globalData._indexDirty = true
        getApp().globalData._favDirty = true
        logger.info('recycle', 'Batch restored', { count: this.selectedIds.length })
        uni.showToast({ title: `已恢复 ${this.selectedIds.length} 条`, icon: 'success' })
        this.exitEditMode()
        this.loadData()
      } catch (e) {
        logger.error('recycle', 'Batch restore error:', e)
        uni.showToast({ title: '恢复失败', icon: 'none' })
      }
    },
    async batchHardDelete() {
      if (this.selectedIds.length === 0) return
      try {
        const res = await confirmAsync('确认彻底删除',
          `彻底删除选中的 ${this.selectedIds.length} 条记录，删除后无法恢复，确定继续吗？`)
        if (!res.confirm) return
        await batchHardDelete(this.selectedIds)
        getApp().globalData._indexDirty = true
        getApp().globalData._favDirty = true
        logger.info('recycle', 'Batch hard deleted', { count: this.selectedIds.length })
        uni.showToast({ title: `已删除 ${this.selectedIds.length} 条`, icon: 'none' })
        this.exitEditMode()
        this.loadData()
      } catch (e) {
        logger.error('recycle', 'Batch hard delete error:', e)
        uni.showToast({ title: '删除失败', icon: 'none' })
      }
    },
    async clearAllTrash() {
      if (this.records.length === 0) return
      try {
        const res = await confirmAsync('清空回收站',
          `确定要清空回收站吗？将彻底删除全部 ${this.records.length} 条记录，无法恢复。`)
        if (!res.confirm) return
        const allIds = this.records.map(r => r.id)
        await batchHardDelete(allIds)
        getApp().globalData._indexDirty = true
        getApp().globalData._favDirty = true
        logger.info('recycle', 'Trash cleared', { count: allIds.length })
        uni.showToast({ title: '回收站已清空', icon: 'success' })
        this.loadData()
      } catch (e) {
        logger.error('recycle', 'Clear trash error:', e)
        uni.showToast({ title: '清空失败', icon: 'none' })
      }
    }
  }
}
</script>

<style scoped>
.page { display: flex; flex-direction: column; height: 100vh; background: var(--bg-primary, #f5f5f5); }
.filter-bar { display: flex; align-items: center; padding: 10px 16px; gap: 10px; }
.filter-title { font-size: 16px; font-weight: bold; color: var(--text-primary, #333); }
.filter-action { font-size: 14px; color: var(--accent, #007AFF); }
.filter-more { margin-left: auto; }
.filter-more-text { font-size: 20px; font-weight: bold; color: var(--text-secondary, #999); padding: 2px 4px; }
.list-wrap { flex: 1; overflow: hidden; }
.list-scroll { height: 100%; overflow-y: auto; -webkit-overflow-scrolling: touch; padding-top: 8px; }
.trash-note { padding: 20px; text-align: center; }
.trash-note-text { font-size: 13px; color: var(--text-hint, #ccc); }
.clear-trash-wrap { padding: 16px; text-align: center; }
.clear-trash-btn { display: inline-block; padding: 8px 24px; border-radius: 20px; border: 1px solid var(--danger, #FF3B30); }
.clear-trash-text { font-size: 14px; color: var(--danger, #FF3B30); }
.clear-trash-btn:active { background: rgba(255,59,48,0.1); }
</style>
