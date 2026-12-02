// WhatsApp-Remake Beta – Baileys-Backend.
// Läuft in nodejs-mobile (Node 18) im Android-Prozess ":node", aber auch am PC (zum Testen).
// argv[2] = Datenordner (auth/, media/, avatars/, outbox/, bridge.sock, events.log)
//
// Brücke: Unix-Socket <dataDir>/bridge.sock, zeilenweise JSON.
//   Befehle (App → Node):  {cmd:'pair'|'send_text'|'send_voice'|'download'|'avatars'|'ping'|'net'|'logout', ...}
//   Ereignisse (Node → App): {type:'state'|'pair_code'|'pair_error'|'chats'|'contacts'|'messages'|'lidmap'|'edit'|'media'|'media_error'|'avatar'|'ack'|'pong', ...}
import fs from 'node:fs'
import net from 'node:net'
import path from 'node:path'
import makeWASocket, {
  useMultiFileAuthState, DisconnectReason, Browsers, makeCacheableSignalKeyStore,
  downloadMediaMessage, jidNormalizedUser, BufferJSON, proto, generateMessageIDV2, fetchLatestBaileysVersion, ALL_WA_PATCH_NAMES,
} from 'baileys'
import P from 'pino'

const dataDir = process.argv[2] || path.resolve('data')
const AUTH = path.join(dataDir, 'auth')
const MEDIA = path.join(dataDir, 'media')
const AVA = path.join(dataDir, 'avatars')
const LOGF = path.join(dataDir, 'events.log')
const SOCK = path.join(dataDir, 'bridge.sock')
const TMP = path.join(dataDir, 'tmp')
for (const f of fs.existsSync(TMP) ? fs.readdirSync(TMP) : []) fs.rmSync(path.join(TMP, f), { force: true, recursive: true })
for (const d of [AUTH, MEDIA, AVA, TMP, path.join(dataDir, 'outbox')]) fs.mkdirSync(d, { recursive: true })
// Baileys verschlüsselt Medien über os.tmpdir(); auf Android gibt es kein /tmp
process.env.TMPDIR = TMP

// ---------- Log: logcat (stdout) + Datei (für die Auswertung nach dem Test ohne PC) ----------
let logWrites = 0
function log(...a) {
  const line = new Date().toISOString() + ' ' + a.map(x => typeof x === 'string' ? x : JSON.stringify(x)).join(' ')
  console.log('[WA]', line)
  try {
    if (++logWrites % 100 === 0 && fs.statSync(LOGF).size > 2_000_000) fs.renameSync(LOGF, LOGF + '.1')
    fs.appendFileSync(LOGF, line + '\n')
  } catch {}
}
const short = (jid) => jid ? '…' + String(jid).split('@')[0].slice(-4) + '@' + String(jid).split('@')[1] : '-'
const toNum = (x) => x == null ? 0 : (typeof x === 'object' && typeof x.toNumber === 'function') ? x.toNumber() : Number(x)
const sleep = (ms) => new Promise(r => setTimeout(r, ms))
const safeName = (s) => String(s).replace(/[^\w.-]/g, '_')
const logger = P({ level: 'warn' })

log('start', 'node', process.version, 'dataDir', dataDir)

// ---------- Brücke ----------
const clients = new Set()
let pending = []  // Ereignisse, solange kein Client verbunden ist
function emit(obj) {
  const line = JSON.stringify(obj) + '\n'
  if (!clients.size) { pending.push(line); if (pending.length > 3000) pending.shift(); return }
  for (const c of clients) c.write(line)
}
try { fs.unlinkSync(SOCK) } catch {}
net.createServer((c) => {
  clients.add(c)
  c.setEncoding('utf8')
  log('bridge: client verbunden')
  const old = pending; pending = []
  for (const l of old) c.write(l)
  c.write(JSON.stringify(stateMsg()) + '\n')
  let buf = ''
  c.on('data', (d) => {
    buf += d
    let i
    while ((i = buf.indexOf('\n')) >= 0) {
      const line = buf.slice(0, i); buf = buf.slice(i + 1)
      if (line.trim()) handleCmd(line)
    }
  })
  c.on('close', () => clients.delete(c))
  c.on('error', () => clients.delete(c))
}).listen(SOCK, () => log('bridge: lausche'))

