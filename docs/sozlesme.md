# Sözleşme

Kod ile testlerin ortak kaynağı bu dosyadır. Kod buna göre yazılır, testler beklentilerini koddan değil buradan alır.

## 1. Mimari

```mermaid
flowchart LR
    C[İstemci<br/>Swagger UI / curl] -->|HTTP + JWT| S[Spring Security<br/>token doğrulama]
    S --> AC[auth<br/>controller]
    S --> WC[wallet<br/>controller]
    S --> TC[transfer<br/>controller]
    AC --> AS[AuthService]
    WC --> WS[WalletService]
    TC --> TS[TransferService]
    AS --> R[Repository katmanı<br/>Spring Data JPA]
    WS --> R
    TS --> R
    R --> DB[(PostgreSQL 18)]
    F[Flyway] -->|şema| DB
```

Tek Spring Boot uygulaması, tek veritabanı. Controller HTTP ile, service iş kuralı ve transaction ile, repository SQL ile ilgilenir.

| Paket | İçerik |
|---|---|
| `com.anilcay.wallet.auth` | Kayıt, giriş, token üretimi, `User` |
| `com.anilcay.wallet.wallet` | Bakiye, para yükleme, işlem geçmişi, `Wallet`, `LedgerEntry` |
| `com.anilcay.wallet.transfer` | Transfer, günlük limit, `Transfer` |
| `com.anilcay.wallet.idempotency` | `Idempotency-Key` kaydı; yükleme ve transfer ortak kullanır |
| `com.anilcay.wallet.common` | Güvenlik ayarı, saat, hata yanıtları |

## 2. Sürümler

27 Aralık 2026'da resmî kaynaklardan doğrulandı.

