# Dijital Cüzdan ve Para Transferi Sistemi

[![CI](https://github.com/anilcay/Dijital-C-zdan-ve-Para-Transferi-Sistemi/actions/workflows/ci.yml/badge.svg)](https://github.com/anilcay/Dijital-C-zdan-ve-Para-Transferi-Sistemi/actions/workflows/ci.yml)

Kullanıcıların kayıt olup TRY cüzdanı açtığı, cüzdanına simüle para yüklediği ve cüzdan numarasıyla birbirine para gönderdiği bir REST API.

Projenin odağı özellik sayısı değil, doğruluk: **eşzamanlı istekler, tekrar gönderimler ve hatalar altında para kaybolmaz ve çoğalmaz.** Bu, gerçek PostgreSQL üzerinde çalışan testlerle denetlenir.

- Her para hareketi kayıt altındadır; bir cüzdanın bakiyesi her zaman hareketlerinin toplamına eşittir.
- Transferde iki cüzdan sabit sırayla kilitlenir; karşılıklı transferler deadlock oluşturmaz.
- `Idempotency-Key` sayesinde tekrar gönderilen istek parayı ikinci kez taşımaz.
- Günlük transfer limiti (varsayılan 10.000 TL) eşzamanlı isteklerle aşılamaz.

**Teknolojiler:** Java 21, Spring Boot 4.2, Spring Security (JWT), Spring Data JPA, PostgreSQL 18, Flyway, JUnit, springdoc-openapi, Maven Wrapper, GitHub Actions.

## Mimari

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

Uç noktalar, hata kodları, kurallar ve veritabanı şeması: [docs/sozlesme.md](docs/sozlesme.md). Kararların nedenleri: [docs/mulakat-notlari.md](docs/mulakat-notlari.md).

## Kurulum (Windows, Docker'sız)

Gerekenler: **Java 21**, **PostgreSQL 18** ve **Git**. Maven kurmanız gerekmez, proje kendi sürümünü indirir. Komutlar PowerShell içindir.

**1. Projeyi indirin.** OneDrive ile eşitlenmeyen bir klasör seçin; `.env` dosyası parola içerir.

```powershell
git clone https://github.com/anilcay/Dijital-C-zdan-ve-Para-Transferi-Sistemi.git dijital-cuzdan
cd dijital-cuzdan
```

**2. Java sürümünü kontrol edin.** Maven, `JAVA_HOME` değişkenindeki Java'yı kullanır.

```powershell
.\mvnw.cmd -v
```

Çıktıda `Java version: 21` görmüyorsanız bu terminal için ayarlayın (yolu kendi kurulumunuza göre değiştirin):

```powershell
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-21.0.13.21-hotspot"
```

**3. Veritabanlarını oluşturun.** pgAdmin'de PostgreSQL 18 sunucusuna `postgres` kullanıcısıyla bağlanın, `postgres` veritabanında Query Tool'u açın ve [db/kurulum.sql](db/kurulum.sql) içeriğini yapıştırın. `BURAYA_PAROLA_YAZIN` yerine bir parola yazın ve ifadeleri **tek tek** seçip F5 ile çalıştırın. Betik `wallet_app` kullanıcısını, `wallet` ve `wallet_test` veritabanlarını oluşturur.

**4. Ayar dosyasını hazırlayın.**

```powershell
Copy-Item .env.example .env
notepad .env
```

`DB_PASSWORD` satırına 3. adımdaki parolayı, `JWT_SECRET` satırına en az 32 karakterlik rastgele bir değer yazın. Dosyanın içinde anahtar üretme komutu vardır. `.env` Git'e girmez.

**5. Uygulamayı başlatın.** Tabloları Flyway ilk açılışta oluşturur.

```powershell
.\mvnw.cmd spring-boot:run
```

Uygulama <http://localhost:8080> adresinde açılır. Swagger UI: <http://localhost:8080/swagger-ui.html>. Durdurmak için Ctrl+C.

## Kurulum (Docker)

`.env` dosyasını 4. adımdaki gibi hazırlayın, sonra:

```powershell
docker compose up --build
```

> Docker dosyaları geliştirme bilgisayarında **denenmedi**. Her değişiklikte GitHub Actions'ta derlenir, ayağa kaldırılır ve sağlık kontrolünden geçirilir.

## Örnek istekler

Uygulama açıkken ikinci bir PowerShell penceresinde sırayla çalıştırın. Aynı adımları Swagger UI'da da yapabilirsiniz: giriş yanıtındaki `accessToken` değerini **Authorize** düğmesine yapıştırın.

```powershell
$api = "http://localhost:8080/api"
$json = "application/json"

# İki kullanıcı oluştur
$ayse = @{ email = "ayse@example.com"; password = "ayse-parola-1" } | ConvertTo-Json
$mehmet = @{ email = "mehmet@example.com"; password = "mehmet-parola-1" } | ConvertTo-Json
Invoke-RestMethod "$api/auth/register" -Method Post -ContentType $json -Body $ayse
$alici = Invoke-RestMethod "$api/auth/register" -Method Post -ContentType $json -Body $mehmet

# Ayşe olarak giriş yap
$giris = Invoke-RestMethod "$api/auth/login" -Method Post -ContentType $json -Body $ayse
$token = @{ Authorization = "Bearer $($giris.accessToken)" }

# 250 TL yükle
$anahtar = @{ "Idempotency-Key" = [guid]::NewGuid().ToString() }
Invoke-RestMethod "$api/wallets/$($giris.walletNumber)/deposits" -Method Post -ContentType $json -Headers ($token + $anahtar) -Body '{"amount": 250.00}'

# Mehmet'e 40 TL gönder
$anahtar = @{ "Idempotency-Key" = [guid]::NewGuid().ToString() }
$transfer = @{ receiverWalletNumber = $alici.walletNumber; amount = 40.00 } | ConvertTo-Json
Invoke-RestMethod "$api/transfers" -Method Post -ContentType $json -Headers ($token + $anahtar) -Body $transfer

# Aynı isteği aynı anahtarla tekrarla: aynı yanıt döner, para ikinci kez gitmez
Invoke-RestMethod "$api/transfers" -Method Post -ContentType $json -Headers ($token + $anahtar) -Body $transfer

# Bakiye (210) ve işlem geçmişi
Invoke-RestMethod "$api/wallets/$($giris.walletNumber)" -Headers $token
(Invoke-RestMethod "$api/wallets/$($giris.walletNumber)/transactions?page=0&size=10" -Headers $token).items
```

Örnekleri ikinci kez çalıştırırsanız kayıt adımları 409 `EMAIL_ALREADY_EXISTS` döner; e-postaları değiştirin.

Hatalar `application/problem+json` biçimindedir ve sabit bir `code` taşır, örneğin `INSUFFICIENT_BALANCE`. Tam liste [sözleşmede](docs/sozlesme.md#5-hatalar).

## Testler

```powershell
.\mvnw.cmd verify
```

Testler uygulamayı gerçekten başlatır, HTTP ile çağırır ve `wallet_test` veritabanında çalışır. **Bu veritabanındaki tablolar her testten önce temizlenir.** Adı `_test` ile bitmeyen bir veritabanına bağlanılırsa testler hiçbir şeye dokunmadan durur. H2 kullanılmaz, çünkü PostgreSQL'in kilit davranışını kanıtlamaz.

Öne çıkan senaryolar:

| Senaryo | Beklenen |
|---|---|
| 100 TL bakiyeden aynı anda 20 × 10 TL transfer | Tam 10'u başarılı, bakiye 0 |
| A→B ve B→A eşzamanlı çok sayıda transfer | Deadlock yok, toplam para aynı |
| Aynı `Idempotency-Key` ile eşzamanlı istekler | Tek transfer |
| Eşzamanlı isteklerle günlük limiti zorlamak | Limit aşılmaz |
| Transferin ortasında veritabanı hatası | Hiçbir şey yazılmaz |
| Başkasının cüzdanına erişim | 404 |

Aynı testler GitHub Actions'ta `postgres:18` servis konteyneriyle çalışır.

## Bilinen sınırlar

- Para yükleme simüledir; gerçek banka veya kart bağlantısı yoktur.
- Refresh token, çıkış ve parola sıfırlama yoktur. Token 15 dakika geçerlidir ve erken iptal edilemez.
- Kayıt ve girişte hız sınırı yoktur; BCrypt bilerek yavaş olduğu için çok sayıda istek sunucuyu yorabilir. Kayıtta alınan 409, bir e-postanın kayıtlı olduğunu belli eder.
- Yalnızca HTTP konuşur; gerçek ortamda önünde TLS sonlandıran bir sunucu gerekir.
- Günlük limit bütün kullanıcılar için aynıdır.
- Hareketlerin değiştirilmemesini uygulama kodu sağlar; veritabanı kullanıcısı tabloların sahibi olduğu için teknik olarak değiştirebilir.
- `idempotency_keys` tablosu temizlenmez, zamanla büyür.
- Tek uygulama kopyasıyla denenmiştir. Kilitler ve kısıtlar veritabanında olduğu için birden çok kopyada da çalışması beklenir, ama bu test edilmemiştir.
