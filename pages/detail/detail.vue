<template>
  <view class="page">
    <view class="editor-toolbar" v-if="editing">
      <view class="icon icon-undo" @click="undo" style="font-size:20px;padding:8px;color:var(--text-secondary,#666)"></view>
      <view class="icon icon-redo" @click="redo" style="font-size:20px;padding:8px;color:var(--text-secondary,#666)"></view>
      <view style="flex:1"></view>
      <view class="icon icon-new" @click="newNote" style="font-size:20px;padding:8px;color:var(--accent,#007AFF)"></view>
      <view class="icon icon-check" @click="doSave" style="font-size:20px;padding:8px;color:var(--accent,#007AFF)"></view>
    </view>

    <!-- 预览模式 -->
    <view class="content-wrap" v-if="!editing && !isNew" @tap="startEdit">
      <view class="content-scroll">
        <text class="content-title" v-if="record.title">{{ record.title }}</text>
        <text class="content-text">{{ record.content }}</text>
        <view class="detail-tags" v-if="(record._tags || []).length > 0">
          <text class="detail-tag" v-for="tag in (record._tags || [])" :key="tag.id">{{ tag.name }}</text>
        </view>
      </view>
      <view class="preview-actions">
        <view class="preview-btn" @tap.stop="doCopy">
          <view class="icon icon-copy" style="font-size:18px;margin-bottom:2px;color:var(--accent,#007AFF)"></view>
          <text class="preview-btn-text">复制</text>
        </view>
        <view class="preview-btn" @tap.stop="openTagPicker">
          <view class="icon icon-tag" style="font-size:18px;margin-bottom:2px;color:var(--text-secondary,#666)"></view>
          <text class="preview-btn-text">标签</text>
        </view>
        <view class="preview-btn primary" @tap.stop="startEdit">
          <view class="icon icon-edit" style="font-size:18px;margin-bottom:2px;color:#fff"></view>
          <text class="preview-btn-text" style="color:#fff">编辑</text>
        </view>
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
  </view>
</template>

<script>
import { getRecordById, insertRecord, updateRecordContent, findByContent, bumpRecordTime, getRecordTags, setRecordTags } from '@/utils/db.js'
import { copyToClipboard } from '@/utils/clipboard-utils.js'
import logger from '@/utils/logger.js'
import tagPickerMixin from '@/mixins/tagPicker.js'

export default {
  mixins: [tagPickerMixin],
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
  onBackPress() {
    // 编辑状态下有未保存内容时二次确认
    if (this.editing && this.editText && this.editText !== this.record.content) {
      uni.showModal({
        title: '提示',
        content: '当前编辑内容尚未保存，确定要返回吗？',
        confirmText: '确定返回',
        cancelText: '继续编辑',
        success: (res) => {
          if (res.confirm) {
            uni.navigateBack()
          }
        }
      })
      return true // 阻止默认返回
    }
    return false // 允许返回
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
          // 加载标签
          this.loadTags()
          const recordTags = await getRecordTags(numId)
          this.record._tags = recordTags
        }
      } catch (e) {
        logger.error('detail', 'Load record error:', e)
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
    doCopy() {
      copyToClipboard(this.record.content || '')
    },
    async closeTagPicker(save) {
      if (save) {
        const orig = (this._sheetTagIdsOriginal || []).sort().join(',')
        const curr = [...this.sheetTagIds].sort().join(',')
        if (orig !== curr) {
          try {
            await setRecordTags(this.record.id, this.sheetTagIds)
            // 刷新当前记录的标签展示
            const recordTags = await getRecordTags(this.record.id)
            this.record._tags = recordTags
            // 通知首页缓存已脏，下次 onShow 会刷新标签
            getApp().globalData._indexDirty = true
            logger.info('detail', 'Tags updated', { id: this.record.id, count: this.sheetTagIds.length })
          } catch (e) {
            logger.error('detail', 'Update tags error:', e)
            uni.showToast({ title: '操作失败', icon: 'none' })
          }
        }
      }
      this.showTagPicker = false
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
      if (this.editText && this.editText !== this.record.content) {
        uni.showModal({
          title: '提示',
          content: '当前编辑内容尚未保存，确定要新建吗？',
          confirmText: '确定新建',
          cancelText: '继续编辑',
          success: (res) => {
            if (res.confirm) {
              this.editTitle = ''
              this.editText = ''
              this.undoStack = []
              this.redoStack = []
              this._lastUndoText = ''
              this.record = {}
            }
          }
        })
      } else {
        this.editTitle = ''
        this.editText = ''
        this.undoStack = []
        this.redoStack = []
        this._lastUndoText = ''
        this.record = {}
      }
    },
    async doSave() {
      if (!this.editText.trim()) {
        uni.showToast({ title: '内容不能为空', icon: 'none' })
        return
      }
      try {
        if (this.record.id) {
          await updateRecordContent(this.record.id, this.editText, this.editTitle)
          logger.info('detail', 'Record updated', { id: this.record.id, len: this.editText.length })
          this.record.title = this.editTitle
          this.record.content = this.editText
        } else {
          // 去重：已有相同内容则刷新时间，不重复创建
          const exist = await findByContent(this.editText)
          if (exist) {
            await bumpRecordTime(exist.id)
            // 重新加载完整记录（含标签）用于预览展示
            const full = await getRecordById(exist.id)
            if (full) {
              this.record = full
              const recordTags = await getRecordTags(exist.id)
              this.record._tags = recordTags
            }
            logger.info('detail', 'Duplicate bumped via editor', { id: exist.id })
            uni.showToast({ title: '已有相同内容，已移至顶部', icon: 'none' })
          } else {
            const newId = await insertRecord(this.editText, { title: this.editTitle })
            logger.info('detail', 'New record created', { id: newId, len: this.editText.length })
            this.record.id = newId
            this.record.title = this.editTitle
            this.record.content = this.editText
            uni.showToast({ title: '已保存', icon: 'success' })
          }
        }
        this.editing = false
        this.isNew = false
        // 通知首页/收藏页缓存已脏，下次 onShow 会重载
        getApp().globalData._indexDirty = true
        getApp().globalData._favDirty = true
      } catch (e) {
        logger.error('detail', 'Save error:', e)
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
.preview-actions {
  display: flex; gap: 12px; padding: 12px 16px 20px;
  border-top: 1px solid var(--divider-color, #f0f0f0);
}
.preview-btn {
  flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center;
  padding: 10px; border-radius: var(--radius-md, 8px);
  background: var(--bg-primary, #f5f5f5); border: 1px solid var(--border-color, #eee);
}
.preview-btn.primary { background: var(--accent, #007AFF); border-color: var(--accent, #007AFF); }
.preview-btn:active { opacity: 0.7; }
.preview-btn-text { font-size: 12px; color: var(--text-secondary, #666); }
.detail-tags { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 16px; padding-top: 12px; border-top: 1px solid var(--divider-color, #f0f0f0); }
.detail-tag {
  font-size: 11px; color: var(--text-secondary, #999); background: var(--bg-primary, #f5f5f5);
  border: 1px solid var(--border-color, #eee); padding: 2px 10px; border-radius: 10px;
}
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
