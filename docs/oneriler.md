# Öneriler

Durum: **uygulanacak** (ücretsiz, kapsamı büyütmüyor), **uygulandı** veya **onay bekliyor**.

## 1. Eşzamanlı kopyayı hata yakalayarak değil, `ON CONFLICT DO NOTHING` ile bulmak — uygulanacak

- **Mevcut yöntem:** Anahtarı eklemek, benzersizlik hatasını yakalayıp ilk sonucu okumak.
- **Öneri:** `INSERT ... ON CONFLICT DO NOTHING` ve eklenen satır sayısına bakmak. Güvence yine aynı benzersizlik kısıtıdır.
- **Neden daha iyi:** PostgreSQL'de kısıt hatası transaction'ı kullanılamaz hâle getirir; ilk sonucu okumak için ikinci bir transaction gerekir. `ON CONFLICT` ile hata oluşmaz, her şey tek transaction'da kalır.
- **Eksisi:** PostgreSQL'e özgü SQL'dir; başka veritabanına geçişte değişmesi gerekir.
- **Ücretsiz:** PostgreSQL'in kendi özelliği: [INSERT belgesi](https://www.postgresql.org/docs/18/sql-insert.html), [lisans](https://www.postgresql.org/about/licence/).

## 2. JWT için ayrı kütüphane yerine Spring Security'nin kendi desteği — uygulanacak

- **Mevcut yöntem:** Örneklerde yaygın olan `jjwt` kütüphanesi ve elle yazılmış bir token filtresi.
- **Öneri:** `spring-boot-starter-security-oauth2-resource-server` içindeki `NimbusJwtEncoder` ve `NimbusJwtDecoder`.
- **Neden daha iyi:** İmza ve süre denetimini hazır, bakımı yapılan kod üstlenir; elle güvenlik filtresi yazılmaz.
- **Eksisi:** Starter'ın adı OAuth2 içerir; projede OAuth2 sunucusu olmadığını mülakatta açıklamak gerekir.
- **Ücretsiz:** Spring Security Apache 2.0 lisanslıdır: [lisans](https://github.com/spring-projects/spring-security/blob/main/LICENSE.txt), [JWT belgesi](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html).

## 3. Yerel ayarları `.env` dosyasından okumak — uygulanacak

- **Mevcut yöntem:** Her terminalde ortam değişkenlerini elle tanımlamak.
- **Öneri:** `spring.config.import=optional:file:.env[.properties]`. Uygulama, testler ve Docker Compose aynı `.env` dosyasını okur; gerçek ortam değişkeni varsa o geçerlidir.
- **Neden daha iyi:** Kurulum "`.env.example` dosyasını kopyala, iki değeri doldur" adımına iner; ek kütüphane gerekmez.
- **Eksisi:** Dosya `.properties` kurallarıyla okunur; parolada `\` kullanılmamalıdır. Dosya diskte düz metindir, `.gitignore`'da olmalıdır.
- **Ücretsiz:** Spring Boot'un kendi özelliği: [harici ayar belgesi](https://docs.spring.io/spring-boot/reference/features/external-config.html), Apache 2.0.

## 4. Proje klasörünü OneDrive dışına taşımak — uygulandı

- **Mevcut yöntem:** Proje OneDrive ile eşitlenen masaüstü klasöründeydi.
- **Öneri:** `C:\dev\dijital-cuzdan` gibi OneDrive dışında, Türkçe karakter içermeyen bir klasör.
- **Neden daha iyi:** `.env` içindeki parola ve JWT anahtarı buluta kopyalanmaz. OneDrive, Maven'in sürekli yazıp sildiği `target/` dosyalarını eşitlemeye çalışıp kilitlemez.
- **Eksisi:** OneDrive yedeği kalkar; yedek GitHub'daki repodur.
- **Ücretsiz:** Yalnızca klasör değişikliğidir.