// ---------- Zustand ----------
let sock = null
let state = 'idle'
let registered = false
let attempt = 0
let reconnectTimer = null
let pairPhone = null
let pairCodeSent = false
let waVersion = null
let lastState = {}
const localMedia = new Map()  // msgId -> lokaler Pfad (selbst gesendete Sprachnachrichten)
const lidCache = new Map()

function meInfo() {
  const u = sock?.user
  if (!u) return null
  return { pn: jidNormalizedUser(u.id), lid: u.lid ? jidNormalizedUser(u.lid) : null, name: u.name || null }
}
function stateMsg() { return { type: 'state', state, registered, me: meInfo(), ...lastState } }
function setState(s, extra = {}) {
  state = s; lastState = extra
  log('state', s, extra)
  emit(stateMsg())
}

// Ereignis-Handler nacheinander ausführen (Reihenfolge lidmap → contacts → chats → messages bleibt erhalten)
let chain = Promise.resolve()
const serial = (fn) => { chain = chain.then(fn).catch(e => log('handler-fehler', e?.stack || String(e))); return chain }

// creds.update serialisiert speichern (schneller 515-Neustart darf keine Schreibvorgänge überlappen)
let credsChain = Promise.resolve()

async function wipeAuth() {
  await credsChain
  fs.rmSync(AUTH, { recursive: true, force: true })
  fs.mkdirSync(AUTH, { recursive: true })
  lidCache.clear()
}

// ---------- Verbindung ----------
async function start() {
  clearTimeout(reconnectTimer); reconnectTimer = null
  await credsChain
  const { state: auth, saveCreds } = await useMultiFileAuthState(AUTH)
  registered = !!auth.creds.registered
  if (!registered && !pairPhone) { setState('unpaired'); return }
  if (!waVersion) {
    try { waVersion = (await fetchLatestBaileysVersion()).version; log('WA-Version', waVersion.join('.')) } catch (e) { log('WA-Version nicht abrufbar', e.message) }
  }
  setState(registered ? 'connecting' : 'pairing', registered ? { attempt } : {})
  const s = makeWASocket({
    version: waVersion || undefined,
    logger,
    auth: { creds: auth.creds, keys: makeCacheableSignalKeyStore(auth.keys, logger) },
    browser: Browsers.macOS('Chrome'),
    printQRInTerminal: false,
    markOnlineOnConnect: false,
    syncFullHistory: true,
    generateHighQualityLinkPreview: false,
  })
  sock = s
  // Pin-/Archiv-Infos kommen als „bedingte“ chats.update. Der Baileys-Puffer hält sie zurück, bis der Chat im Puffer
  // auftaucht (bei uns nie) → direkt beim Entstehen abgreifen, bevor gepuffert wird.
  const origEmit = s.ev.emit.bind(s.ev)
  s.ev.emit = (name, data) => {
    if (name === 'chats.update' && Array.isArray(data)) {
      const l = data.filter(u => u?.conditional && ('pinned' in u || 'archived' in u)).map(u => {
        const o = { id: u.id }; if ('pinned' in u) o.pinned = u.pinned; if ('archived' in u) o.archived = u.archived; return o
      })
      if (l.length) serial(async () => emit({ type: 'chats', list: await mapChats(l) }))
    }
    return origEmit(name, data)
  }
  s.ev.on('creds.update', () => {
    credsChain = credsChain.then(() => saveCreds()).catch(e => log('saveCreds-fehler', e.message))
  })
  s.ev.on('connection.update', (u) => onConn(s, u).catch(e => log('conn-fehler', e?.stack || String(e))))
  s.ev.on('messaging-history.set', (h) => serial(() => onHistory(s, h)))
  s.ev.on('messages.upsert', (u) => serial(() => onUpsert(s, u)))
  s.ev.on('chats.upsert', (l) => serial(async () => emit({ type: 'chats', list: await mapChats(l) })))
  s.ev.on('chats.update', (l) => serial(async () => emit({ type: 'chats', list: await mapChats(l) })))
  s.ev.on('contacts.upsert', (l) => serial(async () => emit({ type: 'contacts', list: await mapContacts(l) })))
  s.ev.on('contacts.update', (l) => serial(async () => emit({ type: 'contacts', list: await mapContacts(l) })))
  // Zustell-/Lesestatus eigener Nachrichten → Haken
  s.ev.on('messages.update', (ups) => {
    const list = []
    for (const u of ups || []) {
      const st = u.update?.status
      if (u.key?.fromMe && u.key.id && st != null) list.push({ id: u.key.id, status: typeof st === 'number' ? st : (proto.WebMessageInfo.Status[st] ?? 0) })
    }
    if (list.length) emit({ type: 'status', list })
  })
  // Gruppen: Empfangsbestätigung pro Teilnehmer (zugestellt/gelesen) → „Gelesen von“
  s.ev.on('message-receipt.update', (ups) => serial(async () => {
    const list = []
    for (const u of ups || []) {
      const r = u.receipt || {}
      if (!u.key?.id || !r.userJid) continue
      list.push({ id: u.key.id, user: await canon(r.userJid), read: toNum(r.readTimestamp) || 0, delivered: toNum(r.receiptTimestamp) || 0 })
    }
    if (list.length) emit({ type: 'receipts', list })
  }))
  s.ev.on('presence.update', ({ id, presences }) => serial(async () => {
    const p = Object.values(presences || {})[0]
    if (!p || id.endsWith('@g.us')) return
    emit({ type: 'presence', jid: await canon(id), state: p.lastKnownPresence || null, lastSeen: p.lastSeen || null })
  }))
  s.ev.on('call', (calls) => serial(async () => {
    for (const c of calls || []) {
      if (c.isGroup) continue
      emit({ type: 'call', id: c.id, jid: await canon(c.from, c.callerPn), ts: Math.round(new Date(c.date || Date.now()).getTime() / 1000), status: c.status, video: !!c.isVideo })
      log('anruf', c.status)
    }
  }))
  s.ev.on('lid-mapping.update', (m) => serial(async () => {
    const lid = jidNormalizedUser(m.lid), pn = jidNormalizedUser(m.pn)
    lidCache.set(lid, pn)
    emit({ type: 'lidmap', pairs: [{ lid, pn }] })
  }))
}

