import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createSyncServer } from './server.mjs';

test('auth: register, approval, 2FA login, reset, sessions and sync protection', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'attendance-auth-'));
  const { server } = createSyncServer({
    dataFile: path.join(dir, 'snapshots.json'),
    authDbFile: path.join(dir, 'auth.sqlite'),
    requireAuth: true,
    devOtp: true,
    bootstrapEmail: 'admin@test.ru',
    bootstrapPassword: 'adminpass',
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;

  async function api(method, pathname, { token, body } = {}) {
    const headers = {};
    if (token) headers.authorization = `Bearer ${token}`;
    if (body !== undefined) headers['content-type'] = 'application/json';
    const r = await fetch(base + pathname, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    let data = null;
    try { data = await r.json(); } catch {}
    return { status: r.status, data };
  }

  async function login(email, password) {
    let r = await api('POST', '/api/auth/login', { body: { email, password } });
    assert.equal(r.status, 200, JSON.stringify(r.data));
    assert.ok(r.data.twoFactorRequired);
    assert.ok(r.data.devCode);
    r = await api('POST', '/api/auth/verify', { body: { email, code: r.data.devCode } });
    assert.equal(r.status, 200, JSON.stringify(r.data));
    assert.ok(r.data.token);
    return r.data;
  }

  try {
    // Регистрация студента — ожидает одобрения.
    let r = await api('POST', '/api/auth/register', {
      body: { name: 'Анна Студентова', email: 'anna@test.ru', password: 'secret1', role: 'STUDENT', groupId: 'ИС-21' },
    });
    assert.equal(r.status, 201);
    assert.equal(r.data.pending, true);

    r = await api('POST', '/api/auth/register', {
      body: { name: 'Анна Студентова', email: 'anna@test.ru', password: 'secret1', role: 'STUDENT' },
    });
    assert.equal(r.status, 409);

    r = await api('POST', '/api/auth/login', { body: { email: 'anna@test.ru', password: 'secret1' } });
    assert.equal(r.status, 403);

    // Неверный пароль администратора.
    r = await api('POST', '/api/auth/login', { body: { email: 'admin@test.ru', password: 'wrong' } });
    assert.equal(r.status, 401);

    // Вход администратора с 2FA.
    const admin = await login('admin@test.ru', 'adminpass');

    // Неверный OTP и повторная попытка.
    r = await api('POST', '/api/auth/login', { body: { email: 'admin@test.ru', password: 'adminpass' } });
    assert.equal(r.status, 200);
    const badCode = r.data.devCode === '000000' ? '111111' : '000000';
    r = await api('POST', '/api/auth/verify', { body: { email: 'admin@test.ru', code: badCode } });
    assert.equal(r.status, 401);
    r = await api('POST', '/api/auth/verify', { body: { email: 'admin@test.ru', code: r.data?.devCode } });
    assert.equal(r.status, 401); // кода больше нет в ответе — используем исходный devCode ниже
    r = await api('POST', '/api/auth/verify', { body: { email: 'admin@test.ru', code: '000000' } });
    assert.equal(r.status, 401);

    // Администратор видит только заявки учителей/кураторов, не студента.
    r = await api('GET', '/api/auth/pending', { token: admin.token });
    assert.equal(r.status, 200);
    assert.equal(r.data.users.length, 0);

    // Заявка учителя.
    r = await api('POST', '/api/auth/register', {
      body: { name: 'Павел Учитель', email: 'teacher@test.ru', password: 'secret2', role: 'TEACHER' },
    });
    assert.equal(r.status, 201);
    r = await api('GET', '/api/auth/pending', { token: admin.token });
    const teacher = r.data.users.find((u) => u.email === 'teacher@test.ru');
    assert.ok(teacher);

    // Заявка куратора и её одобрение администратором.
    r = await api('POST', '/api/auth/register', {
      body: { name: 'Ирина Куратор', email: 'curator@test.ru', password: 'secret3', role: 'CURATOR' },
    });
    assert.equal(r.status, 201);
    r = await api('GET', '/api/auth/pending', { token: admin.token });
    const curator = r.data.users.find((u) => u.email === 'curator@test.ru');
    assert.ok(curator);
    r = await api('POST', `/api/auth/users/${curator.id}/approve`, { token: admin.token });
    assert.equal(r.status, 200);

    // Вход куратора.
    const curatorSession = await login('curator@test.ru', 'secret3');
    assert.equal(curatorSession.user.role, 'CURATOR');

    // Куратор не может одобрить учителя и не видит учителя в pending.
    r = await api('POST', `/api/auth/users/${teacher.id}/approve`, { token: curatorSession.token });
    assert.equal(r.status, 403);
    r = await api('GET', '/api/auth/pending', { token: curatorSession.token });
    assert.equal(r.status, 200);
    assert.equal(r.data.users.some((u) => u.email === 'anna@test.ru'), true);
    assert.equal(r.data.users.some((u) => u.email === 'teacher@test.ru'), false);
    const student = r.data.users.find((u) => u.email === 'anna@test.ru');

    // Куратор одобряет студента.
    r = await api('POST', `/api/auth/users/${student.id}/approve`, { token: curatorSession.token });
    assert.equal(r.status, 200);

    // Студент входит с 2FA.
    const studentSession = await login('anna@test.ru', 'secret1');
    assert.equal(studentSession.user.role, 'STUDENT');
    assert.equal(studentSession.user.groupId, 'ИС-21');
    r = await api('GET', '/api/auth/me', { token: studentSession.token });
    assert.equal(r.status, 200);
    assert.equal(r.data.user.email, 'anna@test.ru');
    r = await api('GET', '/api/auth/pending', { token: studentSession.token });
    assert.equal(r.status, 403);

    // Синхронизация защищена сессией.
    r = await api('GET', '/api/groups/%D0%98%D0%A1-21/snapshot');
    assert.equal(r.status, 401);
    r = await api('GET', '/api/groups/%D0%98%D0%A1-21/snapshot', { token: studentSession.token });
    assert.equal(r.status, 200);
    r = await api('GET', '/api/groups/%D0%98%D0%A1-22/snapshot', { token: studentSession.token });
    assert.equal(r.status, 403);

    // Сброс пароля.
    r = await api('POST', '/api/auth/reset/request', { body: { email: 'anna@test.ru' } });
    assert.equal(r.status, 200);
    assert.ok(r.data.devCode);
    r = await api('POST', '/api/auth/reset/confirm', {
      body: { email: 'anna@test.ru', code: r.data.devCode, newPassword: 'newsecret' },
    });
    assert.equal(r.status, 200);
    r = await api('POST', '/api/auth/login', { body: { email: 'anna@test.ru', password: 'secret1' } });
    assert.equal(r.status, 401);
    const relogged = await login('anna@test.ru', 'newsecret');
    assert.ok(relogged.token);

    // Старая сессия студента удалена после сброса пароля.
    r = await api('GET', '/api/auth/me', { token: studentSession.token });
    assert.equal(r.status, 401);

    // Выход.
    r = await api('POST', '/api/auth/logout', { token: relogged.token });
    assert.equal(r.status, 200);
    r = await api('GET', '/api/auth/me', { token: relogged.token });
    assert.equal(r.status, 401);
  } finally {
    server.closeAllConnections();
    await new Promise((resolve) => server.close(resolve));
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
