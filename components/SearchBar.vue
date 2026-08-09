<template>
  <view class="search-bar">
    <view class="search-input-wrap">
      <view class="icon icon-search icon-hint" style="font-size:16px;margin-right:8px"></view>
      <input
        class="search-input"
        v-model="keyword"
        :placeholder="placeholder"
        @confirm="doSearch"
        @input="onInput"
        confirm-type="search"
      />
      <view class="icon icon-close icon-hint" v-if="keyword" @click="clear" style="font-size:16px;padding:4px"></view>
    </view>
    <text class="cancel-btn" v-if="showCancel" @click="$emit('cancel')">取消</text>
  </view>
</template>

<script>
import { debounce } from '@/utils/utils.js'

export default {
  props: {
    value: { type: String, default: '' },
    placeholder: { type: String, default: '搜索剪切板历史' },
    showCancel: { type: Boolean, default: false }
  },
  data() {
    return {
      keyword: this.value,
      debouncedInput: null
    }
  },
  watch: {
    value(v) { this.keyword = v }
  },
  created() {
    this.debouncedInput = debounce(val => {
      this.$emit('input', val)
    }, 300)
  },
  methods: {
    onInput() {
      this.debouncedInput(this.keyword)
    },
    doSearch() {
      this.$emit('search', this.keyword)
    },
    clear() {
      this.keyword = ''
      this.$emit('input', '')
      this.$emit('search', '')
    }
  }
}
</script>

<style scoped>
.search-bar {
  display: flex;
  align-items: center;
  padding: 10px 16px;
  background: var(--bg-primary, #f5f5f5);
}
.search-input-wrap {
  flex: 1;
  display: flex;
  align-items: center;
  background: var(--card-bg, #fff);
  border-radius: 20px;
  padding: 6px 12px;
  border: 1px solid var(--border-color, #eee);
}
.search-input {
  flex: 1;
  font-size: 15px;
  color: var(--text-primary, #333);
  height: 30px;
}
.cancel-btn { font-size: 15px; color: var(--accent, #007AFF); margin-left: 10px; flex-shrink: 0; }
</style>