function safeStart() {
  start().catch((e) => {
    log('start-fehler', e?.stack || String(e))
    sock = null
    if (registered) scheduleReconnect(-1)
    else setState('unpaired', { code: -1, msg: String(e?.message || e) })
  })
}

function scheduleReconnect(code) {
  attempt++
  const delay = Math.min(60_000, 2000 * 2 ** Math.min(attempt - 1, 5))  // 2, 4, 8, 16, 32, 60 s
  setState('closed', { code, retryInMs: delay, attempt })
  clearTimeout(reconnectTimer)
  reconnectTimer = setTimeout(safeStart, delay)
}

let afterOpenDone = false
async function onConn(s, u) {
  if (s !== sock) return
  const { connection, lastDisconnect, qr, isNewLogin } = u
  if (qr && !s.authState.creds.registered) {
    if (!pairPhone) { sock = null; s.end(undefined); setState('unpaired'); return }
    if (!pairCodeSent) {
      // erst JETZT (erstes qr-Ereignis = Socket bereit) den Code anfordern
      pairCodeSent = true
      try {
        const code = await s.requestPairingCode(pairPhone)
        log('Kopplungscode erzeugt')
        emit({ type: 'pair_code', code })
      } catch (e) {
        log('requestPairingCode fehlgeschlagen', e.message)
        emit({ type: 'pair_error', code: 0, msg: 'Could not request code: ' + e.message })
        pairPhone = null; pairCodeSent = false; sock = null
        try { s.end(undefined) } catch {}
        setState('unpaired')
      }
    }
  }
  if (isNewLogin) log('Kopplung bestätigt (isNewLogin) – warte auf 515-Neustart')
  if (connection === 'open') {
    attempt = 0; registered = true; pairPhone = null; pairCodeSent = false
    setState('open')
    if (!afterOpenDone) { afterOpenDone = true; setTimeout(() => fetchGroups().catch(e => log('gruppen-fehler', e.message)), 20_000) }
  }
  if (connection === 'close') {
    const code = lastDisconnect?.error?.output?.statusCode
    const msg = lastDisconnect?.error?.message
    log('getrennt', code, msg)
    sock = null
    if (code === DisconnectReason.restartRequired) { log('515 → sofort neuer Socket'); setState('connecting', { code }); setImmediate(safeStart); return }
    if (code === DisconnectReason.loggedOut) {
      await wipeAuth(); registered = false; pairPhone = null; pairCodeSent = false
      setState('loggedOut', { code, msg: 'Logged out from your phone – please link again' }); return
    }
    if (!s.authState.creds.registered) {
      // Kopplung gescheitert → NICHT automatisch neu versuchen, Fehler anzeigen
      const why = code === 428 ? 'WhatsApp closed the connection (428). Please request a new code.'
        : code === 408 ? 'Timed out (408) – the code was not entered in time.'
        : `Linking failed (${code ?? '?'}): ${msg || ''}`
      if (pairPhone || pairCodeSent) emit({ type: 'pair_error', code: code ?? 0, msg: why })
      pairPhone = null; pairCodeSent = false
      setState('unpaired', { code }); return
    }
    // 405 „Connection Failure“: im Nachttest nach Versionswechsel bei WhatsApp → Version neu holen (lief vorher 17 h im Kreis)
    if (code === 405) { log('405 → WA-Version wird neu geholt'); waVersion = null }
    if (code === 403) { setState('closed', { code, fatal: true, msg: 'WhatsApp refused the connection (403)' }); return }
    scheduleReconnect(code ?? 0)
  }
}

