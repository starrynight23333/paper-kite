<template>
  <view class="page">
    <view class="editor-toolbar" v-if="editing">
      <text class="tool-btn" @click="undo">&#x21A9;</text>
      <text class="tool-btn" @click="redo">&#x21AA;</text>
      <view style="flex:1"></view>
      <text class="tool-btn new" @click="newNote">+</text>
      <text class="tool-btn save" @click="doSave">&#x2713;</text>
    </view>

    <!-- 预览模式 -->
    <view class="content-wrap" v-if="!editing && !isNew" @tap="startEdit">
      <view class="content-scroll">
        <text class="content-title" v-if="record.title">{{ record.title }}</text>
        <text class="content-text">{{ record.content }}</text>
      </view>
    </view>

    <!-- 编辑模式 -->
    <view class="editor-wrap" v-if="editing || isNew">
      <view class="title-bar">
        <input
          class="title-input"
          v-model="editTitle"
          placeholder="标题"
          :maxlength="100"
        />
      </view>
      <view class="body-area">
        <textarea
          class="edit-textarea"
          v-model="editText"
          placeholder="正文..."
          :maxlength="-1"
          :focus="editing || isNew"
          @input="onTextInput"
        />
      </view>
    </view>
  </view>
</template>

<script>
import { getRecordById, insertRecord, updateRecordContent } from '@/utils/db.js'

export default {
  data() {
    return {
      record: {},
      editing: false,
      editTitle: '',
      editText: '',
      isNew: false,
      undoStack: [],
      redoStack: [],
      _lastUndoText: '',
      _undoDebounce: null
    }
  },
  onLoad(options) {
      if (options.mode === 'new') {
        this.isNew = true
        this.editing = true
      } else if (options.id && options.id !== 'undefined') {
        this.loadRecord(options.id, options.edit === '1')
      }
  },
  methods: {
    async loadRecord(id, editMode = false) {
      try {
        const numId = parseInt(id)
        if (isNaN(numId)) return
        const r = await getRecordById(numId)
        if (r) {
          this.record = r
          this.editing = editMode
          this.editTitle = r.title || ''
          this.editText = r.content || ''
          this._lastUndoText = r.content || ''
        }
      } catch (e) {
        console.error('Load record error:', e)
      }
    },
    startEdit() {
      this.editing = true
      this.editTitle = this.record.title || ''
      this.editText = this.record.content || ''
      this._lastUndoText = this.editText
      this.undoStack = []
      this.redoStack = []
    },
    onTextInput() {
      if (this._undoDebounce) clearTimeout(this._undoDebounce)
      this._undoDebounce = setTimeout(() => {
        if (this.editText !== this._lastUndoText) {
          this.undoStack.push(this._lastUndoText)
          if (this.undoStack.length > 100) this.undoStack.shift()
          this.redoStack = []
          this._lastUndoText = this.editText
        }
      }, 500)
    },
    undo() {
      if (this.undoStack.length === 0) return
      this.redoStack.push(this.editText)
      this.editText = this.undoStack.pop()
      this._lastUndoText = this.editText
    },
    redo() {
      if (this.redoStack.length === 0) return
      this.undoStack.push(this.editText)
      this.editText = this.redoStack.pop()
      this._lastUndoText = this.editText
    },
    newNote() {
      this.editTitle = ''
      this.editText = ''
      this.undoStack = []
      this.redoStack = []
      this._lastUndoText = ''
      this.record = {}
    },
    async doSave() {
      if (!this.editText.trim()) {
        uni.showToast({ title: '内容不能为空', icon: 'none' })
        return
      }
      try {
        if (this.record.id) {
          await updateRecordContent(this.record.id, this.editText, this.editTitle)
          this.record.title = this.editTitle
          this.record.content = this.editText
        } else {
          const newId = await insertRecord(this.editText, { title: this.editTitle })
          this.record.id = newId
          this.record.title = this.editTitle
          this.record.content = this.editText
        }
        uni.showToast({ title: '已保存', icon: 'success' })
        this.editing = false
        this.isNew = false
      } catch (e) {
        console.error('Save error:', e)
        uni.showToast({ title: '保存失败', icon: 'none' })
      }
    }
  }
}
</script>

<style scoped>
.page { height: 100vh; background: var(--bg-primary, #f5f5f5); display: flex; flex-direction: column; }
.editor-toolbar {
  display: flex; align-items: center; padding: 8px 12px;
  background: var(--card-bg, #fff); border-bottom: 1px solid var(--border-color, #eee);
}
.tool-btn { font-size: 22px; padding: 4px 12px; color: var(--text-secondary, #666); }
.tool-btn:active { opacity: 0.5; }
.tool-btn.new { font-size: 24px; font-weight: bold; }
.tool-btn.save { color: var(--accent, #007AFF); font-weight: bold; }
.content-wrap { flex: 1; overflow-y: auto; background: var(--card-bg, #fff); }
.content-scroll { padding: 16px; }
.content-title {
  font-size: 20px; font-weight: bold; color: var(--text-primary, #333);
  line-height: 1.4; display: block; margin-bottom: 12px; padding-bottom: 12px;
  border-bottom: 1px solid var(--divider-color, #f0f0f0);
}
.content-text {
  font-size: 17px; color: var(--text-primary, #333); line-height: 1.8;
  white-space: pre-wrap; word-break: break-all;
}
.editor-wrap { flex: 1; display: flex; flex-direction: column; background: var(--card-bg, #fff); }
.title-bar { flex-shrink: 0; border-bottom: 1px solid var(--divider-color, #f0f0f0); }
.title-input {
  font-size: 20px; font-weight: bold; color: var(--text-primary, #333);
  padding: 16px 16px 12px; background: transparent; height: auto;
}
.body-area { flex: 1; overflow: hidden; }
.edit-textarea {
  width: 100%; height: 100%; font-size: 17px; color: var(--text-primary, #333);
  line-height: 1.8; padding: 16px; background: transparent; border: none;
  text-align: left; word-break: break-all;
}
</style>
