// Loopback-only. The AVDs send synthetic SyncStore operations, never a sign-in credential.
const net = require('node:net'),
  http = require('node:http'),
  fs = require('node:fs')
const { execFile, execFileSync } = require('node:child_process'),
  { randomBytes } = require('node:crypto')
const { WebSocketServer } = require('ws'),
  esbuild = require('esbuild')
// Without --live all SDK traffic stays in the local Firebase Emulator Suite.
const live = process.argv[2] === '--live'
const config = JSON.parse(fs.readFileSync('app/google-services.json', 'utf8'))
const client = config.client.find(
  (c) => c.client_info.android_client_info.package_name === 'com.example.littlestar',
)
const project = config.project_info.project_id
if (live && project !== process.env.LITTLESTAR_QA_PROJECT) throw Error('Check LITTLESTAR_QA_PROJECT')
const settings = live
  ? {
      apiKey: client.api_key[0].current_key,
      projectId: project,
      authDomain: project + '.firebaseapp.com',
      storageBucket: config.project_info.storage_bucket,
      appId: client.client_info.mobilesdk_app_id,
    }
  : {
      apiKey: 'local-only',
      projectId: 'demo-littlestar',
      authDomain: 'demo-littlestar.firebaseapp.com',
      storageBucket: 'demo-littlestar.appspot.com',
      appId: '1:123456789:android:0000000000000000',
    }
const key = randomBytes(16).toString('hex')
const local = 'http://localhost:18262'
const flags = { live, run: key, settings }
const script = esbuild.buildSync({
  entryPoints: [__dirname + '/entry.js'],
  bundle: true,
  write: false,
  minify: true,
  define: { TEST_FLAGS: JSON.stringify(flags) },
}).outputFiles[0].contents
const html = fs.readFileSync(__dirname + '/check.html')
const web = http.createServer((req, res) => {
  if (
    req.headers.host !== 'localhost:18262' ||
    !['/', '/client.js'].includes(req.url) ||
    req.method !== 'GET'
  ) {
    res.writeHead(404).end()
    return
  }
  res.setHeader('Content-Type', req.url === '/' ? 'text/html; charset=utf-8' : 'application/javascript')
  res.setHeader('Cache-Control', 'no-store')
  res.setHeader('Referrer-Policy', 'no-referrer')
  res.setHeader('X-Frame-Options', 'DENY')
  res.setHeader('X-Content-Type-Options', 'nosniff')
  res.end(req.url === '/' ? html : script)
})
const wss = new WebSocketServer({
  server: web,
  path: '/events',
  maxPayload: 200000,
  verifyClient: ({ origin, req }) => origin === local && req.headers.host === 'localhost:18262',
})
const events = new Map()
let browser = null,
  next = 0,
  running = false,
  ended = false