async function fetchGroups() {
  if (!sock || state !== 'open') return
  const all = await sock.groupFetchAllParticipating()
  const list = [], meta = []
  for (const g of Object.values(all)) {
    const members = []
    const admins = []
    for (const p of (g.participants || []).slice(0, 1024)) {
      const j = await canon(p.id, p.phoneNumber || p.jid)
      members.push(j)
      if (p.admin) admins.push(j)
    }
    list.push({ jid: g.id, name: g.subject || null, group: true, members })
    meta.push({ jid: g.id, desc: g.desc || null, admins, created: g.creation || 0 })
  }
  log('gruppen', list.length)
  emit({ type: 'chats', list })
  emit({ type: 'groupmeta', list: meta })
}

// ---------- LID → Telefonnummer ----------
async function canon(jid, alt) {
  if (!jid) return jid
  jid = jidNormalizedUser(jid)
  if (!jid.endsWith('@lid')) return jid
  if (alt && String(alt).endsWith('@s.whatsapp.net')) { const pn = jidNormalizedUser(alt); lidCache.set(jid, pn); return pn }
  if (lidCache.has(jid)) return lidCache.get(jid)
  const me = meInfo()
  if (me?.lid === jid) return me.pn
  let pn = null
  try { pn = await sock?.signalRepository?.lidMapping?.getPNForLID(jid) } catch {}
  if (pn) { pn = jidNormalizedUser(pn); lidCache.set(jid, pn); return pn }
  return jid
}
const skipJid = (j) => !j || j === 'status@broadcast' || j.endsWith('@broadcast') || j.endsWith('@newsletter')

async function mapChats(list) {
  const out = []
  for (const ch of list || []) {
    if (skipJid(ch.id)) continue
    const jid = await canon(ch.id, ch.pnJid)
    const o = { jid, group: jid.endsWith('@g.us') }
    if (ch.name) o.name = ch.name
    if (ch.conversationTimestamp != null) o.ts = toNum(ch.conversationTimestamp)
    if (ch.unreadCount != null) o.unread = Math.max(0, toNum(ch.unreadCount))
    if ('pinned' in ch) o.pinned = ch.pinned ? toNum(ch.pinned) : 0          // App-State: null = losgelöst
    if ('archived' in ch) o.archived = !!ch.archived
    out.push(o)
  }
  return out
}
async function mapContacts(list) {
  const out = [], pairs = []
  for (const c of list || []) {
    if (!c.id || skipJid(c.id)) continue
    let jid
    if (c.phoneNumber) {
      jid = jidNormalizedUser(c.phoneNumber)
      const lid = c.id.endsWith('@lid') ? jidNormalizedUser(c.id) : (c.lid ? jidNormalizedUser(c.lid) : null)
      if (lid) { lidCache.set(lid, jid); pairs.push({ lid, pn: jid }) }
    } else {
      jid = await canon(c.id)
      if (c.lid && jid.endsWith('@s.whatsapp.net')) { const lid = jidNormalizedUser(c.lid); lidCache.set(lid, jid); pairs.push({ lid, pn: jid }) }
    }
    const o = { jid }
    if (c.name) o.name = c.name
    if (c.notify) o.notify = c.notify
    if (c.verifiedName) o.verified = c.verifiedName
    out.push(o)
  }
  if (pairs.length) emit({ type: 'lidmap', pairs })
  return out
}

