<template>
  <view class="page">
    <view class="filter-bar">
      <text class="filter-title">收藏</text>
      <view class="filter-more" v-if="records.length > 0" @click="toggleEditMode">
        <text class="filter-more-text">{{ editMode ? '完成' : '&#x2B50;' }}</text>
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
            @item-tap="copyItem"
            @item-longpress="showActionSheet"
            @toggle-check="onToggleCheck"
            @expand-change="() => {}"
          />
        </template>
        <EmptyState v-else icon="&#x2B50;" title="暂无收藏记录" desc="在首页长按记录即可收藏" />
      </view>
    </view>

    <BatchToolbar
      :visible="editMode && selectedIds.length > 0"
      :selectedCount="selectedIds.length"
      :totalCount="records.length"
      :isAllSelected="selectedIds.length === records.length"
      :showPin="false"
      @toggle-all="toggleSelectAll"
      @batch-delete="batchDelete"
      @batch-fav="batchUnfav"
      @cancel="exitEditMode"
    />

    <view class="fab" @click="showCreateSheet">
      <text class="fab-icon">+</text>
    </view>
  </view>
</template>

<script>
import { getFavorites, toggleFavorite, softDelete, batchSoftDelete, batchToggleFavorite } from '@/utils/db.js'
import monitor from '@/utils/clipboard.js'
import ClipItem from '@/components/ClipItem.vue'
import EmptyState from '@/components/EmptyState.vue'
import BatchToolbar from '@/components/BatchToolbar.vue'

export default {
  components: { ClipItem, EmptyState, BatchToolbar },
  data() {
    return {
      records: [],
      editMode: false,
      selectedIds: []
    }
  },
  onShow() {
    this.loadData()
  },
  methods: {
    async loadData() {
      try {
        this.records = await getFavorites()
      } catch (e) {
        console.error('Load favorites error:', e)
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
    async onToggleFav(id, isFav) {
      await toggleFavorite(id, isFav)
      this.loadData()
    },
    showActionSheet(item) {
      if (this.editMode) return
      uni.showActionSheet({
        itemList: ['复制', '取消收藏', '查看详情', '删除'],
        success: async (res) => {
          if (res.tapIndex === 0) {
            this.copyItem(item)
          } else if (res.tapIndex === 1) {
            await toggleFavorite(item.id, false)
            uni.showToast({ title: '已取消收藏', icon: 'none' })
            this.loadData()
          } else if (res.tapIndex === 2) {
            uni.navigateTo({ url: `/pages/detail/detail?id=${item.id}` })
          } else if (res.tapIndex === 3) {
            await softDelete(item.id)
            uni.showToast({ title: '已移至回收站', icon: 'none' })
            this.loadData()
          }
        }
      })
    },
    showCreateSheet() {
      uni.navigateTo({ url: '/pages/detail/detail?mode=new' })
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
      await batchSoftDelete(this.selectedIds)
      uni.showToast({ title: `已删除 ${this.selectedIds.length} 条`, icon: 'none' })
      this.exitEditMode()
      this.loadData()
    },
    async batchUnfav() {
      if (this.selectedIds.length === 0) return
      await batchToggleFavorite(this.selectedIds, false)
      uni.showToast({ title: `已取消收藏 ${this.selectedIds.length} 条`, icon: 'none' })
      this.exitEditMode()
      this.loadData()
    }
  }
}
</script>

<style scoped>
.page { display: flex; flex-direction: column; height: 100vh; background: var(--bg-primary, #f5f5f5); }
.filter-bar { display: flex; align-items: center; padding: 10px 16px; }
.filter-title { font-size: 16px; font-weight: bold; color: var(--text-primary, #333); }
.filter-more { margin-left: auto; }
.filter-more-text { font-size: 20px; padding: 2px 4px; color: var(--star-color, #FF9500); }
.list-wrap { flex: 1; overflow: hidden; }
.list-scroll { height: 100%; overflow-y: auto; -webkit-overflow-scrolling: touch; padding-top: 8px; }
.fab {
  position: fixed;
  right: 20px;
  bottom: 80px;
  width: 48px;
  height: 48px;
  border-radius: 24px;
  background: var(--accent, #007AFF);
  box-shadow: 0 4px 12px rgba(0,122,255,0.4);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 99;
  font-size: 26px;
  color: #fff;
}
.fab:active { opacity: 0.8; transform: scale(0.95); }
</style>
