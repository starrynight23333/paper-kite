export default {
  data() {
    return {
      editMode: false,
      selectedIds: []
    }
  },
  methods: {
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
    }
  }
}