// ---------- Nachrichten ----------
function unwrap(c) {
  for (let i = 0; i < 6 && c; i++) {
    const inner = c.ephemeralMessage?.message || c.viewOnceMessage?.message || c.viewOnceMessageV2?.message
      || c.viewOnceMessageV2Extension?.message || c.documentWithCaptionMessage?.message || c.editedMessage?.message
      || c.deviceSentMessage?.message || c.botInvokeMessage?.message || c.lottieStickerMessage?.message
    if (!inner) break
    c = inner
  }
  return c || {}
}
const SKIP_TYPES = new Set(['protocolMessage', 'reactionMessage', 'encReactionMessage', 'pollUpdateMessage', 'keepInChatMessage',
  'pinInChatMessage', 'senderKeyDistributionMessage', 'messageContextInfo', 'call', 'encEventResponseMessage', 'secretEncryptedMessage'])
function describe(c) {
  const keys = Object.keys(c).filter(k => c[k] != null && k !== 'messageContextInfo' && k !== 'senderKeyDistributionMessage')
  if (!keys.length) return null
  const t = keys[0], v = c[t] || {}
  if (SKIP_TYPES.has(t)) return null
  switch (t) {
    case 'conversation': return { kind: 'text', text: c.conversation }
    case 'extendedTextMessage': return { kind: 'text', text: v.text }
    case 'imageMessage': return { kind: 'image', text: v.caption }
    case 'videoMessage': return { kind: v.gifPlayback ? 'gif' : 'video', text: v.caption, seconds: toNum(v.seconds) }
    case 'ptvMessage': return { kind: 'video', seconds: toNum(v.seconds) }
    case 'audioMessage': return { kind: v.ptt ? 'ptt' : 'audio', seconds: toNum(v.seconds) }
    case 'documentMessage': return { kind: 'document', text: v.fileName || v.title }
    case 'stickerMessage': return { kind: 'sticker' }
    case 'contactMessage': return { kind: 'contact', text: v.displayName }
    case 'contactsArrayMessage': return { kind: 'contact', text: v.displayName }
    case 'locationMessage': case 'liveLocationMessage': return { kind: 'location', text: v.name || v.address }
    case 'pollCreationMessage': case 'pollCreationMessageV2': case 'pollCreationMessageV3': return { kind: 'poll', text: v.name }
    case 'eventMessage': return { kind: 'other', text: v.name || 'Termin' }
    case 'buttonsResponseMessage': return { kind: 'text', text: v.selectedDisplayText }
    case 'listResponseMessage': return { kind: 'text', text: v.title }
    case 'templateButtonReplyMessage': return { kind: 'text', text: v.selectedDisplayText }
    default: return { kind: 'other', text: t.replace(/Message$/, '') }
  }
}

async function toOut(m, names) {
  const k = m.key
  if (!k?.remoteJid || !k.id || skipJid(k.remoteJid) || !m.message) return null
  const d = describe(unwrap(m.message))
  if (!d) return null
  const chat = await canon(k.remoteJid, k.remoteJidAlt)
  const group = chat.endsWith('@g.us')
  const sender = k.fromMe ? null : group ? await canon(k.participant || m.participant, k.participantAlt) : chat
  if (m.pushName && sender && !k.fromMe) names.set(sender, m.pushName)
  const o = { id: k.id, chat, fromMe: !!k.fromMe, sender, ts: toNum(m.messageTimestamp), kind: d.kind, text: d.text ?? null, seconds: d.seconds || 0 }
  if (k.fromMe && m.status != null) o.status = typeof m.status === 'number' ? m.status : (proto.WebMessageInfo.Status[m.status] ?? 0)
  if (d.kind === 'ptt' || d.kind === 'audio' || d.kind === 'image' || d.kind === 'sticker') {
    o.raw = JSON.stringify(m, BufferJSON.replacer)
    if (localMedia.has(k.id)) o.path = localMedia.get(k.id)
  }
  const mc = unwrap(m.message)
  const media = mc.imageMessage || mc.videoMessage
  const th = media?.jpegThumbnail
  if (th && th.length) o.thumb = Buffer.from(th.length != null && typeof th !== 'string' ? th : Buffer.from(th, 'base64')).toString('base64')
  const wf = mc.audioMessage?.waveform
  if (wf && wf.length) o.wave = Buffer.from(typeof wf === 'string' ? Buffer.from(wf, 'base64') : wf).toString('base64')
  const ci = Object.values(mc || {}).find(v => v && typeof v === 'object' && v.contextInfo?.stanzaId)?.contextInfo
  if (ci?.stanzaId) {
    const qd = ci.quotedMessage ? describe(unwrap(ci.quotedMessage)) : null
    const qs = ci.participant ? await canon(ci.participant) : null
    o.quote = { id: ci.stanzaId, sender: qs, fromMe: !!(qs && sock?.user?.id && jidNormalizedUser(sock.user.id) === qs), kind: qd?.kind || 'text', text: qd?.text ?? null }
  }
  if (m.reactions?.length) {
    const rs = []
    for (const r of m.reactions) {
      if (!r?.key) continue
      const who = r.key.fromMe ? 'me' : await canon(r.key.participant || r.key.remoteJid, r.key.participantAlt)
      rs.push({ id: k.id, sender: who, emoji: r.text || '', ts: toNum(r.senderTimestampMs) })
    }
    if (rs.length) o.reactions = rs
  }
  return o
}

