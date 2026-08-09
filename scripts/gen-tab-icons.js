// Generate 48x48 tab bar PNG icons for uni-app
const zlib = require('zlib')
const fs = require('fs')
const path = require('path')

const W = 48, H = 48
const GRAY = 0x999999ff   // unselected: #999
const BLUE = 0x007affff   // selected: #007AFF

function makePNG(pixels) {
  const stride = W * 4 + 1
  const raw = Buffer.alloc(H * stride)
  for (let y = 0; y < H; y++) {
    raw[y * stride] = 0
    for (let x = 0; x < W; x++) {
      const v = pixels[y * W + x] || 0
      const off = y * stride + 1 + x * 4
      raw[off] = (v >> 24) & 0xff
      raw[off + 1] = (v >> 16) & 0xff
      raw[off + 2] = (v >> 8) & 0xff
      raw[off + 3] = v & 0xff
    }
  }
  return raw
}

function crc32(buf) {
  let c = 0xffffffff
  for (let i = 0; i < buf.length; i++) {
    c ^= buf[i]
    for (let j = 0; j < 8; j++) c = (c >>> 1) ^ (c & 1 ? 0xedb88320 : 0)
  }
  return (c ^ 0xffffffff) >>> 0
}

function chunk(type, data) {
  const combo = Buffer.concat([Buffer.from(type), data])
  const len = Buffer.alloc(4)
  len.writeUInt32BE(data.length)
  const crcBuf = Buffer.alloc(4)
  crcBuf.writeUInt32BE(crc32(combo))
  return Buffer.concat([len, combo, crcBuf])
}

function writePNG(filepath, color) {
  const pixels = new Uint32Array(W * H)

  // --- Clipboard icon ---
  function drawRect(x1, y1, x2, y2) {
    for (let y = Math.max(0, y1); y < Math.min(H, y2); y++)
      for (let x = Math.max(0, x1); x < Math.min(W, x2); x++)
        if (x >= 0 && x < W && y >= 0 && y < H) pixels[y * W + x] = color
  }

  function drawClipboard() {
    // clipboard body
    drawRect(8, 10, 40, 38)   // outer rect
    // erase
    for (let y = 11; y < 37; y++)
      for (let x = 10; x < 38; x++)
        pixels[y * W + x] = 0
    drawRect(9, 10, 39, 38)   // 1px border
    for (let y = 11; y < 37; y++)
      for (let x = 10; x < 38; x++)
        pixels[y * W + x] = 0
    // clipboard top clip
    drawRect(17, 5, 31, 14)
    for (let y = 6; y < 13; y++)
      for (let x = 18; x < 30; x++)
        pixels[y * W + x] = 0
    // lines
    drawRect(14, 14, 34, 15)
    drawRect(14, 16, 34, 17)
    drawRect(14, 18, 28, 19)
    // lines inside
    drawRect(14, 20, 34, 22)
    drawRect(14, 24, 34, 26)
    drawRect(14, 28, 30, 30)
    // rounded corners — keep it simple
  }

  function drawGear() {
    const cx = 24, cy = 24
    // outer circle
    for (let y = 0; y < H; y++) {
      for (let x = 0; x < W; x++) {
        const dx = x - cx, dy = y - cy
        const d = Math.sqrt(dx * dx + dy * dy)
        // ring
        if (d >= 17 && d <= 21) pixels[y * W + x] = color
        // inner hub
        if (d >= 5 && d <= 8) pixels[y * W + x] = color
        // spokes
        const angle = Math.atan2(dy, dx)
        const a6 = Math.PI / 3
        for (let s = 0; s < 6; s++) {
          const sa = s * a6 - 0.2
          const ea = s * a6 + 0.2
          if (angle >= sa && angle <= ea && d >= 9 && d <= 20) {
            pixels[y * W + x] = color
          }
        }
      }
    }
  }

  const isGear = filepath.includes('settings')
  if (isGear) drawGear()
  else drawClipboard()

  const raw = makePNG(pixels)
  const deflated = zlib.deflateSync(raw)

  const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10])
  const ihdr = Buffer.alloc(13)
  ihdr.writeUInt32BE(W, 0)
  ihdr.writeUInt32BE(H, 4)
  ihdr.writeUInt8(8, 8)   // bit depth
  ihdr.writeUInt8(6, 9)   // RGBA
  ihdr.writeUInt8(0, 10)
  ihdr.writeUInt8(0, 11)
  ihdr.writeUInt8(0, 12)

  const png = Buffer.concat([
    sig,
    chunk('IHDR', ihdr),
    chunk('IDAT', deflated),
    chunk('IEND', Buffer.alloc(0)),
  ])

  fs.writeFileSync(filepath, png)
  console.log('Created:', filepath)
}

const staticDir = path.resolve(__dirname, '..', 'static')
writePNG(path.join(staticDir, 'tab-home.png'), GRAY)
writePNG(path.join(staticDir, 'tab-home-active.png'), BLUE)
writePNG(path.join(staticDir, 'tab-settings.png'), GRAY)
writePNG(path.join(staticDir, 'tab-settings-active.png'), BLUE)
