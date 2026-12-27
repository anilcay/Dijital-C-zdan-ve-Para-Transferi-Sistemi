# Mülakat notları

Yollar `src/main/java/com/anilcay/wallet/` klasörüne göredir.

## Kararlar

### 1. Bakiye hem kolonda hem hareketlerde tutulur

- **Neden:** Hareketler paranın geçmişidir ve doğruluğun kaynağıdır. `wallets.balance` ise hızlı okumak ve kilitlemek içindir. İkisi aynı transaction'da yazılır.
- **Alternatif:** Bakiyeyi her seferinde hareketlerden toplamak. Tutarsızlık olamaz, ama hareket sayısı arttıkça yavaşlar ve `CHECK (balance >= 0)` yazılamaz.
- **Yeri:** `wallet/Wallet.java`, `wallet/LedgerEntry.java`. Eşitliği her testten sonra `IntegrationTest.everyBalanceEqualsItsLedger` denetler.

### 2. Kötümser kilit (`SELECT ... FOR UPDATE`)

- **Neden:** Aynı cüzdana gelen istekler sıraya girer; bakiye ve limit kontrolü güncel veriyle yapılır.
- **Alternatif:** `@Version` ile iyimser kilit. Çakışma azsa iyidir, ama çakışınca hata verir ve yeniden deneme kodu ister. Günlük limit gibi birden çok satıra bakan bir kuralı da kendiliğinden korumaz.
- **Yeri:** `wallet/WalletRepository.java`, `lockById`. Sorgu native yazılır, çünkü Hibernate'in `PESSIMISTIC_WRITE` kilidi PostgreSQL'de `FOR NO KEY UPDATE` üretir.

### 3. Kilitler her zaman küçük kimlikten büyüğe alınır

- **Neden:** A→B ve B→A aynı anda gelirse, herkes kendi cüzdanını önce kilitlediğinde biri A'yı, diğeri B'yi tutup birbirini bekler. Sabit sırayla bu döngü oluşamaz.
- **Alternatif:** Deadlock'u PostgreSQL'in bulup birini iptal etmesine bırakmak ve isteği yeniden denemek. Çalışır, ama gereksiz hata ve gecikme üretir.
- **Yeri:** `transfer/TransferService.java`, `Math.min` ve `Math.max` satırları.

### 4. Kilitten önce yalnızca kimlik okunur

- **Neden:** Kilitten önce `Wallet` nesnesi yüklenirse Hibernate onu oturum belleğinde tutar. Kilit sorgusu aynı nesneyi eski bakiyesiyle geri verebilir ve kontrol eski veriyle yapılır.
- **Alternatif:** Kilitten sonra `entityManager.refresh`. Doğru çalışır, ama unutulması kolaydır.
- **Yeri:** `wallet/WalletRepository.java`, `findIdByWalletNumber`.

### 5. Idempotency anahtarı işlemle aynı transaction'da saklanır

- **Neden:** İşlem geri alınırsa anahtar da geri alınır; "anahtar var ama işlem yok" durumu oluşmaz. Eşzamanlı ikinci istek, benzersizlik kısıtı sayesinde birincinin bitmesini bekler.
- **Alternatif:** Anahtarı Redis gibi ayrı bir yerde tutmak. İki sistem arasında atomiklik kaybolur ve projeye yeni bir bağımlılık girer.
- **Yeri:** `idempotency/IdempotencyRepository.java`, `insertIfAbsent` (`ON CONFLICT DO NOTHING`).

### 6. İlk yanıt JSON olarak değil, harekete bağlantı olarak saklanır

- **Neden:** Hareket kaydı değişmez; yanıt ondan her zaman aynı biçimde yeniden üretilir. Veri iki kez saklanmaz.
- **Alternatif:** Yanıt gövdesini metin olarak saklamak. Her tür yanıta uyar, ama aynı bilgiyi kopyalar.
- **Yeri:** `idempotency_keys.ledger_entry_id`, `TransactionResponse.of`.

### 7. Günlük limit için sayaç tutulmaz

- **Neden:** Bugünkü giden transferler toplanır. Gece yarısı sıfırlama işi ve hareketlerden sapabilecek ikinci bir sayı yoktur. Gönderenin satırı kilitli olduğu için toplam o anda değişemez.
- **Alternatif:** Gün başına sayaç satırı. Günde binlerce işlem yapan bir cüzdanda daha hızlı olur.
- **Yeri:** `transfer/TransferService.java`, `sentOnDayOf`; gün hesabı `common/IstanbulTime.java`.

### 8. Kurallar veritabanında da vardır

- **Neden:** Serviste bir hata olsa bile veritabanı eksi bakiyeyi, kendine transferi ve yanlış işaretli hareketi reddeder.
- **Alternatif:** Yalnızca Java kontrolü. Koddaki tek bir hata veriyi bozabilir.
- **Yeri:** `src/main/resources/db/migration/V1__create_schema.sql`, `CHECK` kısıtları.

### 9. Başkasının cüzdanı 404 döner

- **Neden:** Cüzdan, numara ve sahip birlikte aranır; "yok" ile "senin değil" aynı yanıttır. Kontrol tek sorgudadır, unutulamaz.
- **Alternatif:** 403. Daha açık bir mesajdır, ama cüzdanın var olduğunu söyler. (Transfer yanıtı bir numaranın var olup olmadığını yine de belli eder.)
- **Yeri:** `wallet/WalletRepository.java`, `findByWalletNumberAndUserId`.

### 10. Testler gerçek PostgreSQL ve gerçek HTTP kullanır