async function toReaction(m, c) {
  const rm = c?.reactionMessage
  if (!rm?.key?.id) return null
  const k = m.key
  const chat = await canon(k.remoteJid, k.remoteJidAlt)
  const who = k.fromMe ? 'me' : chat.endsWith('@g.us') ? await canon(k.participant || m.participant, k.participantAlt) : chat
  return { id: rm.key.id, sender: who, emoji: rm.text || '', ts: toNum(rm.senderTimestampMs) || toNum(m.messageTimestamp) * 1000 }
}

// Status-Meldungen (status@broadcast) anderer Kontakte → Tab „Status“ (nur Liste, Ansehen kommt später)
async function toStory(m) {
  const k = m.key
  if (k?.remoteJid !== 'status@broadcast' || k.fromMe || !m.message || !k.participant) return null
  const d = describe(unwrap(m.message))
  if (!d) return null
  const ts = toNum(m.messageTimestamp)
  if (Date.now() / 1000 - ts > 86400) return null
  return { id: k.id, sender: await canon(k.participant, k.participantAlt), ts, kind: d.kind, text: d.text ?? null }
}
function emitNames(names) {
  if (names.size) emit({ type: 'contacts', list: [...names].map(([jid, notify]) => ({ jid, notify })) })
}

async function onHistory(s, { chats, contacts, messages, lidPnMappings, syncType, progress }) {
  if (lidPnMappings?.length) {
    const pairs = lidPnMappings.filter(x => x.lid && x.pn).map(x => ({ lid: jidNormalizedUser(x.lid), pn: jidNormalizedUser(x.pn) }))
    for (const p of pairs) lidCache.set(p.lid, p.pn)
    emit({ type: 'lidmap', pairs })
  }
  emit({ type: 'contacts', list: await mapContacts(contacts) })
  emit({ type: 'chats', list: await mapChats(chats) })
  const out = [], names = new Map()
  const stories = []
  for (const m of messages || []) {
    try {
      const o = await toOut(m, names); if (o) out.push(o)
      const st = await toStory(m); if (st) stories.push(st)
    } catch (e) { log('history-msg-fehler', e.message) }
  }
  emitNames(names)
  const reacts = out.flatMap(o => { const r = o.reactions || []; delete o.reactions; return r })
  for (const m of messages || []) { try { const r = await toReaction(m, m.message ? unwrap(m.message) : null); if (r) reacts.push(r) } catch {} }
  if (reacts.length) emit({ type: 'reactions', list: reacts })
  if (stories.length) emit({ type: 'stories', list: stories })
  for (let i = 0; i < out.length; i += 500) emit({ type: 'messages', live: false, list: out.slice(i, i + 500) })
  log(`history typ=${syncType} chats=${chats?.length} kontakte=${contacts?.length} msgs=${messages?.length}->${out.length} progress=${progress ?? '-'}`)
}

