# OBS User Profile Service

Персональний профіль і налаштування клієнта OBS. Java 25, Spring Boot 4.0.11, Spring gRPC 1.0.3, PostgreSQL 18.

Реалізовані внутрішні gRPC `CreateUser`, `GetUser`, `ListUsers`, `UpdateUser`, `UpdateSettings`, `GetSettings`, `PatchSettings`, зберігання у власній схемі `user_profile`, Flyway, транслітерація ПІБ, перевірка даних, idempotency, контроль версії та транзакційний аудит змін. Додавання профілю перевіряє існування й стан `userId` у Auth через gRPC. Auth залишається власником цього ID, логінів і сесій.

Мова, тема, часовий пояс, налаштування таблиць, остання компанія й валюта зберігаються окремо в `user_settings`. Фото належить персональним даним. Ролі й доступ до функцій компанії належать сервісу доступу.

Посада людини в компанії та пермішени на керування людьми (додавання, редагування, оновлення, блокування, розблокування, перманентний бан, звільнення, відпустка) належать `obs-corporate-access-service`: див. його `CompanyMemberService`.

## Архітектура

DDD-шари в `app/src/main/java/ua/obs/userprofile`:

| Пакет | Що містить |
| --- | --- |
| `domain` | Агрегат `UserProfile`, value objects, порт репозиторію. Лише JDK: без Spring, protobuf, JSON і SQL |
| `application` | Use cases (`ManageProfiles`, `ProfileQueries`), команди, `Caller`, ідемпотентність і порти до Auth та anti-fraud |
| `infrastructure` | JDBC-репозиторії, gRPC-клієнти Auth і anti-fraud, outbox подій ризику |
| `interfaces` | gRPC-сервіси й мапери proto, HTTP-контролери з `request`/`response`/`mapper`/`security`/`exception`, Kafka onboarding |
| `audit` | Транзакційний аудит; залежить лише від домену |

Контролери містять тільки ендпоінти: кожен публічний метод має HTTP-mapping і лише делегує мапперу та use case. `ArchitectureTest` (ArchUnit) перевіряє напрям залежностей між шарами, чистоту домену й форму контролерів, тому порушення ламає збірку.

gRPC API доступний лише довіреним адміністративним/onboarding workloads через mTLS із точними URI SAN allowlists. Ці workloads повинні авторизувати дію працівника до виклику. HTTP `/api/web/v1/users/me` та `/api/mobile/v1/users/me` використовують клієнтський Bearer token: userId визначається через Auth, кожен запит перевіряє актуальну сесію. Доступні короткий профіль, редагування власних контактів і налаштувань. Банківські HTTP endpoints та інтеграція сервісу файлів ще не реалізовані. Не дозволяйте звичайним ресурсним сервісам повне читання профілю або редагування за довільним userId.

## Збірка та перевірка

Для запуску потрібен SunJSSE з `X25519MLKEM768` (перевірено на Temurin 25.0.5.1). [Спільна політика TLS 1.3](../obs-tls/README.md) забороняє класичний обмін ключами. Перед прямим викликом Maven виконайте `mvn -f ../obs-tls/pom.xml install`.

Потрібні Java 25, Maven, Docker і сусідній checkout `obs-auth-service`:

```bash
bash scripts/verify.sh
```

Скрипт встановлює лише Auth API та його parent, потім збирає сервіс і запускає тести на ізольованому PostgreSQL 18. Тести перевіряють gRPC через mTLS, створення, редагування, налаштування, повтори, конфлікти, конкурентні зміни, відмови Auth та транслітерацію. Додатково перевіряються HTTP через реальний mTLS Auth fixture, ізоляція налаштувань від документів і втрата змін при очікуванні блокування PostgreSQL. Docker потрібен; інтеграційні тести не пропускаються за його відсутності.

## Запуск

```bash
SPRING_PROFILES_ACTIVE=dev java -jar app/target/obs-user-profile-app-0.1.0-SNAPSHOT.jar
```

Налаштування:

