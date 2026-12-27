# Kafka onboarding participant

`PROFILE_CREATE` → CreateUserRequest/UserProfile. Створення профілю перевіряє чинну Auth identity через порт `IdentityDirectory` (mTLS-адаптер `GrpcIdentityDirectory`). Kafka-адаптер викликає той самий use case `ManageProfiles.create`, що й gRPC `CreateUser`.

Команди надходять у `obs.onboarding.commands.profile.v1`, відповіді — у `obs.onboarding.replies.v1`. Репліки використовують одну групу `obs-onboarding-profile-v1`. Використовується спільний artifact `ua.obs:obs-messaging:0.1.0-SNAPSHOT`, який збирається незалежно, без service API dependencies.

Увімкнення: `PROFILE_ONBOARDING_KAFKA_ENABLED=true`, `PROFILE_KAFKA_BOOTSTRAP_SERVERS`, `PROFILE_ONBOARDING_KEY` (Base64, рівно 32 випадкові байти), `PROFILE_ONBOARDING_CALLER` (точний URI SPIFFE технічного onboarding workload). Такий самий participant key налаштовується на onboarding як `obs.messaging.keys.profile`. Caller обов'язково має належати наявним allowlists `PROFILE_CREATORS`. Порожні списки відмовляють у доступі. Мапування trusted onboarding producer на caller задане локально, payload його не визначає.

Kafka ACL дозволяє цьому учаснику читати лише власний commands topic/group і записувати replies; onboarding producer має окремі credentials. TLS/SASL задаються стандартними `spring.kafka` properties (`SPRING_KAFKA_PROPERTIES_SECURITY_PROTOCOL`, SASL/TLS settings) через secret configuration. Ключ учасника зберігається у secret manager, окремо від інших participant keys. Command і reply bodies — protobuf у AES-256-GCM envelope з authenticated routing headers. Персональні дані й activation secret не потрапляють у plaintext Kafka payload або diagnostic messages.

Доставка щонайменше один раз. Receiver зберігає encrypted inbox до підтвердження Kafka offset. Worker викликає наявну бізнес-операцію поза inbox transaction. Stable commandId дорівнює idempotency_key protobuf запиту, тому після crash між business commit і reply commit повторна команда повертає domain receipt. Завершення inbox і encrypted reply outbox фіксуються однією транзакцією. Publisher підтверджує доставку після broker acknowledgment з `acks=all` та idempotent producer; broker failure залишає запис для наступної спроби. Лізи відновлюються після crash. Повторний messageId із іншим fingerprint відхиляється.

Відомі бізнес-помилки повертають durable REJECTED з безпечним кодом. Недоступність БД/мережі та невідомі runtime помилки залишають команду для повтору. Помилкові broker envelopes не відкидаються і не підтверджуються. Ряди inbox/outbox автоматично не видаляються. Реальна збереженість залежить також від PostgreSQL backups та Kafka replication/retention; topics слід створити до запуску, з replication factor 3, min.insync.replicas 2 та unclean.leader.election.enable=false.

`scripts/verify.sh` спочатку встановлює sibling `obs-messaging`, потім запускає suite сервісу. Для Docker build використовуйте `banking` як context; тести виконуються перед збіркою image.
