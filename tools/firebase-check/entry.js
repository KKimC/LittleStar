import { initializeApp } from 'firebase/app'
import {
  initializeAuth,
  GoogleAuthProvider,
  inMemoryPersistence,
  browserPopupRedirectResolver,
  signInWithPopup,
  signInAnonymously,
  connectAuthEmulator,
  signOut,
} from 'firebase/auth'
import {
  initializeFirestore,
  connectFirestoreEmulator,
  collection,
  doc,
  query,
  where,
  orderBy,
  getDocsFromServer,
  setDoc,
  writeBatch,
} from 'firebase/firestore'
import {
  getStorage,
  connectStorageEmulator,
  ref,
  uploadBytes,
  getBytes,
  getDownloadURL,
  deleteObject,
  getMetadata,
} from 'firebase/storage'
const { run, live, settings } = TEST_FLAGS
const app = initializeApp(settings, 'ls-sync-' + run)
const auth = initializeAuth(app, {
  persistence: inMemoryPersistence,
  popupRedirectResolver: browserPopupRedirectResolver,
})
const db = initializeFirestore(app, { experimentalForceLongPolling: true })
const storage = getStorage(app)
storage.maxOperationRetryTime = 12000
storage.maxUploadRetryTime = 18000
if (!live) {
  connectAuthEmulator(auth, 'http://127.0.0.1:19099', { disableWarnings: true })
  connectFirestoreEmulator(db, '127.0.0.1', 18080)
  connectStorageEmulator(storage, '127.0.0.1', 19199)
}
const el = (id) => document.getElementById(id)
el('mode').textContent = live ? '운영 Firebase  ·  ' + settings.projectId : '로컬 Firebase  ·  리허설'
const button = el('go')
const status = (t) => {
  el('status').textContent = t
}
const permitted = new Set([
  'directories',
  'sheets',
  'pages',
  'recordings',
  'lessons',
  'goals',
  'sessions',
  'plans',
  'ink',
  'devices',
  'pageVersions',
  'conflicts',
  'practicePosition',
  'exercises',
  'backups',
])
const documents = new Map(),
  files = new Map(),
  groups = new Set()
const counts = { uploads: 0, writes: 0, reads: 0, downloads: 0 }
const assert = (ok, code = 'test/invalid') => {
  if (!ok) throw { code }
}
// Exercise the fallback in the local rehearsal. In production prefer the Web SDK.
let useFileLink = !live
let uid,
  active = false,
  lastError = '',
  completed = 0
const ws = new WebSocket('ws://localhost:18262/events')
const send = (obj) => ws.send(JSON.stringify(obj))
const code = (e) =>
  String(e.code || e.name || 'unknown')
    .replace(/[^a-zA-Z0-9_./-]/g, '')
    .slice(0, 80)
