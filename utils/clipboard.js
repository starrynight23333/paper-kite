import { DEFAULT_MONITOR, DEFAULT_INTERVAL } from './constants.js'
import logger from './logger.js'

class ClipboardMonitor {
  constructor() {
    this.lastContent = ''
    this.timerId = null
    this.running = false
    this.interval = DEFAULT_INTERVAL
    this._selfCopyFlag = false
    this._callback = null
    this._wl = null
    this.lastCheckTime = 0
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
    this._startWakelock()
    this.loop()
    logger.info('monitor', 'Started', { interval: this._readInterval() })
  }

  resume() {
    if (this.running) return
    if (!this._callback) return
    if (!this._isEnabled()) return
    this.running = true
    this._startWakelock()
    this.loop()
    logger.info('monitor', 'Resumed', { interval: this._readInterval() })
  }

  _startWakelock() {
    try {
      // #ifdef APP-PLUS
      if (this._wl) return
      const PowerManager = plus.android.importClass('android.os.PowerManager')
      const Context = plus.android.importClass('android.content.Context')
      const main = plus.android.runtimeMainActivity()
      const pm = main.getSystemService(Context.POWER_SERVICE)
      // PARTIAL_WAKE_LOCK：保持 CPU 运行但不强制屏幕常亮，比 setWakelock 省电
      this._wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, 'clipboard:monitor')
      this._wl.acquire()
      // #endif
    } catch (_) {}
  }

  _stopWakelock() {
    try {
      // #ifdef APP-PLUS
      if (this._wl) {
        this._wl.release()
        this._wl = null
      }
      // #endif
    } catch (_) {}
  }

  loop() {
    if (!this.running) return
    // 清除已有定时器，防止 resume/restart 时重复创建
    if (this.timerId) { clearInterval(this.timerId); this.timerId = null }
    const interval = this._readInterval()

    // 立即执行首次检查，不等定时器（选 5 分钟间隔时不至于等 5 分钟）
    this._doCheck()

    this.timerId = setInterval(() => {
      if (!this.running) return
      this._doCheck()
    }, interval)
  }

  async _doCheck() {
    try {
      this.lastCheckTime = Date.now()
      const res = await uni.getClipboardData()
      const content = (res && res.data) ? res.data : ''
      if (content && content !== this.lastContent) {
        if (this._selfCopyFlag) {
          this._selfCopyFlag = false
          this.lastContent = content
          return
        }
        if (typeof content === 'string' && content.trim()) {
          if (this._callback) {
            try {
              await this._callback({ content })
            } catch (_) {
              // 回调失败不更新 lastContent，下次轮询可重试
              return
            }
          }
        }
        this.lastContent = content
      }
    } catch (_) {
      // 静默忽略单次失败，setInterval 会继续
    }
  }

  markSelfCopy() {
    this._selfCopyFlag = true
    setTimeout(() => { this._selfCopyFlag = false }, 300)
  }

  pause() {
    if (this.timerId) {
      clearInterval(this.timerId)
      this.timerId = null
    }
    this.running = false
    this._stopWakelock()
    logger.info('monitor', 'Paused')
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

  getStatus() {
    return {
      running: this.running,
      enabled: this._isEnabled(),
      hasCallback: !!this._callback,
      lastCheckTime: this.lastCheckTime,
      interval: this._readInterval()
    }
  }
}

const monitor = new ClipboardMonitor()
export default monitor
