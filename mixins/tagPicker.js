import { getTags, createTag, getRecordTags } from '@/utils/db.js'
import logger from '@/utils/logger.js'

// 标签面板公共逻辑，4 个页面（首页/收藏/搜索/详情）复用。
// 各页面自行实现 closeTagPicker() 因为原地更新目标不同。
export default {
  data() {
    return {
      tags: [],
      showTagPicker: false,
      sheetTagIds: [],
      _sheetTagIdsOriginal: [],
      _returnToPicker: false
    }
  },
  methods: {
    async loadTags() {
      try { this.tags = await getTags() } catch (e) { this.tags = []; logger.error('tagPicker', 'Load tags error:', e) }
    },

    /** 返回当前待打标签的记录 ID，优先 sheetItem 其次 record */
    _tagTargetId() {
      return (this.sheetItem && this.sheetItem.id)
        || (this.record && this.record.id)
        || 0
    },

    /**
     * 打开标签面板。item 可选：
     * - 收藏/搜索传记录对象 → 用 item.id
     * - 详情/首页不传 → 用 this.record 或 this.sheetItem
     */
    async openTagPicker(item) {
      // @tap 事件对象无 id，过滤掉
      if (item && item.id != null) this.sheetItem = item
      const recordId = this._tagTargetId()
      if (!recordId) return
      try {
        const recordTags = await getRecordTags(recordId)
        this.sheetTagIds = recordTags.map(t => t.id)
      } catch (_) {
        this.sheetTagIds = []
      }
      this._sheetTagIdsOriginal = [...this.sheetTagIds]
      this.showTagPicker = true
    },

    toggleRecordTagLocal(tagId) {
      const idx = this.sheetTagIds.indexOf(tagId)
      if (idx > -1) { this.sheetTagIds.splice(idx, 1) }
      else { this.sheetTagIds.push(tagId) }
    },

    createTagFromPicker() {
      this._returnToPicker = true
      this.showTagPicker = false
      this.createTag()
    },

    createTag() {
      // 首页从 + 菜单发起时需要关闭菜单
      if (this.showCreate !== undefined) this.showCreate = false
      uni.showModal({
        title: '新建标签',
        editable: true,
        placeholderText: '输入标签名称',
        success: async (res) => {
          if (res.confirm && res.content && res.content.trim()) {
            try {
              await createTag(res.content.trim())
              await this.loadTags()
              logger.info('tagPicker', 'Tag created', { name: res.content.trim() })
              uni.showToast({ title: '标签已创建', icon: 'success' })
              if (this._returnToPicker) {
                this._returnToPicker = false
                const recordId = this._tagTargetId()
                const recordTags = await getRecordTags(recordId)
                this.sheetTagIds = recordTags.map(t => t.id)
                this._sheetTagIdsOriginal = [...this.sheetTagIds]
                this.showTagPicker = true
              }
            } catch (e) {
              logger.error('tagPicker', 'Create tag error:', e)
              uni.showToast({ title: '创建失败', icon: 'none' })
            }
          } else {
            this._returnToPicker = false
          }
        }
      })
    }
  }
}
