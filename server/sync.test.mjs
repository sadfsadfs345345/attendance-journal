import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createSyncServer } from './server.mjs';

test('sync server: health, token, pull, push, conflict and persistence', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'attendance-sync-'));
  const dataFile = path.join(dir, 'snapshots.json');
  const { server } = createSyncServer({
    dataFile,
    token: 'secret',
    authDbFile: path.join(dir, 'auth.sqlite'),
    requireAuth: false,
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const port = server.address().port;
  const base = `http://127.0.0.1:${port}`;
  const group = encodeURIComponent('ИС-21');
  const url = `${base}/api/groups/${group}/snapshot`;
  const auth = { 'x-sync-token': 'secret' };

  try {
    let r = await fetch(`${base}/health`);
    assert.equal(r.status, 200);
    assert.deepEqual(await r.json(), { ok: true });

    r = await fetch(url);
    assert.equal(r.status, 401);

    r = await fetch(url, { headers: auth });
    assert.equal(r.status, 200);
    assert.equal(r.headers.get('x-snapshot-version'), '0');
    assert.equal(await r.text(), '');

    r = await fetch(url, {
      method: 'PUT',
      headers: { ...auth, 'x-base-version': '0', 'content-type': 'text/plain' },
      body: 'backup-v1',
    });
    assert.equal(r.status, 200);
    assert.equal(r.headers.get('x-snapshot-version'), '1');

    r = await fetch(url, { headers: auth });
    assert.equal(r.status, 200);
    assert.equal(r.headers.get('x-snapshot-version'), '1');
    assert.equal(await r.text(), 'backup-v1');

    // Устаревшая версия — 409 и актуальная копия в теле.
    r = await fetch(url, {
      method: 'PUT',
      headers: { ...auth, 'x-base-version': '0', 'content-type': 'text/plain' },
      body: 'stale',
    });
    assert.equal(r.status, 409);
    assert.equal(r.headers.get('x-snapshot-version'), '1');
    assert.equal(await r.text(), 'backup-v1');

    r = await fetch(url, {
      method: 'PUT',
      headers: { ...auth, 'x-base-version': '1', 'content-type': 'text/plain' },
      body: 'backup-v2',
    });
    assert.equal(r.status, 200);
    assert.equal(r.headers.get('x-snapshot-version'), '2');

    assert.ok(fs.existsSync(dataFile));
    const saved = JSON.parse(fs.readFileSync(dataFile, 'utf8'));
    assert.equal(saved.groups['ИС-21'].version, 2);
    assert.equal(saved.groups['ИС-21'].backup, 'backup-v2');
  } finally {
    server.closeAllConnections();
    await new Promise((resolve) => server.close(resolve));
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