- **Neden:** Kilit, `ON CONFLICT` ve kısıt davranışı veritabanına özgüdür. Her istek kendi thread'inde ve transaction'ında çalışır.
- **Alternatif:** H2 daha hızlıdır ama bu davranışı kanıtlamaz. Testcontainers iyi bir seçenektir, ama Docker ister.
- **Yeri:** `src/test/java/com/anilcay/wallet/support/IntegrationTest.java`.

### 11. JSON kabul etmeyen istemci, işlem yapılmadan reddedilir

- **Neden:** Spring, `Accept` başlığını normalde yanıtı yazarken denetler; o anda transaction commit edilmiştir. Para gitmiş, ama istemci 406 almış olurdu. İnceleme sırasında bulundu; controller'lardaki `produces` ile istek metoda hiç girmeden reddedilir.
- **Alternatif:** Başlığı yok sayıp her zaman JSON dönmek. O da güvenlidir, ama istemcinin isteğine aykırıdır.
- **Yeri:** `transfer/TransferController.java`; testi `ErrorResponseTest.requestThatDoesNotAcceptJsonChangesNothing`.

## Sorular ve kısa cevaplar

**1. 100 TL'si olan biri aynı anda 20 tane 10 TL'lik transfer gönderirse ne olur?**
Her istek gönderenin satırını kilitlemek ister, yani sıraya girerler. Her biri kilitten sonra güncel bakiyeyi görür. İlk 10'u geçer, kalan 10'u 422 `INSUFFICIENT_BALANCE` alır, bakiye 0 olur. `TransferConcurrencyTest.balanceIsNeverSpentTwice` bunu dener.

**2. Deadlock'u nasıl önledin ve çalıştığını nereden biliyorsun?**
İki cüzdanı her zaman küçük kimlikten başlayarak kilitliyorum. Test, iki yönde 100 eşzamanlı transfer yapıyor. Kilit sırasını bilerek bozduğumda aynı test PostgreSQL'in `deadlock detected` hatasıyla kırmızıya dönüyor.
(Mülakattan önce kendin dene: `TransferService` içindeki `Math.min(...)` yerine `senderId`, `Math.max(...)` yerine `receiverId` yaz, `.\mvnw.cmd test "-Dtest=TransferConcurrencyTest"` çalıştır, sonra `git restore src/main` ile geri al.)

**3. `@Transactional` tek başına yetmez mi?**
Hayır. Atomikliği sağlar, ama `READ COMMITTED` düzeyinde iki transaction aynı bakiyeyi okuyup ikisi de harcayabilir. Bunu satır kilidi önler. `SERIALIZABLE` da önlerdi, ama çakışan istekleri hatayla iptal eder ve yeniden deneme gerekir.

**4. İstemci yanıtı alamadan bağlantı koparsa ne yapmalı?**
Aynı isteği aynı `Idempotency-Key` ile yeniden göndermeli. İlk istek tamamlandıysa ilk sonuç döner, tamamlanmadıysa işlem şimdi yapılır. Para iki kez gitmez.

**5. Aynı anahtarla iki istek tam aynı anda gelirse?**
İkisi de `INSERT ... ON CONFLICT DO NOTHING` çalıştırır. Benzersizlik kısıtı yüzünden ikincisi birincinin transaction'ı bitene kadar bekler. Birinci commit ederse ikinci 0 satır ekler ve ilk sonucu okur. Birinci geri alınırsa ikinci satırı ekleyip işlemi yapar.

**6. Neden `double` değil `BigDecimal`?**
`double` ikilik tabandadır ve 0,1'i tam gösteremez; 0,1 + 0,2 tam 0,3 etmez. `BigDecimal` ve `NUMERIC(19,2)` ondalığı tam tutar. İkiden fazla ondalıklı tutarı yuvarlamak yerine reddediyorum, çünkü kullanıcının yazmadığı bir tutarı göndermek istemem.

**7. Günlük limit neden UTC gününe göre değil?**
Kullanıcı için gün, Türkiye saatiyle gece yarısı değişir; UTC'ye göre 03:00'te sıfırlanırdı. Zamanı UTC saklıyorum, yalnızca gün sınırını Europe/Istanbul ile hesaplıyorum. Saati kilitten sonra okuyorum; gece yarısını kilit beklerken geçiren istek yeni güne sayılıyor.

**8. JWT'nin eksisi ne, neden kısa ömürlü?**
Sunucu oturum tutmaz, ama verilen token süresi dolmadan iptal edilemez. Çalınan token'ın etkisini sınırlamak için süre 15 dakika. Gerçek bir üründe refresh token ve iptal listesi eklerdim. Kütüphanenin adında OAuth2 geçiyor, ama projede OAuth2 sunucusu yok; yalnızca token imzalama ve doğrulama kısmını kullanıyorum.

**9. Kullanıcı sayısı çok artarsa ilk nerede zorlanır?**
Kilit cüzdan başına olduğu için farklı kullanıcılar birbirini beklemez. Zorlanacak yer, çok kişinin aynı anda para gönderdiği tek bir cüzdandır (örneğin büyük bir satıcı), çünkü bütün transferler onun satırını bekler. Orada bakiyeyi parçalara bölmek veya alacak kayıtlarını toplu işlemek düşünülebilir. Bunları ölçmedim ve projede yok.

**10. Bu sisteme Kafka ile bildirim eklemek istesen nasıl yapardın?**
**Projede Kafka ve bildirim yok; bu yalnızca tasarım cevabıdır.** Transferin içinde doğrudan Kafka'ya yazmazdım: commit geri alınırsa olmamış bir transfer duyurulur, Kafka kapalıysa transfer de durur. Transactional outbox kullanırdım: transferle aynı transaction'da bir `outbox` satırı yazılır, ayrı bir süreç bu satırları Kafka'ya gönderip işaretler. Aynı mesaj birden çok kez gidebileceği için bildirim servisi `transferId` ile tekrarları ayıklar.
