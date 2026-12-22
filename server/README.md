# Сервер синхронизации и авторизации

HTTP-сервер для синхронизации журнала между Android и Windows, с аккаунтами, 2FA и восстановлением пароля.
Нужен **Node.js 24+** (используется встроенный `node:sqlite`, внешние зависимости не требуются).

## Запуск

```bash
# Создать первого директора (однократно; затем можно не задавать)
ADMIN_EMAIL=admin@example.com ADMIN_PASSWORD=adminpass node server/server.mjs
```

Переменные окружения:

| Переменная | По умолчанию | Назначение |
|---|---|---|
| `PORT` | `8787` | Порт |
| `DATA_FILE` | `server/data/snapshots.json` | Файл снимков синхронизации |
| `AUTH_DB_FILE` | `server/data/auth.sqlite` | SQLite-база пользователей, сессий и OTP |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | — | Создаёт одобренного директора, если такого пользователя ещё нет |
| `DEV_OTP` | `1` | Возвращает код подтверждения в ответе сервера (для локальной разработки). Для продакшена задайте `0` и подключите отправку кода на почту |
| `REQUIRE_AUTH` | `1` | Требовать `Authorization: Bearer <token>` для синхронизации (не-директор видит только свою группу); `0` отключает требование |
| `SYNC_TOKEN` | — | Дополнительный общий токен (`X-Sync-Token`) |

> Пароли хранятся только как `scrypt`-хеш со случайной солью. Сессии — случайные токены на 30 дней.
> В текущей версии письма не отправляются: при `DEV_OTP=1` код показывается в приложении как «демо-код».

## Авторизация (`/api/auth/*`)

| Метод и путь | Назначение |
|---|---|
| `POST /api/auth/register` | Заявка на регистрацию: `{name,email,password,role,groupId}`. Роли для самостоятельной регистрации: `STUDENT`, `TEACHER`, `CURATOR` |
| `POST /api/auth/login` | Проверка email/пароля, создание OTP: `{email,password}` → `twoFactorRequired`, `devCode` (в dev-режиме) |
| `POST /api/auth/verify` | Подтверждение OTP: `{email,code}` → `{token,user}` |
| `GET /api/auth/me` | Текущий пользователь по `Bearer`-токену |
| `POST /api/auth/logout` | Завершение сессии |
| `POST /api/auth/reset/request` | Запрос кода восстановления: `{email}` |
| `POST /api/auth/reset/confirm` | Смена пароля по коду: `{email,code,newPassword}` |
| `GET /api/auth/pending` | Заявки: куратор видит студентов, директор — учителей и кураторов |
| `POST /api/auth/users/{id}/approve` | Одобрить заявку |
| `POST /api/auth/users/{id}/reject` | Отклонить заявку |

## Синхронизация (`/api/groups/{groupId}/snapshot`)

- `GET` → `X-Snapshot-Version: N`, тело — резервная копия журнала
- `PUT` с `X-Base-Version: N` и телом-копией → `X-Snapshot-Version: N+1`
  - если версия не совпадает → `409` и актуальная копия в теле

Группа в пути URL кодируется (`ИС-21` → `%D0%98%D0%A1-21`); клиенты делают это автоматически.
По умолчанию (`REQUIRE_AUTH=1`) нужен `Authorization: Bearer <token>` из входа; не-директор имеет доступ только к своей группе (поле `groupId` аккаунта). `REQUIRE_AUTH=0` отключает оба требования.

## Подключение клиентов

- **Windows**: «Настройки» → URL сервера → `http://127.0.0.1:8787` → «Синхронизировать».
- **Android (эмулятор)**: `adb reverse tcp:8787 tcp:8787`, URL `http://127.0.0.1:8787`.
- **Android (телефон)**: URL `http://<IP-компьютера>:8787` (одна сеть; разрешите порт в брандмауэре Windows).

## Тесты

```bash
node --test server/sync.test.mjs server/auth.test.mjs
```
