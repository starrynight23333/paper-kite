<template>
  <view class="empty-state">
    <text class="empty-icon">{{ icon }}</text>
    <text class="empty-title">{{ title }}</text>
    <text class="empty-desc" v-if="desc">{{ desc }}</text>
    <slot></slot>
  </view>
</template>

<script>
export default {
  props: {
    icon: { type: String, default: '&#x1F4CB;' },
    title: { type: String, default: '暂无记录' },
    desc: { type: String, default: '' }
  }
}
</script>

<style scoped>
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 60px 30px;
}
.empty-icon { font-size: 48px; margin-bottom: 16px; }
.empty-title {
  font-size: 17px;
  color: var(--text-secondary, #999);
  margin-bottom: 8px;
}
.empty-desc {
  font-size: 13px;
  color: var(--text-hint, #ccc);
  text-align: center;
  line-height: 1.6;
}
</style>
