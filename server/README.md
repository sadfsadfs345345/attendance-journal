# Сервер синхронизации

Простой HTTP-сервер для синхронизации журнала между Android и Windows. Без внешних зависимостей — нужен Node.js 22+.

## Запуск

```bash
node server/server.mjs
```

Переменные окружения:

| Переменная | По умолчанию | Назначение |
|---|---|---|
| `PORT` | `8787` | Порт |
| `DATA_FILE` | `server/data/snapshots.json` | Файл с резервными копиями по группам |
| `SYNC_TOKEN` | пусто | Если задан, требуется заголовок `X-Sync-Token` |

## API

- `GET /health` → `{"ok":true}`
- `GET /api/groups/{groupId}/snapshot` → `X-Snapshot-Version: N`, тело — резервная копия журнала
- `PUT /api/groups/{groupId}/snapshot` с `X-Base-Version: N` и телом-копией → `X-Snapshot-Version: N+1`
  - если `X-Base-Version` не совпадает с версией на сервере → `409` и актуальная копия в теле

Группа в пути URL кодируется (`ИС-21` → `%D0%98%D0%A1-21`); клиенты делают это автоматически.

## Подключение клиентов

- **Windows**: Настройки → URL сервера → `http://127.0.0.1:8787` → «Синхронизировать».
- **Android (эмулятор)**: `adb reverse tcp:8787 tcp:8787`, URL `http://127.0.0.1:8787`.
- **Android (телефон)**: URL `http://<IP-компьютера>:8787` (компьютер и телефон в одной сети; разрешите порт в брандмауэре Windows).

## Тесты

```bash
node --test server/sync.test.mjs
```
