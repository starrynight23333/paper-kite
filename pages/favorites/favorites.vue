<template>
  <view class="page">
    <view class="filter-bar">
      <text class="filter-title">收藏</text>
      <view class="filter-more" v-if="records.length > 0" @click="toggleEditMode">
        <text v-if="editMode" class="filter-more-text">完成</text>
        <view v-else class="icon icon-more" style="font-size:18px;color:var(--text-secondary,#666)"></view>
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
          />
        </template>
        <EmptyState v-else icon="icon-star icon-accent" title="暂无收藏记录" desc="在首页长按记录即可收藏" />
      </view>
    </view>

    <BatchToolbar
      :visible="editMode && selectedIds.length > 0"
      :selectedCount="selectedIds.length"
      :totalCount="records.length"
      :isAllSelected="selectedIds.length === records.length"
      :showPin="false"
      :showCopy="true"
      :showJoin="true"
      :showMerge="selectedIds.length >= 2"
      favLabel="取消收藏"
      @toggle-all="toggleSelectAll"
      @batch-delete="batchDelete"
      @batch-fav="batchUnfav"
      @batch-copy="batchCopy"
      @batch-join="batchJoin"
      @batch-merge="batchMerge"
      @cancel="exitEditMode"
    />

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

    <view class="fab" @click="showCreateSheet">
      <view class="icon icon-new" style="font-size:22px;color:#fff"></view>
    </view>
  </view>
</template>

<script>
import { getFavorites, toggleFavorite, softDelete, batchSoftDelete, batchToggleFavorite, insertRecord, findByContent, bumpRecordTime, addTagToRecord, batchGetRecordTags, getRecordTags, setRecordTags } from '@/utils/db.js'
import { copyToClipboard } from '@/utils/clipboard-utils.js'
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
      records: [],
      sheetItem: {}
    }
  },
  onShow() {
    this.loadTags()
    // 仅缓存脏了或首次加载时才重载
    if (getApp().globalData._favDirty || this.records.length === 0) {
      if (getApp().globalData._favDirty) getApp().globalData._favDirty = false
      this.loadData()
    }
  },
  methods: {
    async loadData() {
      try {
        this.records = await getFavorites()
        // 加载标签
        if (this.records.length > 0) {
          const ids = this.records.map(r => r.id)
          const tagMap = await batchGetRecordTags(ids)
          for (const r of this.records) {
            r._tags = tagMap[r.id] || []
          }
        }
      } catch (e) {
        logger.error('favorites', 'Load favorites error:', e)
      }
    },
    async copyItem(item) {
      if (this.editMode) return
      await copyToClipboard(item.content)
      logger.info('favorites', 'Copied', { id: item.id })
    },
    showActionSheet(item) {
      if (this.editMode) return
      uni.showActionSheet({
        itemList: ['复制', '取消收藏', '编辑', '管理标签', '删除'],
        success: async (res) => {
          try {
            if (res.tapIndex === 0) {
              this.copyItem(item)
            } else if (res.tapIndex === 1) {
              await toggleFavorite(item.id, false)
              // 原地更新并从列表中移除
              item.is_favorite = 0
              this.records = this.records.filter(r => r.id !== item.id)
              getApp().globalData._indexDirty = true
              getApp().globalData._favDirty = true
              logger.info('favorites', 'Unfavorited', { id: item.id })
              uni.showToast({ title: '已取消收藏', icon: 'none' })
            } else if (res.tapIndex === 2) {
              uni.navigateTo({ url: `/pages/detail/detail?id=${item.id}&edit=1` })
            } else if (res.tapIndex === 3) {
              this.openTagPicker(item)
            } else if (res.tapIndex === 4) {
              await softDelete(item.id)
              // 原地移除，不重载整个列表
              this.records = this.records.filter(r => r.id !== item.id)
              getApp().globalData._indexDirty = true
              logger.info('favorites', 'Deleted from favorites', { id: item.id })
              uni.showToast({ title: '已移至回收站', icon: 'none' })
            }
          } catch (e) {
            logger.error('favorites', 'Action error:', e)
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
            // 原地更新，不重载整个列表
            const recordTags = await getRecordTags(this.sheetItem.id)
            for (const r of this.records) {
              if (r.id === this.sheetItem.id) { r._tags = recordTags; break }
            }
            logger.info('favorites', 'Tags updated', { id: this.sheetItem.id, count: this.sheetTagIds.length })
          } catch (e) {
            logger.error('favorites', 'Update tags error:', e)
            uni.showToast({ title: '操作失败', icon: 'none' })
          }
        }
      }
      this.showTagPicker = false
    },
    showCreateSheet() {
      uni.navigateTo({ url: '/pages/detail/detail?mode=new' })
    },
    async batchDelete() {
      if (this.selectedIds.length === 0) return
      try {
        await batchSoftDelete(this.selectedIds)
        // 原地移除，不重载整个列表
        const idSet = new Set(this.selectedIds)
        this.records = this.records.filter(r => !idSet.has(r.id))
        getApp().globalData._indexDirty = true
        getApp().globalData._favDirty = true
        logger.info('favorites', 'Batch deleted', { count: this.selectedIds.length })
        uni.showToast({ title: `已删除 ${this.selectedIds.length} 条`, icon: 'none' })
        this.exitEditMode()
      } catch (e) {
        logger.error('favorites', 'Batch delete error:', e)
        uni.showToast({ title: '删除失败', icon: 'none' })
      }
    },
    async batchUnfav() {
      if (this.selectedIds.length === 0) return
      try {
        await batchToggleFavorite(this.selectedIds, false)
        // 原地移除，不重载整个列表
        const idSet = new Set(this.selectedIds)
        this.records = this.records.filter(r => !idSet.has(r.id))
        getApp().globalData._indexDirty = true
        getApp().globalData._favDirty = true
        logger.info('favorites', 'Batch unfavorited', { count: this.selectedIds.length })
        uni.showToast({ title: `已取消收藏 ${this.selectedIds.length} 条`, icon: 'none' })
        this.exitEditMode()
      } catch (e) {
        logger.error('favorites', 'Batch unfav error:', e)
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
      logger.info('favorites', 'Batch copied', { count: this.selectedIds.length })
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
                const joined = contents.join(r.content || '')
                await copyToClipboard(joined)
                logger.info('favorites', 'Batch joined', { count: this.selectedIds.length })
                this.exitEditMode()
              }
            })
            return
          }
          const joined = contents.join(sep)
          await copyToClipboard(joined)
          logger.info('favorites', 'Batch joined', { count: this.selectedIds.length })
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
        const tagIds = [...new Set(items.flatMap(it => (it._tags || []).map(t => t.id)))]
        const exist = await findByContent(merged)
        if (exist) {
          await bumpRecordTime(exist.id)
          for (const tagId of tagIds) { await addTagToRecord(exist.id, tagId) }
          logger.info('favorites', 'Merge: duplicate bumped', { id: exist.id })
        } else {
          const newId = await insertRecord(merged, { title })
          if (tagIds.length > 0) await setRecordTags(newId, tagIds)
        }
        await batchSoftDelete(items.map(it => it.id))
        getApp().globalData._indexDirty = true
        logger.info('favorites', 'Records merged', { count: items.length, ids: items.map(it => it.id) })
        uni.showToast({ title: `已合并 ${items.length} 条记录`, icon: 'success' })
        this.exitEditMode()
        this.loadData()
      } catch (e) {
        logger.error('favorites', 'Merge error:', e)
        uni.showToast({ title: '合并失败', icon: 'none' })
      }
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
