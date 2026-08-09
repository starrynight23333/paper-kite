/**
 * 统一日志模块
 * - error 独立缓冲（100 条），不会被 info 冲掉
 * - info/warn 共享缓冲（200 条），记录关键生命周期事件
 * - debug 仅输出到 console，不写缓冲（给高频事件用）
 */

const MAX_INFO = 200
const MAX_ERROR = 100

const infoRing = []
const errorRing = []
let infoCursor = 0
let errorCursor = 0

function now() {
  // 使用本地时间，避免 UTC 时间与用户预期不符（中国 UTC+8 差 8 小时）
  const d = new Date()
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ` +
    `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}.${String(d.getMilliseconds()).padStart(3, '0')}`
}

function push(ring, cursorFn, max, entry) {
  ring[cursorFn()] = entry
  return (cursorFn() + 1) % max
}

function fmt(entry) {
  let line = `[${entry.time}] [${entry.level.toUpperCase()}] [${entry.module}] ${entry.message}`
  if (entry.data != null) {
    try { line += ' ' + JSON.stringify(entry.data) } catch (_) { line += ' ' + String(entry.data) }
  }
  return line
}

function snapshot(ring, cursor, max, n) {
  const result = []
  for (let i = 0; i < max && result.length < n; i++) {
    const idx = (cursor - 1 - i + max) % max
    if (ring[idx]) result.unshift(ring[idx])
  }
  return result
}

export const logger = {
  /** 仅控制台，不写缓冲。给高频事件用（剪贴板捕获等） */
  debug(module, message, data) {
    console.log(fmt({ time: now(), level: 'debug', module, message, data }))
  },

  /** 重要生命周期事件，写入缓冲 */
  info(module, message, data) {
    const e = { time: now(), level: 'info', module, message, data: data !== undefined ? data : null }
    infoCursor = push(infoRing, () => infoCursor, MAX_INFO, e)
    console.log(fmt(e))
  },

  warn(module, message, data) {
    const e = { time: now(), level: 'warn', module, message, data: data !== undefined ? data : null }
    infoCursor = push(infoRing, () => infoCursor, MAX_INFO, e)
    console.warn(fmt(e))
  },

  /**
   * 错误日志独立缓冲，高频 info 不会冲掉 error。
   */
  error(module, message, data) {
    const e = { time: now(), level: 'error', module, message, data: data !== undefined ? data : null }
    errorCursor = push(errorRing, () => errorCursor, MAX_ERROR, e)
    infoCursor = push(infoRing, () => infoCursor, MAX_INFO, e)
    console.error(fmt(e))
  },

  /**
   * 导出所有日志，error 排在最前面，info/warn 在后。
   */
  dumpAll() {
    const errors = snapshot(errorRing, errorCursor, MAX_ERROR, MAX_ERROR)
    const infos = snapshot(infoRing, infoCursor, MAX_INFO, MAX_INFO)
    const lines = []
    if (errors.length > 0) {
      lines.push(`=== 错误日志 (${errors.length} 条) ===`)
      lines.push(...errors.map(fmt))
    }
    if (infos.length > 0) {
      if (lines.length) lines.push('')
      lines.push(`=== 运行日志 (${infos.length} 条) ===`)
      lines.push(...infos.map(fmt))
    }
    return lines.join('\n')
  },

  /** 仅导出错误日志 */
  dumpErrors() {
    const errors = snapshot(errorRing, errorCursor, MAX_ERROR, MAX_ERROR)
    if (errors.length === 0) return ''
    return `=== 错误日志 (${errors.length} 条) ===\n` + errors.map(fmt).join('\n')
  },

  /** 返回最近 N 条 info/warn/error，按时间正序 */
  getRecent(n = 50) {
    return snapshot(infoRing, infoCursor, MAX_INFO, n)
  }
}

export default logger
