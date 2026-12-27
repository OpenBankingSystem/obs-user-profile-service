# Транзакційний аудит

Сервіс сам володіє таблицею `user_profile.audit_outbox` і вбудованим scheduled relay. Окремого сервісу-виробника або producer-бібліотеки немає. Залежність `obs-audit-api` містить лише protobuf-контракт.

Успішні події записуються явно всередині тієї самої локальної writable-транзакції, що змінює бізнес-дані. Вставка outbox перевіряє прив'язку DataSource; помилка валідації/вставки відкочує зміну. Idempotent replay та оновлення без фактичної зміни не створюють повторної успішної події. Звичайні читання не аудитуються.

Невдалі виклики бізнес-операцій перехоплюються зовнішньою failure-AOP межею. `DENIED`/`FAILED` записуються через `REQUIRES_NEW` після фактичного rollback; при приєднанні до зовнішньої транзакції — після її завершення. Відмови, що зберігають security counters, фіксуються в їхній транзакції. Невизначений результат commit не оголошується достовірним `FAILED`. Відмови авторизації та валідації mapped mutation-адаптерів також фіксуються; scoped marker запобігає дублюванню з бізнес-аудитом.

## Події

- `USER_PROFILE_CREATED`
- `USER_PROFILE_UPDATED`
- `USER_SETTINGS_UPDATED`

Кожен use case приймає `(Caller, IdempotencyKey, команда)`; команда сама декларує action, тип операції й ресурс (`AuditedCommand`). Успіх записує `IdempotentMutations` у транзакції зміни, відмову — `MutationAuditAspect` зовні транзакції: `DENIED` для відмов домену (`Rejection`), `FAILED` для решти.

## Доставка

Relay короткою транзакцією бере batch через lease + `SKIP LOCKED`. Relay серіалізує видимі committed-записи одного Kafka key; глобальний порядок commit між сервісами не гарантується; бізнес-транзакція не тримається під час Kafka send. Кожна подія — окремий UTF-8 protobuf JSON Kafka record, максимум 64 KiB. Топік: `obs.audit.events.v1`; key: `client_id`, або `actor.id`, якщо компанія відсутня.

Producer примусово використовує `acks=all` і idempotence. Стан `PUBLISHED` встановлюється лише після ACK з перевіркою власника/строку lease. При помилці — retry з backoff; event UUIDv7 і payload не змінюються. Після crash між ACK і DB update можливий повтор: доставлення at least once, дедуплікація в аудиті за `event_id`.

Невідомий неавтентифікований заявник має `ANONYMOUS` з UUIDv7 ідентифікатором спроби. Customer/employee actor береться з перевіреного контексту; workload — з mTLS SPIFFE. У payload немає паролів, OTP, токенів, ключів, ПІБ, email, телефонів, вмісту документів або request/exception text.

## Конфігурація

- `PROFILE_KAFKA_BOOTSTRAP_SERVERS` — адреси брокерів.
- `PROFILE_AUDIT_RELAY_ENABLED` — relay увімкнено за замовчуванням. `false` зупиняє лише доставлення, а не запис аудиту.
- `PROFILE_AUDIT_POLL_DELAY_MS` — період dispatch, за замовчуванням `1000`.
- `PROFILE_AUDIT_BATCH_SIZE` — розмір batch, за замовчуванням `100`.
- `obs.audit.publish-timeout-ms` — Kafka deadline, за замовчуванням `10000`.

Перед запуском має існувати топік `obs.audit.events.v1`; producer не виконує бізнес-запит синхронно через Kafka. Стежити за кількістю неопублікованих рядків, віком найстаршої події та `attempts`. Published-рядки зберігаються; їхнє очищення потребує узгодженої retention policy.

Для перевірки `scripts/verify.sh` спочатку встановлює актуальний `obs-audit-api`. Docker build, якщо Dockerfile є, використовує батьківський banking-каталог як context: `docker build -f obs-user-profile-service/Dockerfile .`.

Rollout: спочатку оновити `obs-audit-service` і застосувати ClickHouse `V2__anonymous_actor.sql` до HOT/COLD сховищ, потім запускати producers з `ANONYMOUS`.
