import monitor from './clipboard.js'

export async function copyToClipboard(content) {
  try {
    monitor.markSelfCopy()
    await uni.setClipboardData({ data: content })
    uni.showToast({ title: '已复制', icon: 'success', duration: 1500 })
  } catch (e) {
    uni.showToast({ title: '复制失败', icon: 'none', duration: 1500 })
  }
}