const group = (name) => {
  assert(permitted.has(name))
  groups.add(name)
  return collection(db, 'users', uid, 'qa_' + run + '_' + name + '_v3')
}
const blob = (path) => {
  assert(/^users\/test\/v3\/(recordings|pages|ink|pageVersions|backups)\/[a-f0-9-]+\.(dat|m4a|img|zip)$/.test(path))
  const [folder, name] = path.slice('users/test/v3/'.length).split('/')
  return ref(storage, 'users/' + uid + '/v3/' + folder + '/qa_' + run + '_' + name)
}
const stat = () => {
  el('counts').textContent =
    '문서 저장 ' + counts.writes + '건   ·   파일 전송 ' + (counts.uploads + counts.downloads) + '건'
}
async function handle(input) {
  assert(input.run === run && active && auth.currentUser?.uid === uid)
  const { op, path, collection: name, id, fields, since } = input
  switch (op) {
    case 'pull': {
      const rows = []
      const snapshot = await getDocsFromServer(
        query(group(name), where('updatedAt', '>', since), orderBy('updatedAt')),
      )
      for (const item of snapshot.docs) {
        assert(documents.has(item.ref.path), 'test/unexpected-id')
        rows.push({ id: item.id, fields: item.data() })
      }
      counts.reads += rows.length
      return { rows }
    }
    case 'put': {
      assert(/^(daily|[a-f0-9-]{36})$/.test(id))
      if (fields.storagePath) assert(files.has(blob(fields.storagePath).fullPath))
      const target = doc(group(name), id)
      documents.set(target.path, target)
      await setDoc(target, fields, { merge: true })
      counts.writes++
      return {}
    }
    case 'upload': {
      const target = blob(path)
      const data = Uint8Array.from(atob(input.content), (c) => c.charCodeAt(0))
      assert(data.length > 0 && data.length <= 32000)
      files.set(target.fullPath, target)
      await uploadBytes(target, data, {
        contentType: path.endsWith('img')
          ? 'image/png'
          : path.endsWith('m4a')
            ? 'audio/wav'
            : 'application/octet-stream',
      })
      counts.uploads++
      return {}
    }
    case 'remove': {
      const target = blob(path)
      assert(files.has(target.fullPath) && path.startsWith('users/test/v3/backups/'))
      await deleteObject(target)
      return {}
    }
    case 'download': {
      const target = blob(path)
      assert(files.has(target.fullPath))
      if (!useFileLink) {
        try {
          const result = await getBytes(target)
          assert(result.byteLength > 0 && result.byteLength <= 32000)
          counts.downloads++
          return { content: btoa(String.fromCharCode(...new Uint8Array(result))) }
        } catch (e) {
          // Preserve real permission errors. Only retry a timed-out browser transfer.
          if (e.code !== 'storage/retry-limit-exceeded') throw e
          useFileLink = true
          send({ kind: 'error', code: 'storage/retry-limit-exceeded/file-link-retry' })
        }
      }
      return { fileLink: await getDownloadURL(target) }
    }
    default:
      throw { code: 'test/unsupported' }
  }
}
async function clean(success) {
  status('이번 검사에서 만든 파일과 문서를 정리하고 있어요.')
  const errors = []
  if (documents.size) {
    try {
      const batch = writeBatch(db)
      for (const target of documents.values()) batch.delete(target)
      await batch.commit()
      for (const name of groups) assert((await getDocsFromServer(group(name))).empty, 'test/docs-left')
    } catch (e) {
      errors.push(code(e))
    }
  }
  for (const target of files.values()) {
    try {
      await deleteObject(target).catch((e) => {
        if (e.code !== 'storage/object-not-found') throw e
      })
      try {
        await getMetadata(target)
        errors.push('test/file-left')
      } catch (e) {
        if (e.code !== 'storage/object-not-found') throw e
      }
    } catch (e) {
      errors.push(code(e))
    }
  }
  const cleaned = errors.length === 0
  const passed = success && cleaned && counts.writes >= 20 && counts.downloads >= 9
  if (!cleaned) {
    reportError(errors[0])
    status('테스트 자료 정리가 남았어요. ' + errors[0])
    button.textContent = '테스트 자료 정리 재시도'
    button.disabled = false
    button.onclick = () => {
      button.disabled = true
      clean(success)
    }
  } else {
    await signOut(auth)
    active = false
    status(
      passed
        ? '동기화 4단계 통과 · 테스트 자료 삭제 확인'
        : '검사 중단 · ' + (lastError || '전송 결과 확인 필요') + ' · 테스트 자료 정리 완료',
    )
    button.disabled = true
    button.textContent = passed ? '검사 완료' : '검사 중단'
    el('hint').textContent = '이제 이 탭을 닫아도 됩니다.'
  }
  send({ kind: 'done', passed, clean: cleaned, ...counts })
}
const reportError = (c) => {
  lastError = c
  send({ kind: 'error', code: c })
}
ws.onmessage = async (event) => {
  const msg = JSON.parse(event.data)
  if (msg.kind === 'stage') {
    completed = msg.step - 1
    document
      .querySelectorAll('li')
      .forEach((row, i) => (row.className = i < completed ? 'done' : i === completed ? 'current' : ''))
    status(msg.step + ' / 4 단계 검사 중')
  } else if (msg.kind === 'request') {
    try {
      const result = await handle(msg.input)
      stat()
      if (result.fileLink) send({ kind: 'file', id: msg.id, link: result.fileLink })
      else send({ kind: 'reply', id: msg.id, body: { ok: true, ...result } })
    } catch (e) {
      const c = code(e)
      reportError(c)
      send({ kind: 'reply', id: msg.id, body: { ok: false, error: c } })
    }
  } else if (msg.kind === 'fileResult') {
    if (msg.ok) counts.downloads++
    else lastError = 'test/fixture-read'
    stat()
  } else if (msg.kind === 'clean') {
    if (msg.success) document.querySelectorAll('li').forEach((row) => (row.className = 'done'))
    await clean(msg.success)
  }
}
ws.onclose = () => {
  if (active || !button.disabled) {
    status('검사 연결이 닫혔어요. 진행 상태를 확인해 주세요.')
    button.disabled = true
  }
}
window.onbeforeunload = (e) => {
  if (active) {
    e.preventDefault()
    e.returnValue = true
  }
}
button.onclick = async () => {
  button.disabled = true
  status('Google 계정 확인 중')
  try {
    const cred = live ? await signInWithPopup(auth, new GoogleAuthProvider()) : await signInAnonymously(auth)
    uid = cred.user.uid
    active = true
    button.textContent = '검사 진행 중'
    el('hint').textContent = '자료가 정리될 때까지 이 탭을 열어 두세요.'
    status('테스트 기기를 연결하고 있어요.')
    send({ kind: 'begin' })
  } catch (e) {
    const c = code(e)
    reportError(c)
    status('로그인을 완료하지 못했어요. ' + c)
    el('hint').textContent = '팝업이 열리지 않으면 PC Chrome에서 http://localhost:18262/ 를 열어 주세요.'
    button.disabled = false
  }
}
ws.onopen = () => {
  button.disabled = false
  button.textContent = live ? 'Google 로그인 후 검사 시작' : '로컬 리허설 시작'
  status(live ? 'Google 로그인 대기 중' : '로컬 환경 연결 완료')
  if (!live) button.click()
}