| Змінна | Призначення |
| --- | --- |
| PROFILE_DB_URL, PROFILE_DB_USERNAME, PROFILE_DB_PASSWORD | Власна PostgreSQL БД/схема |
| PROFILE_TLS_CERTIFICATE, PROFILE_TLS_PRIVATE_KEY, PROFILE_TLS_CA | Шляхи до PEM: mTLS сервера та клієнта Auth |
| PROFILE_GRPC_PORT | 9093 за замовчуванням |
| PROFILE_HTTP_PORT | 8083 за замовчуванням |
| PROFILE_HTTP_ENABLED | false за замовчуванням; true вмикає клієнтські маршрути з перевіркою Auth |
| PROFILE_AUTH_ADDRESS | obs-auth-service:9090 за замовчуванням |
| PROFILE_ANTI_FRAUD_ADDRESS | obs-anti-fraud-service:9096 за замовчуванням; куди доставляються зміни контактів |
| PROFILE_RISK_EVENTS_DISPATCH_ENABLED, PROFILE_RISK_EVENTS_DISPATCH_INTERVAL | true, 2s за замовчуванням |
| PROFILE_CREATORS, PROFILE_READERS, PROFILE_EDITORS, PROFILE_SETTINGS_READERS, PROFILE_SETTINGS_EDITORS | Comma-separated точні spiffe URI SAN; порожній список забороняє відповідний RPC |

У Auth додайте URI SAN цього сервісу до `AUTH_IDENTITY_READERS` для додавання профілю й до `AUTH_SESSION_READERS` для HTTP-перевірки токенів. Увімкніть Auth login/JWT workflow, який реалізує ResolveAccessContext. Plaintext fallback немає. `GetSettings` потребує PROFILE_SETTINGS_READERS, `PatchSettings` — PROFILE_SETTINGS_EDITORS. Старий `UpdateSettings` повертає повний профіль і потребує одночасно PROFILE_READERS та PROFILE_SETTINGS_EDITORS. Створення профілю можливе для ACTIVE або PENDING_ACTIVATION identity; воно не активує обліковий запис.

Зміна телефону чи email у `UpdateUser` записує `CONTACT_CHANGED` у `user_profile.risk_event_outbox` у тій самій транзакції; при зміні телефону подія містить новий номер. `RiskEventDispatcher` доставляє подію в antifraud щонайменше один раз. Antifraud зберігає лише HMAC номера. Якщо номер є у watchlist, клієнта автоматично блокують. Workload Profile потрібно додати до `FRAUD_EVENT_SOURCES`.

Міграції виконуються під час запуску. Перед production потрібно визначити окрему migration role, retention idempotency-записів із копіями відповідей та аудиту, а також політику доступу до персональних даних. Розгортання й підключення до працюючого Auth не виконувалися.

- [Модель профілю](docs/user-profile-design.md)
- [gRPC API і приклади](docs/api.md)
- [HTTP API для вебу й мобільного застосунку](docs/http-api.md)

## Backoffice: перелік клієнтських користувачів

`UserProfileService.ListUsers` доступний тільки `PROFILE_READERS`, як і повний `GetUser`. Запит має `pageSize` (1–100, default 50), `pageToken`, `search` (literal case-insensitive substring, максимум 100 символів) за ПІБ, email або телефоном. Список повертає короткі `UserSummary`: userId, ПІБ, email, phoneNum, version, updatedAt, без документів і налаштувань. `nextPageToken` прив'язаний до search і pageSize; на кожній сторінці знову перевіряється mTLS workload. Cursor задає лише позицію, не є дозволом доступу. Список впорядковано за userId, зміни даних під час пагінації не дають snapshot-гарантії.

Backoffice створює клієнтський профіль окремим повторюваним кроком після Auth provision, з поверненим клієнтським UUID v7. ID банківського працівника не можна використовувати як userId клієнта. Міжсервісна атомарна транзакція не передбачається; після часткового onboarding повторіть незавершений крок з тією самою idempotency key. Backoffice workload має бути явно доданий до PROFILE_READERS/CREATORS/EDITORS відповідно до ввімкнених сценаріїв.

## Kafka onboarding

Команди onboarding обробляються через durable inbox та encrypted reply outbox. Конфігурація, topics, workload allowlists і гарантії доставки: [onboarding-kafka.md](docs/onboarding-kafka.md). За замовчуванням participant вимкнено до налаштування Kafka, caller і ключа.


Транзакційний аудит, події, outbox та Kafka relay: [docs/audit.md](docs/audit.md).
