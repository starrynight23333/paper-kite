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

export function truncate(text, maxLen = 100) {
  if (!text) return ''
  return text.replace(/\n/g, ' ').slice(0, maxLen)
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

export function highlightText(text, keyword) {
  if (!keyword || !text) return text
  const escaped = keyword.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  const reg = new RegExp(`(${escaped})`, 'gi')
  return text.replace(reg, '<span class="highlight">$1</span>')
}
