import { DEFAULT_MONITOR, DEFAULT_INTERVAL } from './constants.js'

class ClipboardMonitor {
  constructor() {
    this.lastContent = ''
    this.timerId = null
    this.running = false
    this.interval = DEFAULT_INTERVAL
    this._selfCopyFlag = false
    this._callback = null
  }

  _readInterval() {
    const stored = uni.getStorageSync('monitorInterval')
    return stored || DEFAULT_INTERVAL
  }

  _isEnabled() {
    const stored = uni.getStorageSync('autoMonitor')
    return stored !== undefined ? stored : DEFAULT_MONITOR
  }

  start(onNewContent) {
    this._callback = onNewContent
    if (!this._isEnabled()) return
    if (this.running) return
    this.running = true
    this.loop()
  }

  resume() {
    if (this.running) return
    if (!this._callback) return
    if (!this._isEnabled()) return
    this.running = true
    this.loop()
  }

  loop() {
    if (!this.running) return
    const interval = this._readInterval()
    this.timerId = setTimeout(async () => {
      if (!this.running) return
      try {
        const res = await uni.getClipboardData()
        const content = (res && res.data) ? res.data : ''
        if (content && content !== this.lastContent) {
          const prevContent = this.lastContent
          this.lastContent = content
          if (this._selfCopyFlag) {
            this._selfCopyFlag = false
            this.loop()
            return
          }
          if (typeof content === 'string' && content.trim()) {
            if (this._callback) {
              this._callback({ content, prevContent })
            }
          }
        }
      } catch (_) {}
      this.loop()
    }, interval)
  }

  markSelfCopy() {
    this._selfCopyFlag = true
    setTimeout(() => { this._selfCopyFlag = false }, 300)
  }

  pause() {
    if (this.timerId) {
      clearTimeout(this.timerId)
      this.timerId = null
    }
    this.running = false
  }

  stop() {
    this.pause()
    this._callback = null
  }

  restart() {
    const cb = this._callback
    this.pause()
    this.interval = this._readInterval()
    if (cb) {
      this.start(cb)
    }
  }

  get isRunning() {
    return this.running
  }
}

const monitor = new ClipboardMonitor()
export default monitor
