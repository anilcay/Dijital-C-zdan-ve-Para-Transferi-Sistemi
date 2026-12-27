-- Dijital cüzdan: yerel PostgreSQL kurulumu. Yalnızca bir kez, yönetici (postgres) ile çalıştırılır.
--
-- pgAdmin'de adımları TEK TEK çalıştırın: ifadeyi seçin, F5'e basın, bitince sonrakine geçin.
-- Hepsi birden çalıştırılırsa "CREATE DATABASE cannot run inside a transaction block" hatası alınır.
--
-- Parolayı yalnızca pgAdmin penceresinde değiştirin; bu dosyaya kaydetmeyin, dosya public repodadır.

-- 1) Uygulama kullanıcısı: yönetici değildir, veritabanı veya kullanıcı oluşturamaz.
CREATE ROLE wallet_app LOGIN PASSWORD 'BURAYA_PAROLA_YAZIN'
    NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;

-- 2) Geliştirme veritabanı. Tabloları Flyway oluşturacağı için sahibi wallet_app'tir.
CREATE DATABASE wallet OWNER wallet_app ENCODING 'UTF8' TEMPLATE template0;

-- 3) Test veritabanı. Testler bu veritabanındaki tabloları her seferinde temizler.
CREATE DATABASE wallet_test OWNER wallet_app ENCODING 'UTF8' TEMPLATE template0;

-- 4) Bu iki veritabanına başka kullanıcılar bağlanamasın (yönetici hariç).
REVOKE CONNECT, TEMPORARY ON DATABASE wallet, wallet_test FROM PUBLIC;

-- 5) Kontrol: iki satır görünmeli, ikisinin de sahibi wallet_app olmalı.
SELECT datname, pg_get_userbyid(datdba) AS owner, pg_encoding_to_char(encoding) AS encoding
FROM pg_database
WHERE datname IN ('wallet', 'wallet_test')
ORDER BY datname;
