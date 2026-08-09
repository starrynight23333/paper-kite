<template>
  <view class="page">
    <view class="filter-bar">
      <text class="filter-title" v-if="!editMode">回收站</text>
      <template v-if="editMode">
        <text class="filter-action" @click="selectAll">全选</text>
        <text class="filter-action" @click="invertSelect">反选</text>
      </template>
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
          @toggle-check="onToggleCheck"
        />
        <view class="trash-note">
          <text class="trash-note-text">回收站记录将在 {{ cleanDays }} 天后自动清理</text>
        </view>
        </template>
        <EmptyState v-else icon="&#x1F5D1;" title="回收站为空" desc="删除的记录会出现在这里" />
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
import ClipItem from '@/components/ClipItem.vue'
import EmptyState from '@/components/EmptyState.vue'
import BatchToolbar from '@/components/BatchToolbar.vue'

export default {
  components: { ClipItem, EmptyState, BatchToolbar },
  data() {
    return {
      records: [],
      editMode: false,
      selectedIds: [],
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
        console.error('Load trash error:', e)
      }
    },
    showItemAction(item) {
      if (this.editMode) return
      uni.showActionSheet({
        itemList: ['恢复', '彻底删除'],
        success: async (res) => {
          if (res.tapIndex === 0) {
            await restoreRecord(item.id)
            uni.showToast({ title: '已恢复', icon: 'success' })
            this.loadData()
          } else if (res.tapIndex === 1) {
            const r = await new Promise(r2 => uni.showModal({
              title: '确认彻底删除',
              content: '彻底删除后无法恢复，确定继续吗？',
              confirmColor: '#FF3B30',
              success: r2
            }))
            if (!r.confirm) return
            await hardDelete(item.id)
            uni.showToast({ title: '已彻底删除', icon: 'none' })
            this.loadData()
          }
        }
      })
    },
    selectAll() {
      if (this.selectedIds.length === this.records.length) {
        this.selectedIds = []
      } else {
        this.selectedIds = this.records.map(r => r.id)
      }
    },
    invertSelect() {
      const allIds = this.records.map(r => r.id)
      this.selectedIds = allIds.filter(id => !this.selectedIds.includes(id))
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
    async batchRestore() {
      if (this.selectedIds.length === 0) return
      await batchRestore(this.selectedIds)
      uni.showToast({ title: `已恢复 ${this.selectedIds.length} 条`, icon: 'success' })
      this.exitEditMode()
      this.loadData()
    },
    async batchHardDelete() {
      if (this.selectedIds.length === 0) return
      const res = await new Promise(r => uni.showModal({
        title: '确认彻底删除',
        content: `彻底删除选中的 ${this.selectedIds.length} 条记录，删除后无法恢复，确定继续吗？`,
        confirmColor: '#FF3B30',
        success: r
      }))
      if (!res.confirm) return
      await batchHardDelete(this.selectedIds)
      uni.showToast({ title: `已删除 ${this.selectedIds.length} 条`, icon: 'none' })
      this.exitEditMode()
      this.loadData()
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
</style>
