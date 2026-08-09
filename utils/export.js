import { getAllRecords, getFavorites, getRecordsByTag, findByContents, insertRecord } from './db.js'
import { formatDate } from './utils.js'

function applySort(records) {
  const field = uni.getStorageSync('sortField') || 'created_at'
  const order = uni.getStorageSync('sortOrder') || 'desc'
  if (field === 'length') {
    records.sort((a, b) => {
      const diff = (a.content || '').length - (b.content || '').length
      return order === 'desc' ? -diff : diff
    })
  } else if (order === 'asc') {
    records.sort((a, b) => new Date(a.created_at) - new Date(b.created_at))
  }
  return records
}

async function importRecords(records) {
  const contents = records.map(r => r.content).filter(Boolean)
  if (contents.length === 0) return 0
  const existingSet = await findByContents(contents)
  let imported = 0
  for (const r of records) {
    if (!r.content) continue
    if (existingSet.has((r.content || '').trim())) continue
    await insertRecord(r.content, {
      title: r.title || '',
      isPinned: r.is_pinned ? 1 : 0,
      isFavorite: r.is_favorite ? 1 : 0,
      createdAt: r.created_at
    })
    imported++
  }
  return imported
}

export async function exportTxt(scope = 'all', tagId = null) {
  let records = []
  if (tagId != null) {
    records = await getRecordsByTag(tagId, 0, 0)
  } else if (scope === 'all') {
    records = await getAllRecords()
  } else {
    records = await getFavorites()
  }
  if (records.length === 0) {
    uni.hideLoading()
    uni.showToast({ title: '没有可导出的记录', icon: 'none' })
    return
  }
  records = applySort(records)
  const lines = records.map(r => {
    const head = r.title ? `[${formatDate(r.created_at)}] ${r.title}` : `[${formatDate(r.created_at)}]`
    return head + '\n' + r.content
  })
  const content = lines.join('\n\n')
  uni.hideLoading()
  // #ifdef APP-PLUS
  plus.share.sendWithSystem({ type: 'text', content }, () => {}, () => {})
  // #endif
  // #ifndef APP-PLUS
  uni.showToast({ title: '仅支持 App 端', icon: 'none' })
  // #endif
}

export async function exportJson(scope = 'all', tagId = null) {
  let records = []
  if (tagId != null) {
    records = await getRecordsByTag(tagId, 0, 0)
  } else if (scope === 'all') {
    records = await getAllRecords()
  } else {
    records = await getFavorites()
  }
  if (records.length === 0) {
    uni.hideLoading()
    uni.showToast({ title: '没有可导出的记录', icon: 'none' })
    return
  }
  records = applySort(records)
  const exportData = records.map(r => ({
    title: r.title || '',
    content: r.content,
    is_pinned: r.is_pinned,
    is_favorite: r.is_favorite,
    created_at: r.created_at
  }))
  const content = JSON.stringify(exportData, null, 2)
  const filename = 'clipboard_backup.json'
  // #ifdef APP-PLUS
  uni.hideLoading()
  plus.io.requestFileSystem(plus.io.PRIVATE_DOC, fs => {
    fs.root.getFile(filename, { create: true }, fileEntry => {
      fileEntry.createWriter(writer => {
        writer.onwrite = () => {
          const nativePath = plus.io.convertLocalFileSystemURL('_doc/' + filename)
          plus.runtime.openFile(nativePath, () => {
            plus.share.sendWithSystem({ type: 'text', content }, () => {}, () => {})
          })
        }
        writer.onerror = () => {
          plus.share.sendWithSystem({ type: 'text', content }, () => {}, () => {})
        }
        writer.write(content)
      }, () => {
        plus.share.sendWithSystem({ type: 'text', content }, () => {}, () => {})
      })
    }, () => {
      plus.share.sendWithSystem({ type: 'text', content }, () => {}, () => {})
    })
  }, () => {
    plus.share.sendWithSystem({ type: 'text', content }, () => {}, () => {})
  })
  // #endif
  // #ifndef APP-PLUS
  uni.hideLoading()
  uni.showToast({ title: '仅支持 App 端', icon: 'none' })
  // #endif
}

export function importJson(filePath) {
  return new Promise((resolve, reject) => {
    // #ifdef APP-PLUS
    plus.io.resolveLocalFileSystemURL(filePath, entry => {
      entry.file(file => {
        const reader = new plus.io.FileReader()
        reader.onloadend = function (e) {
          try {
            const records = JSON.parse(e.target.result)
            if (!Array.isArray(records)) {
              reject(new Error('invalid format'))
              return
            }
            importRecords(records).then(resolve, reject)
          } catch (e2) {
            reject(e2)
          }
        }
        reader.onerror = function () {
          reject(new Error('read error'))
        }
        reader.readAsText(file, 'utf-8')
      }, function () {
        reject(new Error('file access error'))
      })
    }, function () {
      reject(new Error('file not found'))
    })
    // #endif
    // #ifndef APP-PLUS
    reject(new Error('not supported'))
    // #endif
  })
}

export function openFilePicker() {
  return new Promise(resolve => {
    // #ifdef APP-PLUS
    plus.io.chooseFile({
      title: '选择 JSON 备份文件',
      fileExtensions: ['json']
    }, result => {
      const path = typeof result === 'string' ? result : (result && result.files && result.files[0]) || null
      resolve(path)
    }, () => resolve(null))
    // #endif
    // #ifndef APP-PLUS
    uni.showToast({ title: '仅支持 App 端', icon: 'none' })
    resolve(null)
    // #endif
  })
}
