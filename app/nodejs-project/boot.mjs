// Polyfills für nodejs-mobile (Node 18, ohne ICU). Müssen VOR Baileys laufen → dynamischer Import.
import { webcrypto } from 'node:crypto'
import { isUtf8 } from 'node:buffer'

// 1) Node 18: globalThis.crypto fehlt ohne --experimental-global-webcrypto
if (!globalThis.crypto) globalThis.crypto = webcrypto

// 2) Ohne ICU wirft new TextDecoder('utf-8', { fatal: true }) ERR_NO_ICU.
//    Ersatz: fatal selbst prüfen (nur UTF-8 relevant).
try { new TextDecoder('utf-8', { fatal: true }) } catch (e) {
  if (e.code === 'ERR_NO_ICU') {
    const Native = globalThis.TextDecoder
    globalThis.TextDecoder = class TextDecoder extends Native {
      #fatal
      constructor(label = 'utf-8', opts = {}) {
        super(label, { ...opts, fatal: false })
        this.#fatal = !!opts.fatal
      }
      get fatal() { return this.#fatal }
      decode(input, opts) {
        if (this.#fatal && input != null && /utf-?8/i.test(this.encoding)) {
          const u8 = ArrayBuffer.isView(input) ? new Uint8Array(input.buffer, input.byteOffset, input.byteLength) : new Uint8Array(input)
          if (!isUtf8(u8)) { const err = new TypeError('The encoded data was not valid for encoding utf-8'); err.code = 'ERR_ENCODING_INVALID_ENCODED_DATA'; throw err }
        }
        return super.decode(input, opts)
      }
    }
    console.log('[WA] Polyfill: TextDecoder(fatal) ohne ICU aktiv')
  }
}

// 3) os.tmpdir(): Android-App-Prozesse gelten als "secure" → Node ignoriert TMPDIR und nimmt /tmp (gibt es nicht).
//    Baileys verschlüsselt Medien über tmpdir() → eigenen Ordner setzen und für ESM-Importe synchronisieren.
{
  const os = (await import('node:os')).default
  const fs = (await import('node:fs')).default
  const path = (await import('node:path')).default
  const { syncBuiltinESMExports } = await import('node:module')
  const dir = path.join(process.argv[2] || path.resolve('data'), 'tmp')
  fs.mkdirSync(dir, { recursive: true })
  os.tmpdir = () => dir
  syncBuiltinESMExports()
}

// 4) Netz: Node 18 probiert IPv6/IPv4 nicht parallel. Bei kaputtem IPv6 (im Test-WLAN beobachtet) hängt der
//    WebSocket-Handshake bis zum Timeout (408). → Happy Eyeballs an + IPv4 zuerst.
{
  const net = (await import('node:net')).default
  const dns = (await import('node:dns')).default
  if (typeof net.setDefaultAutoSelectFamily === 'function') net.setDefaultAutoSelectFamily(true)
  dns.setDefaultResultOrder('ipv4first')
}

await import('./main.js')
