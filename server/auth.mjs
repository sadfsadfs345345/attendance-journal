/**
 * Авторизация сервера: пользователи в SQLite, пароли через scrypt,
 * сессии, OTP/2FA и восстановление пароля.
 *
 * Без SMTP код возвращается в поле devCode (DEV_OTP=1, по умолчанию).
 * Для продакшена задайте DEV_OTP=0 и подключите доставку кода на почту.
 */
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { DatabaseSync } from 'node:sqlite';

const DEFAULT_DB_FILE = fileURLToPath(new URL('./data/auth.sqlite', import.meta.url));

const ROLES = new Set(['STUDENT', 'HEADMAN', 'TEACHER', 'CURATOR', 'DIRECTOR']);
const SELF_REGISTER_ROLES = new Set(['STUDENT', 'TEACHER', 'CURATOR']);
const OTP_TTL_MS = 5 * 60 * 1000;
const RESET_TTL_MS = 10 * 60 * 1000;
const SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000;
const MAX_OTP_ATTEMPTS = 5;

function sendJson(res, code, payload) {
  if (res.writableEnded) return;
  const body = Buffer.from(JSON.stringify(payload), 'utf8');
  res.writeHead(code, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': body.length,
    'cache-control': 'no-store',
  });
  res.end(body);
}

function readJson(req, limit = 64 * 1024) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    req.on('data', (chunk) => {
      size += chunk.length;
      if (size > limit) {
        reject(Object.assign(new Error('too large'), { status: 413 }));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      if (!chunks.length) { resolve({}); return; }
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')));
      } catch {
        reject(Object.assign(new Error('bad json'), { status: 400 }));
      }
    });
    req.on('error', reject);
  });
}

function hashPassword(password, saltHex) {
  const salt = saltHex || crypto.randomBytes(16).toString('hex');
  const hash = crypto.scryptSync(password, Buffer.from(salt, 'hex'), 64).toString('hex');
  return { salt, hash };
}

function verifyPassword(password, saltHex, expectedHex) {
  const actual = crypto.scryptSync(password, Buffer.from(saltHex, 'hex'), 64);
  const expected = Buffer.from(expectedHex, 'hex');
  if (actual.length !== expected.length) return false;
  return crypto.timingSafeEqual(actual, expected);
}

function publicUser(row) {
  return {
    id: Number(row.id),
    name: row.name,
    email: row.email,
    role: row.role,
    groupId: row.group_id || null,
  };
}

