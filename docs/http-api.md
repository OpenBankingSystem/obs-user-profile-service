# Клієнтський HTTP API

Дата: 2026-10-08. Базові маршрути — `/api/web/v1/users/me` і `/api/mobile/v1/users/me`. Контракти зараз однакові, маршрути версійовані окремо. HTTP API вмикається `PROFILE_HTTP_ENABLED=true`, порт за замовчуванням 8083.

| Метод і шлях | Дія |
| --- | --- |
| GET /me | ПІБ, латинські ПІБ, email, phoneNum, photoAvailable, version |
| GET /me/settings | Мова, тема, часовий пояс, tableSettings, preferredCurrency, hasLastCompany, version |
| PATCH /me/contacts | Часткова зміна email / phoneNum |
| PATCH /me/settings | Часткова зміна налаштувань інтерфейсу |

У таблиці `/me` означає повний базовий маршрут. Для всіх запитів потрібен один заголовок `Authorization: Bearer <base-access-token>`. Користувача визначає `Auth.AccessContextService.ResolveAccessContext` із фіксованою audience `obs-client-profiles`. Auth перевіряє JWT і актуальну сесію. Власний парсер JWT у User Profile не додається. Corporate-context token із іншою audience не використовується для цих маршрутів.

Перевірка Auth виконується через mTLS з deadline 1500 ms на кожен запит. У Auth workload цього сервісу має входити до AUTH_SESSION_READERS. Немає доступу без Auth чи за довільним userId з заголовка, параметра або тіла. Підмінені userId/actorId у mutation-body відхиляються як невідомі поля. Банківські створення та редагування повних реквізитів залишаються довіреними gRPC-сценаріями.

HTTP-відповіді мають Cache-Control: no-store. Внутрішні userId, sessionId, fileId, companyId, TIN та паспортні поля не повертаються коротким маршрутом. `photoAvailable` лише позначає наявність посилання: отримання/завантаження фото через сервіс файлів ще не підключене. `hasLastCompany` позначає збережений вибір; встановлення last_company_id поки доступне тільки внутрішньому API й не створює корпоративного доступу.

## Контакти

```http
PATCH /api/web/v1/users/me/contacts
Authorization: Bearer <base-access-token>
Idempotency-Key: change-contacts-1
Content-Type: application/json
```

```json
{
  "expectedVersion": 1,
  "changes": {"email": "user@example.com", "phoneNum": "+380671234567"}
}
```

Пропущені поля залишаються незмінними. Порожній рядок очищає контакт, null відхиляється. Інші поля в changes, зокрема ім'я, паспорт, TIN і фото, не редагуються клієнтським маршрутом. Зміна контакту профілю не змінює Auth login або MFA-фактор.

## Налаштування

```http
PATCH /api/mobile/v1/users/me/settings
Authorization: Bearer <base-access-token>
Idempotency-Key: change-settings-1
Content-Type: application/json
```

```json
{
  "expectedVersion": 2,
  "changes": {
    "language": "uk",
    "theme": "DARK",
    "timeZone": "Europe/Kyiv",
    "preferredCurrency": "UAH",
    "tableSettings": {"payments": {"pageSize": 50}}
  }
}
```

tableSettings — JSON object до 16 KiB. Увесь PATCH body обмежений 64 KiB, включно з chunked-запитами. Дозволені мови uk/en, теми LIGHT/DARK/SYSTEM. timeZone та preferredCurrency проходять ту саму перевірку, що й внутрішній API. Невідомі поля, порожні changes, null і недійсний expectedVersion відхиляються.

PATCH потребує рівно одного непорожнього Idempotency-Key до 128 символів. Дублі заголовка відхиляються. Повтор ідентичної операції повертає початковий результат; конфлікт payload або версії — 409. Порядок полів changes не впливає на повтор. Contacts і settings використовують спільну версію профілю. При 409 VERSION_CONFLICT слід перечитати поточну версію та створити новий запит із новим ключем.

Аудит і namespace idempotency для HTTP прив'язані до `http:client:<userId>`, отриманого з Auth. Різні люди не можуть використати один ключ для читання чужої відповіді. Веб і мобільний застосунок використовують спільний namespace однієї людини.

## Помилки

Тіло — `{"code":"..."}`, без вмісту запиту чи токена. Немає токена або він відхилений — 401; недійсні поля або заголовки — 400; профіль власного користувача відсутній — 404; конфлікт версії/ключа — 409; занадто великий PATCH — 413; Auth/БД недоступні або HTTP вимкнений — 503. RPC PERMISSION_DENIED від Auth для workload означає несправну конфігурацію залежності та HTTP 503.

Використовуються тільки Bearer-заголовки, без cookie-session, Basic Auth і збереження сесії в цьому сервісі. CORS не відкритий: клієнт працює через той самий origin/gateway або окремо погоджену CORS-конфігурацію. HTTPS завершується на довіреному ingress; deployment у цьому кроці не виконувався.
