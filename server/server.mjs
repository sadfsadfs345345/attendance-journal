#!/usr/bin/env node
/**
 * Простой сервер синхронизации журнала посещаемости.
 * Запуск: node server/server.mjs
 * Переменные окружения:
 *   PORT       — порт (по умолчанию 8787)
 *   DATA_FILE  — файл с данным (по умолчанию server/data/snapshots.json)
 *   SYNC_TOKEN — необязательный общий токен (заголовок X-Sync-Token)
 */
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createAuth } from './auth.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const DEFAULT_DATA_FILE = path.join(__dirname, 'data', 'snapshots.json');
const DEFAULT_AUTH_DB_FILE = path.join(__dirname, 'data', 'auth.sqlite');
const MAX_BODY_BYTES = 5 * 1024 * 1024;

export function createSyncServer({
  dataFile = process.env.DATA_FILE || DEFAULT_DATA_FILE,
  token = process.env.SYNC_TOKEN || '',
  authDbFile = process.env.AUTH_DB_FILE || DEFAULT_AUTH_DB_FILE,
  requireAuth = process.env.REQUIRE_AUTH !== '0',
  devOtp = process.env.DEV_OTP !== '0',
  bootstrapEmail = process.env.ADMIN_EMAIL || '',
  bootstrapPassword = process.env.ADMIN_PASSWORD || '',
} = {}) {
  const auth = createAuth({ dbFile: authDbFile, devOtp });
  auth.ensureBootstrap(bootstrapEmail, bootstrapPassword);
  let db = { groups: {} };
  if (fs.existsSync(dataFile)) {
    try {
      const parsed = JSON.parse(fs.readFileSync(dataFile, 'utf8'));
      if (parsed && typeof parsed === 'object' && parsed.groups) db = parsed;
    } catch {
      db = { groups: {} };
    }
  }

  function persist() {
    fs.mkdirSync(path.dirname(dataFile), { recursive: true });
    const tmp = dataFile + '.tmp';
    fs.writeFileSync(tmp, JSON.stringify(db, null, 2), 'utf8');
    fs.renameSync(tmp, dataFile);
  }

  function getGroup(id) {
    if (!db.groups[id]) db.groups[id] = { version: 0, backup: '' };
    return db.groups[id];
  }

  function sendText(res, code, text, version) {
    const body = Buffer.from(text || '', 'utf8');
    const headers = {
      'content-type': 'text/plain; charset=utf-8',
      'content-length': body.length,
    };
    if (version !== undefined) headers['x-snapshot-version'] = String(version);
    res.writeHead(code, headers);
    res.end(body);
  }

  const server = http.createServer((req, res) => {
    const url = new URL(req.url || '/', 'http://localhost');

    if (req.method === 'GET' && url.pathname === '/health') {
      res.writeHead(200, { 'content-type': 'application/json; charset=utf-8' });
      res.end(JSON.stringify({ ok: true }));
      return;
    }

    if (url.pathname.startsWith('/api/auth/')) {
      auth.handle(req, res, url).catch(() => {
        if (!res.writableEnded) sendText(res, 500, 'auth error');
      });
      return;
    }

    if (token && req.headers['x-sync-token'] !== token) {
      sendText(res, 401, 'invalid sync token');
      return;
    }

    const match = url.pathname.match(/^\/api\/groups\/([^/]+)\/snapshot$/);
    if (!match) {
      sendText(res, 404, 'not found');
      return;
    }

    let groupId;
    try {
      groupId = decodeURIComponent(match[1]);
    } catch {
      sendText(res, 400, 'bad group id');
      return;
    }

    const user = auth.authenticate(req);
    if (requireAuth && !user) {
      sendText(res, 401, 'unauthorized');
      return;
    }
    // Чужие группы недоступны: не-директор видит только свою группу.
    if (user && user.role !== 'DIRECTOR' && (!user.group_id || user.group_id !== groupId)) {
      sendText(res, 403, 'forbidden for this group');
      return;
    }

    const group = getGroup(groupId);

    if (req.method === 'GET') {
      sendText(res, 200, group.backup, group.version);
      return;
    }

    if (req.method === 'PUT') {
      const chunks = [];
      let size = 0;
      let tooLarge = false;
      req.on('data', (chunk) => {
        if (tooLarge) return;
        size += chunk.length;
        if (size > MAX_BODY_BYTES) {
          tooLarge = true;
          sendText(res, 413, 'backup too large');
          req.destroy();
          return;
        }
        chunks.push(chunk);
      });
      req.on('end', () => {
        if (tooLarge || res.writableEnded) return;
        const baseVersion = Number(req.headers['x-base-version'] || '0');
        const body = Buffer.concat(chunks).toString('utf8');
        if (baseVersion !== group.version) {
          sendText(res, 409, group.backup, group.version);
          return;
        }
        group.backup = body;
        group.version += 1;
        persist();
        sendText(res, 200, '', group.version);
      });
      req.on('error', () => {
        if (!res.writableEnded) sendText(res, 400, 'request error');
      });
      return;
    }

    sendText(res, 405, 'method not allowed');
  });

  server.on('close', () => auth.close());
  return { server, dataFile, auth };
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const port = Number(process.env.PORT || 8787);
  const { server, dataFile, auth } = createSyncServer();
  server.listen(port, '0.0.0.0', () => {
    console.log(`Attendance sync server: http://0.0.0.0:${port} (data: ${dataFile}, auth db: ${auth.file})`);
    if (process.env.REQUIRE_AUTH !== '0') console.log('Auth required for sync (set REQUIRE_AUTH=0 to disable)');
  });
}