const report = (...data) => console.log(new Date().toISOString(), ...data)
const cmd = (obj) => browser?.send(JSON.stringify(obj))
const avds = ['emulator-5560', 'emulator-5562']
const names = ['LSPhone', 'LSTablet']
function stop() {
  if (process.argv.includes('--close-avds')) {
    for (const [i, id] of avds.entries())
      try {
        if (adb(id, 'emu', 'avd', 'name').split(/\s+/)[0] === names[i]) adb(id, 'emu', 'kill')
      } catch {}
  } else {
    for (const id of avds)
      try {
        adb(id, 'reverse', '--remove', 'tcp:18261')
      } catch {}
  }
  process.exit(0)
}
function adb(id, ...args) {
  return execFileSync('adb', ['-s', id, ...args], { encoding: 'utf8', windowsHide: true, timeout: 15000 })
}
function checkAvds() {
  for (const [i, id] of avds.entries()) {
    if (adb(id, 'emu', 'avd', 'name').split(/\s+/)[0] !== names[i]) throw Error('Wrong AVD')
    if (adb(id, 'shell', 'getprop', 'sys.boot_completed').trim() !== '1') throw Error('AVD still booting')
    adb(id, 'reverse', 'tcp:18261', 'tcp:18261')
  }
}
function run(step) {
  if (step === 5) {
    cmd({ kind: 'clean', success: true })
    return
  }
  const serial = avds[(step - 1) % 2]
  cmd({ kind: 'stage', step })
  report('start', step, serial)
  const args = [
    '-s',
    serial,
    'shell',
    'am',
    'instrument',
    '-w',
    '-e',
    'studyStep',
    String(step),
    '-e',
    'studyPair',
    key,
    '-e',
    'studyTransport',
    'browser',
    '-e',
    'class',
    'com.example.littlestar.StudyExchangeTest',
    'com.example.littlestar.test/androidx.test.runner.AndroidJUnitRunner',
  ]
  execFile('adb', args, { windowsHide: true, timeout: 240000 }, (error, stdout) => {
    const result = !error && /OK \(1 test\)/.test(stdout)
    report('result', step, result ? 'PASS' : 'FAIL')
    if (!result) {
      report(
        'Trace',
        stdout
          .split('\n')
          .filter((x) => x.includes('com.example.littlestar.') || x.includes('Exception:'))
          .slice(0, 6)
          .join('\n')
          .slice(0, 500),
      )
      cmd({ kind: 'clean', success: false })
      return
    }
    run(step + 1)
  })
}
// A signed link is valid only for a synthetic file requested by this run's AVD.
// Never log the link or forward it to Android. Account credentials stay in the browser.
async function readFixture(path, link) {
  const host = live ? 'https://firebasestorage.googleapis.com' : 'http://127.0.0.1:19199'
  const url = new URL(link)
  const prefix = '/v0/b/' + encodeURIComponent(settings.storageBucket) + '/o/'
  const [, folder, name] =
    /^users\/test\/v3\/(pages|recordings|ink|pageVersions|backups)\/([a-f0-9-]+\.(?:img|dat|m4a|zip))$/.exec(path) || []
  const object = decodeURIComponent(url.pathname.slice(prefix.length))
  const uid = object.split('/')[1]
  if (
    !folder || !uid || !/^[\w-]+$/.test(uid) ||
    url.origin !== host || url.username || url.password || url.hash ||
    !url.pathname.startsWith(prefix) ||
    object !== 'users/' + uid + '/v3/' + folder + '/qa_' + key + '_' + name ||
    url.searchParams.size !== 2 || url.searchParams.get('alt') !== 'media' ||
    !url.searchParams.get('token')
  ) throw Error()
  const response = await fetch(url, { redirect: 'error', signal: AbortSignal.timeout(15000) })
  if (!response.ok || Number(response.headers.get('content-length')) > 32000) throw Error()
  const chunks = []
  let size = 0
  for await (const chunk of response.body) {
    size += chunk.length
    if (size > 32000) throw Error()
    chunks.push(chunk)
  }
  if (!size) throw Error()
  return Buffer.concat(chunks).toString('base64')
}
const relay = net.createServer((socket) => {
  socket.on('error', () => {})
  socket.setTimeout(65000, () => socket.destroy())
  let data = '',
    done = false
  socket.setEncoding('utf8')
  socket.on('data', (chunk) => {
    if (done) return
    data += chunk
    if (data.length > 64000) {
      socket.destroy()
      return
    }
    if (!data.includes('\n')) return
    done = true
    try {
      const input = JSON.parse(data)
      if (
        !browser ||
        !running ||
        ended ||
        input.run !== key ||
        !['download', 'pull', 'upload', 'put', 'remove'].includes(input.op)
      )
        throw Error()
      const id = ++next
      events.set(id, { socket, download: input.op === 'download' ? input.path : null })
      socket.on('close', () => events.delete(id))
      cmd({ kind: 'request', id, input })
    } catch {
      socket.destroy()
    }
  })
})
wss.on('connection', (ws) => {
  if (running) {
    ws.close()
    return
  }
  ws.on('close', () => {
    if (browser === ws) browser = null
  })
  ws.on('message', async (buf) => {
    try {
      const msg = JSON.parse(buf)
      if (msg.kind === 'begin' && !running) {
        running = true
        browser = ws
        for (const peer of wss.clients) if (peer !== ws) peer.close()
        checkAvds()
        report('authorized', live ? 'production' : 'local')
        run(1)
      } else if (msg.kind === 'file' && ws === browser && !ended) {
        const pending = events.get(msg.id)
        if (!pending?.download) return
        events.delete(msg.id)
        let body
        try {
          body = { ok: true, content: await readFixture(pending.download, msg.link) }
        } catch {
          body = { ok: false, error: 'test/fixture-read' }
        }
        report('fixture download', body.ok ? 'OK' : 'FAIL')
        cmd({ kind: 'fileResult', ok: body.ok })
        pending.socket.end(JSON.stringify(body) + '\n')
      } else if (msg.kind === 'reply' && ws === browser) {
        const sock = events.get(msg.id)?.socket
        if (!sock) return
        if (!msg.body.ok) report('firebase error', String(msg.body.error).slice(0, 90))
        sock.end(JSON.stringify(msg.body) + '\n')
        events.delete(msg.id)
      } else if (msg.kind === 'done' && ws === browser) {
        ended = true
        report(
          'END',
          msg.passed ? 'PASS' : 'FAIL',
          'writes',
          Number(msg.writes),
          'reads',
          Number(msg.reads),
          'uploads',
          Number(msg.uploads),
          'downloads',
          Number(msg.downloads),
          'cleanup',
          msg.clean ? 'OK' : 'INCOMPLETE',
        )
        if (msg.clean) {
          setTimeout(stop, 1800)
        }
      } else if (msg.kind === 'error')
        report(
          'check',
          String(msg.code)
            .replace(/[^a-zA-Z0-9_./-]/g, '')
            .slice(0, 90),
        )
    } catch {
      if (ws === browser) cmd({ kind: 'clean', success: false })
    }
  })
})
checkAvds()
relay.listen(18261, '127.0.0.1')
web.listen(18262, '127.0.0.1', () => report('Ready', local, live ? 'production' : 'local'))
setTimeout(
  () => {
    if (!running || !browser || ended) stop()
  },
  2 * 60 * 60 * 1000,
)