async function onUpsert(s, { messages, type }) {
  const live = type === 'notify'
  const out = [], names = new Map(), autoDl = []
  for (const m of messages || []) {
    const c = m.message ? unwrap(m.message) : null
    const pm = c?.protocolMessage
    if (pm?.key?.id) {
      if (pm.type === 0 || pm.type === 'REVOKE') emit({ type: 'edit', id: pm.key.id, deleted: true })
      else if (pm.editedMessage) {
        const d = describe(unwrap(pm.editedMessage))
        if (d?.text != null) emit({ type: 'edit', id: pm.key.id, text: d.text })
      }
      continue
    }
    const rc = await toReaction(m, c)
    if (rc) { emit({ type: 'reactions', list: [rc] }); log('reaktion', short(rc.sender)); continue }
    const st = await toStory(m)
    if (st) { emit({ type: 'stories', list: [st] }); continue }
    const o = await toOut(m, names)
    if (!o) continue
    out.push(o)
    log('nachricht', type, o.kind, o.fromMe ? 'raus' : 'rein', short(o.chat))
    if (o.reactions) { emit({ type: 'reactions', list: o.reactions }); delete o.reactions }
    if ((o.kind === 'ptt' || o.kind === 'audio' || o.kind === 'image' || o.kind === 'sticker') && !o.path && Date.now() / 1000 - o.ts < 3 * 86400) autoDl.push(m)
  }
  emitNames(names)
  if (out.length) emit({ type: 'messages', live, list: out })
  for (const m of autoDl) downloadAudio(m)  // nicht abwarten
}

const dlRunning = new Set()
async function downloadAudio(m) {
  const id = m.key.id
  const mc0 = unwrap(m.message || {})
  const isImg = !!mc0.imageMessage, isSticker = !!mc0.stickerMessage
  const f = path.join(MEDIA, safeName(id) + (isImg ? '.jpg' : isSticker ? '.webp' : '.ogg'))
  if (fs.existsSync(f) && fs.statSync(f).size > 0) { emit({ type: 'media', id, path: f }); return }
  if (dlRunning.has(id)) return
  dlRunning.add(id)
  try {
    let buf
    try {
      buf = await downloadMediaMessage(m, 'buffer', {}, { logger, reuploadRequest: sock?.updateMediaMessage })
    } catch (e) {
      // Baileys rc14 stößt den Re-Upload bei 403 nicht selbst an → von Hand
      log('download fehlgeschlagen', e?.output?.statusCode ?? e.message, '→ Re-Upload')
      if (!sock) throw e
      const fresh = await sock.updateMediaMessage(m)
      buf = await downloadMediaMessage(fresh, 'buffer', {})
    }
    fs.writeFileSync(f, buf)
    log(isImg ? 'bild geladen' : isSticker ? 'sticker geladen' : 'audio geladen', buf.length, 'B')
    emit({ type: 'media', id, path: f })
  } catch (e) {
    log('audio nicht ladbar', e.message)
    emit({ type: 'media_error', id, msg: String(e.message || e) })
  } finally { dlRunning.delete(id) }
}

// ---------- Profilbilder (nacheinander, gedrosselt) ----------
const avatarQueue = []
let avatarBusy = false
async function runAvatars() {
  if (avatarBusy) return
  avatarBusy = true
  try {
    while (avatarQueue.length && sock && state === 'open') {
      const jid = avatarQueue.shift()
      let p = null
      try {
        const url = await sock.profilePictureUrl(jid, 'preview')
        if (url) {
          const r = await fetch(url)
          if (r.ok) { p = path.join(AVA, safeName(jid) + '.jpg'); fs.writeFileSync(p, Buffer.from(await r.arrayBuffer())) }
        }
      } catch (e) {
        if (!/item-not-found|not-authorized|forbidden|404|401/i.test(e.message)) log('avatar-fehler', short(jid), e.message)
      }
      emit({ type: 'avatar', jid, path: p })
      await sleep(350)
    }
  } finally { avatarBusy = false }
}

// ---------- Befehle ----------
function requireOpen() { if (!sock || state !== 'open') throw new Error('not connected') }