export function createAuth({ dbFile, devOtp = process.env.DEV_OTP !== '0' } = {}) {
  const file = dbFile || DEFAULT_DB_FILE;
  if (file !== ':memory:') fs.mkdirSync(path.dirname(file), { recursive: true });
  const db = new DatabaseSync(file);
  db.exec(`
    PRAGMA journal_mode = WAL;
    CREATE TABLE IF NOT EXISTS users (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      email TEXT NOT NULL UNIQUE,
      name TEXT NOT NULL,
      role TEXT NOT NULL,
      group_id TEXT,
      password_salt TEXT NOT NULL,
      password_hash TEXT NOT NULL,
      approved INTEGER NOT NULL DEFAULT 0,
      created_at INTEGER NOT NULL
    );
    CREATE TABLE IF NOT EXISTS sessions (
      token TEXT PRIMARY KEY,
      user_id INTEGER NOT NULL,
      created_at INTEGER NOT NULL,
      expires_at INTEGER NOT NULL
    );
    CREATE TABLE IF NOT EXISTS otp (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      email TEXT NOT NULL,
      purpose TEXT NOT NULL,
      code TEXT NOT NULL,
      expires_at INTEGER NOT NULL,
      attempts INTEGER NOT NULL DEFAULT 0,
      consumed INTEGER NOT NULL DEFAULT 0
    );
  `);

  function normalizeEmail(email) { return String(email || '').trim().toLowerCase(); }

  function findUserByEmail(email) {
    return db.prepare('SELECT * FROM users WHERE email = ?').get(normalizeEmail(email));
  }

  function createUser({ email, name, role = 'STUDENT', groupId = null, password, approved = true }) {
    const mail = normalizeEmail(email);
    if (!mail || !name || !password) throw new Error('email, name and password are required');
    if (!ROLES.has(role)) throw new Error('invalid role');
    if (String(password).length < 6) throw new Error('password must be at least 6 characters');
    const existing = findUserByEmail(mail);
    if (existing) return { id: Number(existing.id), existing: true };
    const { salt, hash } = hashPassword(String(password));
    const result = db.prepare(
      'INSERT INTO users (email, name, role, group_id, password_salt, password_hash, approved, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)'
    ).run(mail, String(name).trim(), role, groupId, salt, hash, approved ? 1 : 0, Date.now());
    return { id: Number(result.lastInsertRowid), existing: false };
  }

  function ensureBootstrap(email, password) {
    if (!email || !password) return;
    const existing = findUserByEmail(email);
    if (existing) return;
    createUser({ email, name: 'Администратор', role: 'DIRECTOR', password, approved: true });
  }

  function newSession(userId) {
    const token = crypto.randomBytes(32).toString('hex');
    const now = Date.now();
    db.prepare('DELETE FROM sessions WHERE expires_at < ?').run(now);
    db.prepare('INSERT INTO sessions (token, user_id, created_at, expires_at) VALUES (?, ?, ?, ?)')
      .run(token, userId, now, now + SESSION_TTL_MS);
    return token;
  }

  function authenticate(req) {
    const header = req.headers?.authorization || '';
    const m = /^Bearer\s+(.+)$/i.exec(header);
    if (!m) return null;
    const token = m[1].trim();
    const row = db.prepare(
      'SELECT u.* FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token = ? AND s.expires_at > ?'
    ).get(token, Date.now());
    return row || null;
  }

  function createOtp(email, purpose, ttlMs = OTP_TTL_MS) {
    const mail = normalizeEmail(email);
    const code = String(crypto.randomInt(0, 1000000)).padStart(6, '0');
    db.prepare('DELETE FROM otp WHERE email = ? AND purpose = ?').run(mail, purpose);
    db.prepare('INSERT INTO otp (email, purpose, code, expires_at) VALUES (?, ?, ?, ?)')
      .run(mail, purpose, code, Date.now() + ttlMs);
    return code;
  }

  function verifyOtp(email, purpose, code) {
    const mail = normalizeEmail(email);
    const row = db.prepare(
      'SELECT * FROM otp WHERE email = ? AND purpose = ? AND consumed = 0 ORDER BY id DESC LIMIT 1'
    ).get(mail, purpose);
    if (!row) return { ok: false, error: 'Код не найден' };
    if (row.expires_at < Date.now()) return { ok: false, error: 'Код истёк' };
    if (row.attempts >= MAX_OTP_ATTEMPTS) return { ok: false, error: 'Слишком много попыток' };
    if (row.code !== String(code || '').trim()) {
      db.prepare('UPDATE otp SET attempts = attempts + 1 WHERE id = ?').run(row.id);
      return { ok: false, error: 'Неверный код' };
    }
    db.prepare('UPDATE otp SET consumed = 1 WHERE id = ?').run(row.id);
    return { ok: true, email: mail };
  }

  function canApprove(approverRole, targetRole) {
    if (approverRole === 'CURATOR') return targetRole === 'STUDENT';
    if (approverRole === 'DIRECTOR') return targetRole === 'TEACHER' || targetRole === 'CURATOR';
    return false;
  }

  async function handle(req, res, url) {
    const pathname = url.pathname;
    if (!pathname.startsWith('/api/auth/')) return false;

    try {
      if (req.method === 'POST' && pathname === '/api/auth/register') {
        const body = await readJson(req);
        const email = normalizeEmail(body.email);
        const name = String(body.name || '').trim();
        const password = String(body.password || '');
        const role = String(body.role || 'STUDENT').toUpperCase();
        if (!SELF_REGISTER_ROLES.has(role)) return sendJson(res, 400, { ok: false, error: 'Эта роль не регистрируется через заявку' }), true;
        if (!email || !name || password.length < 6) return sendJson(res, 400, { ok: false, error: 'Укажите ФИО, email и пароль от 6 символов' }), true;
        if (findUserByEmail(email)) return sendJson(res, 409, { ok: false, error: 'Пользователь с таким email уже существует' }), true;
        createUser({ email, name, role, groupId: body.groupId || null, password, approved: false });
        return sendJson(res, 201, { ok: true, pending: true, message: 'Заявка на регистрацию отправлена на одобрение' }), true;
      }

      if (req.method === 'POST' && pathname === '/api/auth/login') {
        const body = await readJson(req);
        const email = normalizeEmail(body.email);
        const password = String(body.password || '');
        const user = findUserByEmail(email);
        if (!user || !verifyPassword(password, user.password_salt, user.password_hash)) {
          return sendJson(res, 401, { ok: false, error: 'Неверный email или пароль' }), true;
        }
        if (!user.approved) return sendJson(res, 403, { ok: false, error: 'Заявка ещё не одобрена' }), true;
        const code = createOtp(email, 'login', OTP_TTL_MS);
        return sendJson(res, 200, {
          ok: true,
          twoFactorRequired: true,
          email,
          expiresInSeconds: OTP_TTL_MS / 1000,
          ...(devOtp ? { devCode: code } : {}),
        }), true;
      }

      if (req.method === 'POST' && pathname === '/api/auth/verify') {
        const body = await readJson(req);
        const email = normalizeEmail(body.email);
        const user = findUserByEmail(email);
        if (!user || !user.approved) return sendJson(res, 401, { ok: false, error: 'Пользователь не найден' }), true;
        const result = verifyOtp(email, 'login', body.code);
        if (!result.ok) return sendJson(res, 401, { ok: false, error: result.error }), true;
        const token = newSession(user.id);
        return sendJson(res, 200, { ok: true, token, user: publicUser(user) }), true;
      }

      if (req.method === 'GET' && pathname === '/api/auth/me') {
        const user = authenticate(req);
        if (!user) return sendJson(res, 401, { ok: false, error: 'Требуется вход' }), true;
        return sendJson(res, 200, { ok: true, user: publicUser(user) }), true;
      }

      if (req.method === 'POST' && pathname === '/api/auth/logout') {
        const m = /^Bearer\s+(.+)$/i.exec(req.headers?.authorization || '');
        if (m) db.prepare('DELETE FROM sessions WHERE token = ?').run(m[1].trim());
        return sendJson(res, 200, { ok: true }), true;
      }

      if (req.method === 'POST' && pathname === '/api/auth/reset/request') {
        const body = await readJson(req);
        const email = normalizeEmail(body.email);
        const user = findUserByEmail(email);
        if (user) {
          const code = createOtp(email, 'reset', RESET_TTL_MS);
          return sendJson(res, 200, {
            ok: true,
            expiresInSeconds: RESET_TTL_MS / 1000,
            ...(devOtp ? { devCode: code } : {}),
          }), true;
        }
        return sendJson(res, 200, { ok: true, expiresInSeconds: RESET_TTL_MS / 1000 }), true;
      }

      if (req.method === 'POST' && pathname === '/api/auth/reset/confirm') {
        const body = await readJson(req);
        const email = normalizeEmail(body.email);
        const newPassword = String(body.newPassword || '');
        if (newPassword.length < 6) return sendJson(res, 400, { ok: false, error: 'Пароль должен быть не короче 6 символов' }), true;
        const user = findUserByEmail(email);
        if (!user) return sendJson(res, 400, { ok: false, error: 'Неверный код' }), true;
        const result = verifyOtp(email, 'reset', body.code);
        if (!result.ok) return sendJson(res, 401, { ok: false, error: result.error }), true;
        const { salt, hash } = hashPassword(newPassword);
        db.prepare('UPDATE users SET password_salt = ?, password_hash = ? WHERE id = ?').run(salt, hash, user.id);
        db.prepare('DELETE FROM sessions WHERE user_id = ?').run(user.id);
        return sendJson(res, 200, { ok: true }), true;
      }

      if (req.method === 'GET' && pathname === '/api/auth/pending') {
        const user = authenticate(req);
        if (!user) return sendJson(res, 401, { ok: false, error: 'Требуется вход' }), true;
        let rows = [];
        if (user.role === 'CURATOR') rows = db.prepare("SELECT * FROM users WHERE approved = 0 AND role = 'STUDENT' ORDER BY created_at").all();
        else if (user.role === 'DIRECTOR') rows = db.prepare("SELECT * FROM users WHERE approved = 0 AND role IN ('TEACHER','CURATOR') ORDER BY created_at").all();
        else return sendJson(res, 403, { ok: false, error: 'Нет прав' }), true;
        return sendJson(res, 200, { ok: true, users: rows.map(publicUser) }), true;
      }

      const actionMatch = pathname.match(/^\/api\/auth\/users\/(\d+)\/(approve|reject)$/);
      if (req.method === 'POST' && actionMatch) {
        const approver = authenticate(req);
        if (!approver) return sendJson(res, 401, { ok: false, error: 'Требуется вход' }), true;
        const targetId = Number(actionMatch[1]);
        const action = actionMatch[2];
        const target = db.prepare('SELECT * FROM users WHERE id = ?').get(targetId);
        if (!target) return sendJson(res, 404, { ok: false, error: 'Пользователь не найден' }), true;
        if (!canApprove(approver.role, target.role)) return sendJson(res, 403, { ok: false, error: 'Нет прав на эту заявку' }), true;
        if (action === 'approve') {
          db.prepare('UPDATE users SET approved = 1 WHERE id = ?').run(targetId);
          return sendJson(res, 200, { ok: true, user: publicUser({ ...target, approved: 1 }) }), true;
        }
        db.prepare('DELETE FROM users WHERE id = ?').run(targetId);
        return sendJson(res, 200, { ok: true }), true;
      }

      sendJson(res, 404, { ok: false, error: 'not found' });
      return true;
    } catch (e) {
      sendJson(res, e.status || 500, { ok: false, error: e.status ? e.message : 'Внутренняя ошибка сервера' });
      return true;
    }
  }

  function close() {
    try { db.close(); } catch {}
  }

  return {
    db,
    file,
    devOtp,
    handle,
    authenticate,
    createUser,
    ensureBootstrap,
    findUserByEmail,
    canApprove,
    close,
  };
}
