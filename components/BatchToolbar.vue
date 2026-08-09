<template>
  <view class="batch-toolbar" v-if="visible">
    <view class="batch-left">
      <text class="batch-btn" @click="toggleSelectAll">{{ isAllSelected ? '取消全选' : '全选' }}</text>
      <text class="batch-count">已选 {{ selectedCount }} 项</text>
    </view>
    <view class="batch-actions">
      <text class="batch-btn" v-if="showPin" @click="$emit('batch-pin')">{{ pinLabel }}</text>
      <text class="batch-btn" v-if="showFav" @click="$emit('batch-fav')">{{ favLabel }}</text>
      <text class="batch-btn" v-if="showRestore" @click="$emit('batch-restore')">恢复</text>
      <text class="batch-btn" v-if="showCopy" @click="$emit('batch-copy')">复制</text>
      <text class="batch-btn" v-if="showJoin" @click="$emit('batch-join')">拼接</text>
      <text class="batch-btn" v-if="showMerge" @click="$emit('batch-merge')">合并</text>
      <text class="batch-btn danger" @click="$emit('batch-delete')">删除</text>
      <text class="batch-btn" @click="$emit('cancel')">取消</text>
    </view>
  </view>
</template>

<script>
export default {
    props: {
    visible: { type: Boolean, default: false },
    selectedCount: { type: Number, default: 0 },
    totalCount: { type: Number, default: 0 },
    isAllSelected: { type: Boolean, default: false },
    showPin: { type: Boolean, default: true },
    showFav: { type: Boolean, default: true },
    pinLabel: { type: String, default: '置顶' },
    favLabel: { type: String, default: '收藏' },
    showRestore: { type: Boolean, default: false },
    showCopy: { type: Boolean, default: false },
    showJoin: { type: Boolean, default: false },
    showMerge: { type: Boolean, default: false }
  },
  emits: ['toggle-all', 'batch-pin', 'batch-fav', 'batch-restore', 'batch-delete', 'batch-copy', 'batch-join', 'batch-merge', 'cancel'],
  methods: {
    toggleSelectAll() {
      this.$emit('toggle-all')
    }
  }
}
</script>

<style scoped>
.batch-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 16px;
  background: var(--card-bg, #fff);
  border-top: 1px solid var(--border-color, #eee);
  position: fixed;
  bottom: 50px;
  left: 0;
  right: 0;
  z-index: 100;
}
.batch-left { display: flex; align-items: center; gap: 12px; }
.batch-count { font-size: 13px; color: var(--text-secondary, #999); }
.batch-actions { display: flex; gap: 10px; }
.batch-btn {
  font-size: 14px;
  color: var(--accent, #007AFF);
  padding: 4px 8px;
  border-radius: var(--radius-sm, 4px);
}
.batch-btn.danger { color: var(--danger, #FF3B30); }
.batch-btn:active { opacity: 0.6; }
</style>