const commands = {
  async pair({ phone }) {
    phone = String(phone || '').replace(/\D/g, '')
    if (phone.length < 8) throw new Error('invalid number')
    if (registered) throw new Error('already linked')
    if (sock) { const s = sock; sock = null; try { s.end(undefined) } catch {} }
    await wipeAuth()
    pairPhone = phone; pairCodeSent = false; attempt = 0
    log('Kopplung gestartet')
    safeStart()
  },
  async send_text({ jid, text, quoted, messageId }) {
    requireOpen()
    let opts
    if (quoted?.id) {
      const key = { remoteJid: jid, id: quoted.id, fromMe: !!quoted.fromMe }
      if (jid.endsWith('@g.us') && !quoted.fromMe && quoted.participant) key.participant = quoted.participant
      opts = { quoted: { key, message: { conversation: quoted.text || '' } } }
    }
    const r = await sock.sendMessage(jid, { text }, { ...(opts || {}), ...(messageId ? { messageId } : {}) })
    return { id: r?.key?.id }
  },
  async send_voice({ jid, path: p, seconds, waveform }) {
    requireOpen()
    const id = generateMessageIDV2(sock.user?.id)
    localMedia.set(id, p)
    const r = await sock.sendMessage(jid, {
      audio: fs.readFileSync(p), mimetype: 'audio/ogg; codecs=opus', ptt: true,
      seconds: Math.max(1, Math.round(seconds || 1)), waveform: new Uint8Array(waveform || []),
    }, { messageId: id })
    emit({ type: 'media', id: r?.key?.id || id, path: p })
    return { id: r?.key?.id }
  },
  async send_sticker({ jid, path: p, messageId }) {
    requireOpen()
    localMedia.set(messageId, p)
    const r = await sock.sendMessage(jid, { sticker: fs.readFileSync(p) }, { messageId })
    return { id: r?.key?.id }
  },
  async download({ raw }) {
    const m = proto.WebMessageInfo.fromObject(JSON.parse(raw, BufferJSON.reviver))
    downloadAudio(m)
  },
  async react({ jid, id, fromMe, participant, emoji }) {
    requireOpen()
    const key = { remoteJid: jid, id, fromMe: !!fromMe }
    if (participant && jid.endsWith('@g.us') && !fromMe) key.participant = participant
    await sock.sendMessage(jid, { react: { text: emoji || '', key } })
  },
  async avatars({ jids }) {
    for (const j of jids || []) if (!avatarQueue.includes(j)) avatarQueue.push(j)
    runAvatars()
  },
  async presence({ jid }) { if (sock && state === 'open' && jid) await sock.presenceSubscribe(jid) },
  // App-Status (angeheftet/archiviert) einmal komplett neu holen – lief beim Koppeln, wurde damals nicht gespeichert
  async resync_state() {
    requireOpen()
    await sock.authState.keys.set({ 'app-state-sync-version': Object.fromEntries(ALL_WA_PATCH_NAMES.map(n => [n, null])) })
    await sock.resyncAppState(ALL_WA_PATCH_NAMES, true)
    log('app-state neu geholt')
  },
  async ping() { wake('ping') },
  async net() { wake('net') },
  async logout() { if (sock) await sock.logout() },
}

// Wecker (Alarm/Netzwechsel): toten Socket erkennen, wartenden Reconnect vorziehen
function wake(why) {
  if (!registered) return emit({ type: 'pong', state })
  if (sock && state === 'open' && sock.ws && sock.ws.isOpen === false) {
    log(why, ': Socket tot → schließen')
    try { sock.end(new Error('socket tot')) } catch {}
  } else if (!sock && reconnectTimer) {
    log(why, ': Reconnect vorgezogen')
    clearTimeout(reconnectTimer); reconnectTimer = null
    safeStart()
  } else if (!sock && !reconnectTimer && state !== 'loggedOut') {
    log(why, ': kein Socket → starte')
    safeStart()
  }
  emit({ type: 'pong', state })
}

async function handleCmd(line) {
  let msg
  try { msg = JSON.parse(line) } catch { return log('bridge: kaputte Zeile') }
  const fn = commands[msg.cmd]
  if (msg.cmd !== 'ping') log('befehl', msg.cmd)
  try {
    if (!fn) throw new Error('unknown command ' + msg.cmd)
    const res = await fn(msg)
    if (msg.reqId) emit({ type: 'ack', reqId: msg.reqId, ok: true, ...(res || {}) })
  } catch (e) {
    log('befehl-fehler', msg.cmd, e.message)
    if (msg.reqId) emit({ type: 'ack', reqId: msg.reqId, ok: false, msg: String(e.message || e) })
    if (msg.cmd === 'pair') emit({ type: 'pair_error', code: 0, msg: String(e.message || e) })
  }
}

// ---------- Herzschlag ----------
setInterval(() => {
  const mu = process.memoryUsage()
  log('herzschlag', state, 'rss', Math.round(mu.rss / 1e6) + 'MB', 'heap', Math.round(mu.heapUsed / 1e6) + 'MB')
}, 10 * 60_000)

process.on('uncaughtException', (e) => log('uncaughtException', e?.stack || String(e)))
process.on('unhandledRejection', (e) => log('unhandledRejection', e?.stack || String(e)))

safeStart()
