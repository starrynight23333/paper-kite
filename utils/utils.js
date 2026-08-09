export function formatTime(isoStr) {
  if (!isoStr) return ''
  const d = new Date(isoStr)
  const now = new Date()
  const today = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  const yesterday = new Date(today.getTime() - 86400000)
  const target = new Date(d.getFullYear(), d.getMonth(), d.getDate())

  const time = `${pad(d.getHours())}:${pad(d.getMinutes())}`
  if (target.getTime() === today.getTime()) return `今天 ${time}`
  if (target.getTime() === yesterday.getTime()) return `昨天 ${time}`
  if (d.getFullYear() === now.getFullYear()) {
    return `${d.getMonth() + 1}月${d.getDate()}日 ${time}`
  }
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日`
}

export function formatDate(isoStr) {
  if (!isoStr) return ''
  const d = new Date(isoStr)
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

function pad(n) {
  return n < 10 ? '0' + n : '' + n
}

export function getDateLabel(isoStr) {
  if (!isoStr) return '更早'
  const d = new Date(isoStr)
  const now = new Date()
  const today = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  const yesterday = new Date(today.getTime() - 86400000)
  const target = new Date(d.getFullYear(), d.getMonth(), d.getDate())
  if (target.getTime() === today.getTime()) return '今天'
  if (target.getTime() === yesterday.getTime()) return '昨天'
  return '更早'
}

export function groupByDate(records) {
  const groups = {}
  for (const r of records) {
    const label = getDateLabel(r.created_at)
    if (!groups[label]) groups[label] = []
    groups[label].push(r)
  }
  return ['今天', '昨天', '更早'].filter(k => groups[k] && groups[k].length > 0).map(k => ({
    label: k,
    items: groups[k]
  }))
}

export function debounce(fn, delay = 300) {
  let timer = null
  return function (...args) {
    if (timer) clearTimeout(timer)
    timer = setTimeout(() => fn.apply(this, args), delay)
  }
}

function escapeHtml(str) {
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

export function highlightText(text, keyword) {
  if (!keyword || !text) return escapeHtml(text || '')
  const safeText = escapeHtml(text)
  const safeKw = escapeHtml(keyword)
  const escaped = safeKw.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  const reg = new RegExp(`(${escaped})`, 'gi')
  return safeText.replace(reg, '<span class="highlight">$1</span>')
}

export function confirmAsync(title, content, confirmColor = '#FF3B30') {
  return new Promise(resolve => {
    uni.showModal({ title, content, confirmColor, success: resolve })
  })
}

const URL_RE = /https?:\/\/[^\s<>"'{}|\\^`[\]]+|www\.[^\s<>"'{}|\\^`[\]]+\.\w{2,}[^\s<>"'{}|\\^`[\]]*/gi

export function parseLinks(text) {
  if (!text) return [{ type: 'text', text: '' }]
  // 重置 lastIndex：常量正则有 g 标志，exec 多次调用会残留上次位置
  URL_RE.lastIndex = 0
  const segments = []
  let lastIdx = 0
  let match
  while ((match = URL_RE.exec(text)) !== null) {
    if (match.index > lastIdx) {
      segments.push({ type: 'text', text: text.slice(lastIdx, match.index) })
    }
    segments.push({ type: 'url', text: match[0] })
    lastIdx = URL_RE.lastIndex
  }
  if (lastIdx < text.length) {
    segments.push({ type: 'text', text: text.slice(lastIdx) })
  }
  if (segments.length === 0) {
    segments.push({ type: 'text', text })
  }
  return segments
}

export function openURL(url) {
  const href = /^https?:\/\//i.test(url) ? url : 'https://' + url
  // #ifdef APP-PLUS
  plus.runtime.openURL(href)
  // #endif
  // #ifndef APP-PLUS
  uni.setClipboardData({ data: href })
  uni.showToast({ title: '链接已复制', icon: 'none' })
  // #endif
}