| Bileşen | Sürüm | Kaynak |
|---|---|---|
| Java | 21 (LTS) | Spring Boot 4.2, Java 17–27 destekler: [sistem gereksinimleri](https://docs.spring.io/spring-boot/system-requirements.html) |
| Spring Boot | 4.2.1 | [Sürümler](https://github.com/spring-projects/spring-boot/releases); ücretsiz destek [31.12.2027'ye kadar](https://api.spring.io/projects/spring-boot/generations) |
| springdoc-openapi | 3.3.1 | [Uyumluluk tablosu](https://springdoc.org/): Boot 4.2.x için 3.2.1 – 3.3.x |
| Maven (Wrapper ile) | 3.9.16 | [Maven Central](https://repo1.maven.org/maven2/org/apache/maven/apache-maven/maven-metadata.xml); 4.x henüz sürüm adayı |
| PostgreSQL | 18 | Yerelde 18.4, CI'da `postgres:18` |
| Flyway, JDBC sürücüsü, Hibernate, JUnit | Spring Boot'un yönettiği sürümler | Elle sürüm yazılmaz; Flyway için ayrıca `flyway-database-postgresql` modülü gerekir |

## 3. Uç noktalar

Bütün gövdeler JSON'dur. Tutarlar JSON sayısıdır ve yanıtta iki ondalıkla yazılır (`100.00`). Zamanlar UTC ISO-8601'dir (`2026-12-27T09:30:00.123456Z`).

| Yöntem ve yol | Token | `Idempotency-Key` | Başarı |
|---|---|---|---|
| `POST /api/auth/register` | – | – | 201 |
| `POST /api/auth/login` | – | – | 200 |
| `GET /api/wallets/{walletNumber}` | ✔ | – | 200 |
| `POST /api/wallets/{walletNumber}/deposits` | ✔ | ✔ | 201 |
| `GET /api/wallets/{walletNumber}/transactions` | ✔ | – | 200 |
| `POST /api/transfers` | ✔ | ✔ | 201 |

Token istemeyen diğer yollar: `/swagger-ui.html`, `/swagger-ui/**`, `/v3/api-docs/**`, `/actuator/health`. Geri kalan her yol token ister.

### 3.1 Kayıt

`POST /api/auth/register`

```json
{ "email": "ayse@example.com", "password": "en-az-8-karakter" }
```

201:

```json
{ "email": "ayse@example.com", "walletNumber": "483920175566" }
```

- E-posta geçerli biçimde ve en çok 254 karakterdir. Baştaki ve sondaki boşluk silinir, `Locale.ROOT` ile küçük harfe çevrilip saklanır. (Türkçe Windows'ta varsayılan dil `I` harfini `ı` yapar.)
- Parola en az 8 karakter, UTF-8 olarak en çok 72 bayttır; BCrypt'in sınırı budur.
- Kullanıcı ve cüzdanı aynı transaction'da oluşur. Bakiye 0.00'dır.
- Cüzdan numarası `SecureRandom` ile üretilen, ilk hanesi 0 olmayan 12 hanelik sayıdır.
- Aynı e-postayla eşzamanlı kayıtta yalnızca biri başarılı olur, diğeri 409 alır.

### 3.2 Giriş

`POST /api/auth/login`, gövde kayıttakiyle aynı. 200:

```json
{ "accessToken": "eyJ...", "tokenType": "Bearer", "expiresIn": 900, "walletNumber": "483920175566" }
```

- Token HS256 ile imzalanır, `sub` alanında kullanıcı kimliği vardır, süresi 15 dakikadır (`JWT_TTL`). Süre denetiminde tolerans yoktur.
- Kayıtlı olmayan e-posta ile yanlış parola aynı 401 `INVALID_CREDENTIALS` yanıtını alır.
- Bozuk veya süresi dolmuş token, token istemeyen yollarda da 401 alır; bu yollara token gönderilmemelidir.
- Refresh token yoktur; süre dolunca yeniden giriş yapılır.

### 3.3 Cüzdan

`GET /api/wallets/{walletNumber}` → 200:

```json
{ "walletNumber": "483920175566", "balance": 250.00, "currency": "TRY" }
```

Cüzdan yoksa **veya başkasınınsa** yanıt aynıdır: 404 `WALLET_NOT_FOUND`. Bu kural `/deposits` ve `/transactions` için de geçerlidir.

### 3.4 Para yükleme (simüle)

`POST /api/wallets/{walletNumber}/deposits`

```json
{ "amount": 250.00 }
```

201, yeni işlem (bkz. 3.7). Yükleme günlük transfer limitine sayılmaz.

### 3.5 Transfer

`POST /api/transfers`

```json
{ "receiverWalletNumber": "719305528841", "amount": 40.00 }
```

`receiverWalletNumber` zorunludur, 12 hanedir ve 0 ile başlamaz; aykırıysa 400 `VALIDATION_ERROR`.

201, gönderenin işlemi (bkz. 3.7). Gönderen cüzdan gövdede yer almaz, token'daki kullanıcıdan bulunur. Alıcının bakiyesi yanıtta hiçbir zaman görünmez.

### 3.6 İşlem geçmişi

`GET /api/wallets/{walletNumber}/transactions?from=2026-12-01&to=2026-12-31&page=0&size=20`

| Parametre | Kural |
|---|---|
| `from`, `to` | İsteğe bağlı, `YYYY-MM-DD`, Europe/Istanbul gününe göre, ikisi de dahil. `from > to` ise 400 |
| `page` | 0'dan başlar, varsayılan 0, negatifse 400 |
| `size` | Varsayılan 20, 1–100 dışındaysa 400 |

```json
{ "items": [ { "...": "3.7'deki işlem" } ], "page": 0, "size": 20, "totalItems": 1, "totalPages": 1 }
```

Sıralama yeniden eskiyedir: `createdAt` azalan, eşitse `id` azalan.

### 3.7 İşlem

Yükleme, transfer ve geçmiş aynı biçimi döndürür. Bir işlem, tek bir hareket kaydının (`ledger_entries`) görünümüdür:

```json
{
  "id": 42,
  "type": "TRANSFER_OUT",
  "amount": -40.00,
  "balanceAfter": 210.00,
  "counterpartyWalletNumber": "719305528841",
  "transferId": 7,
  "createdAt": "2026-12-27T09:30:00.123456Z"
}
```

| `type` | `amount` | `counterpartyWalletNumber`, `transferId` |
|---|---|---|
| `DEPOSIT` | artı | `null` |
| `TRANSFER_OUT` | eksi | dolu |
| `TRANSFER_IN` | artı | dolu |

## 4. Kurallar

### 4.1 Tutar

`BigDecimal` ve `NUMERIC(19,2)`. İstekte zorunludur, sıfırdan büyüktür, en çok 12 tam ve 2 ondalık hane içerir. `10.001` da `10.000` da reddedilir. Aykırı tutar: 400 `VALIDATION_ERROR`.

12 tam hane sınırı, tek bir tutarın `NUMERIC(19,2)` kolonunu taşırmasını önler. Bir bakiyenin taşması için en büyük tutarın 100.000 kereden fazla yüklenmesi gerekir; o durumda işlem geri alınır ve 500 döner.

### 4.2 Idempotency

- Başlık zorunludur: 1–64 karakter, yalnızca harf, rakam, `-` ve `_`. Eksik veya geçersizse 400 `IDEMPOTENCY_KEY_INVALID`. İstemciye UUID önerilir.
- Anahtar kullanıcıya özeldir; iki farklı kullanıcı aynı anahtarı kullanabilir.
- Anahtarla birlikte isteğin kısa özeti saklanır: `DEPOSIT|<cüzdan>|<tutar>` veya `TRANSFER|<alıcı>|<tutar>`. Tutar iki ondalığa getirilir, yani `100` ile `100.00` aynı istektir.
- Aynı anahtar ve aynı özet: ilk işlemin yanıtı, aynı durum koduyla (201) ve aynı gövdeyle döner. Bakiye sonradan değişmiş olsa bile `balanceAfter` ilk değerdir.
- Aynı anahtar ve farklı özet (yükleme için kullanılan anahtarı transferde kullanmak dahil): 409 `IDEMPOTENCY_KEY_CONFLICT`.
- Yalnızca **başarılı** istek anahtarı tüketir. Hata alan istek geri alınır, aynı anahtar yeniden kullanılabilir.

### 4.3 Transferin adımları

Hepsi tek transaction'dadır (`READ COMMITTED`):

1. Gövde ve başlık doğrulanır; alıcı kendi cüzdanıysa 422 `SELF_TRANSFER`.
2. `INSERT INTO idempotency_keys ... ON CONFLICT DO NOTHING`. Aynı anahtarla eşzamanlı ikinci istek burada, birincinin transaction'ı bitene kadar bekler.
   - Satır eklenmediyse kayıtlı istek okunur: özet aynıysa ilk sonuç döner, farklıysa 409.
3. İki cüzdanın **yalnızca kimliği** okunur. Alıcı yoksa 404 `RECEIVER_NOT_FOUND`.
4. İki cüzdan, küçük kimlikten büyüğe doğru `SELECT ... FOR UPDATE` ile kilitlenir.
5. Şimdiki zaman kilitten **sonra** okunur (mikrosaniyeye kırpılır); limitin günü ve `createdAt` bu değerden gelir.
6. Bakiye yetmiyorsa 422 `INSUFFICIENT_BALANCE`.
7. Bugün gönderilen toplam + tutar limiti aşıyorsa 422 `DAILY_LIMIT_EXCEEDED`. İki hata birden varsa bakiye hatası döner.
8. Bakiyeler, transfer kaydı ve iki hareket yazılır; anahtar satırı gönderenin hareketine bağlanır.

3. adımda yalnızca kimlik okunur, çünkü kilitten önce yüklenen `Wallet` nesnesi Hibernate'in oturum belleğinde kalır ve kilitten sonra eski bakiyeyle geri gelebilir.

Kilit sorgusu native SQL ile açıkça yazılır: Hibernate'in PostgreSQL'de `PESSIMISTIC_WRITE` için ürettiği ifade `FOR UPDATE` değil, `FOR NO KEY UPDATE`'tir.

Yükleme aynı akışın tek cüzdanlı hâlidir: cüzdanın sahibi doğrulanır, 2. adım, kilit, bakiye, tek artı hareket.

### 4.4 Günlük limit

- Varsayılan 10.000,00 TL; `DAILY_TRANSFER_LIMIT` ortam değişkeniyle bütün kullanıcılar için ayarlanır.
- Gün, Europe/Istanbul saatiyle 00:00'da başlar. Toplam, `TRANSFER_OUT` hareketlerinden hesaplanır; ayrı sayaç tutulmaz.
- Limite tam eşit toplam kabul edilir.

### 4.5 Yetki ve gizlilik

- Kullanıcı yalnızca kendi cüzdanını, bakiyesini ve işlemlerini görür.
- Yığın izi, SQL, tablo veya kısıt adı yanıtta yer almaz.
- Parola, token ve anahtarlar loglanmaz.

## 5. Hatalar

Bütün hatalar `application/problem+json` (`ProblemDetail`) döner; güvenlik filtresinden gelen 401 dahil. İki istisna vardır: Tomcat'in uygulamaya ulaştırmadan reddettiği istekler (örneğin çok büyük başlık) ve `/error` yolunun doğrudan çağrılması. Sabit alan `code`'dur, `detail` İngilizce açıklamadır:

```json
{
  "type": "about:blank",
  "title": "Unprocessable Content",
  "status": 422,
  "detail": "Balance is not sufficient for this transfer.",
  "instance": "/api/transfers",
  "code": "INSUFFICIENT_BALANCE"
}
```

`title` HTTP durumunun adıdır ve çerçeve sürümüyle değişebilir; testler `status` ve `code` alanlarına bakar. `VALIDATION_ERROR` alan hatalarını da taşır: `"errors": [{ "field": "amount", "message": "..." }]`.

| Durum | `code` | Ne zaman |
|---|---|---|
| 400 | `VALIDATION_ERROR` | Alan veya sorgu parametresi kurala aykırı ya da yanlış türde (`"amount": "10"`) |
| 400 | `MALFORMED_REQUEST` | Gövde yok veya okunamayan JSON |
| 400 | `IDEMPOTENCY_KEY_INVALID` | Başlık eksik veya geçersiz |
| 401 | `UNAUTHORIZED` | Token yok, bozuk veya süresi dolmuş |
| 401 | `INVALID_CREDENTIALS` | E-posta veya parola yanlış |
| 404 | `WALLET_NOT_FOUND` | Cüzdan yok veya başkasının |
| 404 | `RECEIVER_NOT_FOUND` | Alıcı cüzdan yok |
| 404 | `NOT_FOUND` | Böyle bir yol yok (geçerli token ile) |
| 405 | `METHOD_NOT_ALLOWED` | Yol var, yöntem yanlış |
| 406 | `NOT_ACCEPTABLE` | İstemci JSON kabul etmiyor; istek hiç işlenmez |
| 409 | `EMAIL_ALREADY_EXISTS` | E-posta kayıtlı |
| 409 | `IDEMPOTENCY_KEY_CONFLICT` | Anahtar farklı bir istekle kullanılmış |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Gövde JSON değil |
| 422 | `INSUFFICIENT_BALANCE` | Bakiye yetersiz |
| 422 | `DAILY_LIMIT_EXCEEDED` | Günlük limit aşılıyor |
| 422 | `SELF_TRANSFER` | Gönderen ve alıcı aynı cüzdan |
| 500 | `INTERNAL_ERROR` | Beklenmeyen hata; ayrıntı yalnızca logda |

## 6. Veritabanı şeması

Şema Flyway ile kurulur, Hibernate yalnızca doğrular (`ddl-auto=validate`).

```sql
CREATE TABLE users (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email         VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_users_email UNIQUE (email)
);

CREATE TABLE wallets (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id       BIGINT        NOT NULL REFERENCES users (id),
    wallet_number VARCHAR(12)   NOT NULL,
    balance       NUMERIC(19,2) NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_wallets_user UNIQUE (user_id),
    CONSTRAINT uq_wallets_number UNIQUE (wallet_number),
    CONSTRAINT ck_wallets_number CHECK (wallet_number ~ '^[1-9][0-9]{11}$'),
    CONSTRAINT ck_wallets_balance CHECK (balance >= 0)
);

CREATE TABLE transfers (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sender_wallet_id   BIGINT        NOT NULL REFERENCES wallets (id),
    receiver_wallet_id BIGINT        NOT NULL REFERENCES wallets (id),
    amount             NUMERIC(19,2) NOT NULL,
    created_at         TIMESTAMPTZ   NOT NULL,
    CONSTRAINT ck_transfers_amount CHECK (amount > 0),
    CONSTRAINT ck_transfers_not_self CHECK (sender_wallet_id <> receiver_wallet_id)
);

CREATE TABLE ledger_entries (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    wallet_id     BIGINT        NOT NULL REFERENCES wallets (id),
    transfer_id   BIGINT        REFERENCES transfers (id),
    type          VARCHAR(20)   NOT NULL,
    amount        NUMERIC(19,2) NOT NULL,
    balance_after NUMERIC(19,2) NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_ledger_transfer_type UNIQUE (transfer_id, type),
    CONSTRAINT ck_ledger_balance_after CHECK (balance_after >= 0),
    CONSTRAINT ck_ledger_type CHECK (
        (type = 'DEPOSIT'      AND amount > 0 AND transfer_id IS NULL) OR
        (type = 'TRANSFER_IN'  AND amount > 0 AND transfer_id IS NOT NULL) OR
        (type = 'TRANSFER_OUT' AND amount < 0 AND transfer_id IS NOT NULL)
    )
);

CREATE INDEX ix_ledger_wallet_created ON ledger_entries (wallet_id, created_at DESC, id DESC);

CREATE TABLE idempotency_keys (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES users (id),
    idempotency_key VARCHAR(64)  NOT NULL,
    request_summary VARCHAR(100) NOT NULL,
    ledger_entry_id BIGINT       REFERENCES ledger_entries (id),
    created_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_idempotency_user_key UNIQUE (user_id, idempotency_key)
);
```

- `wallets.balance` hızlı okuma içindir; doğruluğun kaynağı hareketlerdir. İkisinin eşitliğini testler denetler.
- `ledger_entry_id` boş olabilir, çünkü anahtar satırı işlemden önce eklenir. Aynı transaction'da doldurulduğu için commit edilmiş satırda boş kalmaz.
- Para birimi kolonu yoktur; sistem yalnızca TRY çalışır.
- Hareketler güncellenmez ve silinmez. Bunu uygulama kodu sağlar, veritabanı zorlamaz (bilinen sınır).

## 7. Ayarlar

| Ortam değişkeni | Varsayılan | Açıklama |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/wallet` | Geliştirme veritabanı |
| `DB_USERNAME` | `wallet_app` | |
| `DB_PASSWORD` | yok, zorunlu | |
| `JWT_SECRET` | yok, zorunlu | En az 32 bayt; kısaysa uygulama açılmaz |
| `JWT_TTL` | `15m` | Token süresi |
| `DAILY_TRANSFER_LIMIT` | `10000.00` | |
| `TEST_DB_URL` | `jdbc:postgresql://localhost:5432/wallet_test` | Yalnızca testler kullanır |

## 8. Testler

- Testler API üzerinden, gerçek PostgreSQL'de çalışır. Test metodu `@Transactional` değildir.
- Eşzamanlı testlerde istekler ayrı thread'lerden, aynı anda başlatılır; her biri kendi transaction'ında çalışır.
- Veritabanı adı `_test` ile bitmiyorsa Flyway çalışmadan ve hiçbir tablo temizlenmeden test durur.

| Kural | Koruyan test |
|---|---|
| Para tipi | Üç ondalıklı, sıfır, negatif, eksik ve çok büyük tutar 400 alır; bakiye değişmez |
| Hareket kaydı | Yükleme 1, transfer 2 hareket yazar. Her para testinin sonunda bütün cüzdanlarda bakiye = hareketlerin toplamı |
| Atomiklik | Test, `TRANSFER_IN` eklenirken hata veren geçici bir veritabanı tetikleyicisi kurar: 500 döner, bakiye, hareket, transfer ve anahtar kaydı değişmez |
| Eşzamanlılık | 100 TL'den aynı anda 20 × 10 TL: tam 10 başarılı, 10 adet 422, bakiye 0 |
| Deadlock yok | A→B ve B→A eşzamanlı çok sayıda transfer: hepsi başarılı, toplam para aynı |
| Negatif bakiye yok | Serviste 422; doğrudan SQL ile eksi bakiye yazmak `CHECK` kısıtına takılır |
| Idempotency | Tekrar aynı yanıtı alır; farklı gövde 409; eşzamanlı kopyalarda tek transfer; hatalı istek anahtarı tüketmez |
| Günlük limit | Limite eşit kabul, 0,01 fazlası ret; eşzamanlı isteklerle aşılamaz; Istanbul gece yarısında sıfırlanır |
| Yetki | Başkasının cüzdanı, yüklemesi ve geçmişi 404; tokensız, bozuk ve süresi dolmuş token 401; kendine transfer 422 |
| 406 | JSON kabul etmeyen istemcinin yükleme, transfer ve kayıt isteği hiçbir şeyi değiştirmez |
| Hatalar | Beklenmeyen hatada yanıtta SQL, kısıt adı veya yığın izi yok |
| Test güvenliği | Adı `_test` ile bitmeyen veritabanı reddedilir |

## 9. Kod kuralları

- Şimdiki zaman her yerde (token üretimi ve doğrulaması dahil) tek `java.time.Clock` bean'inden okunur; `Instant.now()` doğrudan çağrılmaz. Testler bu bean'i değiştirir.
- Uygulama ayarları `app.jwt.secret`, `app.jwt.ttl` ve `app.daily-transfer-limit` adlarıyla `application.yml` içindedir.
- İş kuralı hataları tek bir `ApiException(ErrorCode)` ile fırlatılır; HTTP durumu ve `code` `ErrorCode` enum'ından gelir. `ProblemDetail`'e çeviren tek yer `GlobalExceptionHandler`'dır.
- İstek ve yanıtlar `record`'dur, entity dışarı verilmez. Kod ve yorumlar İngilizcedir; yorum yalnızca nedeni açıklar.
- Servis arayüzü, mapper kütüphanesi, Lombok ve genel amaçlı temel sınıf yoktur.
