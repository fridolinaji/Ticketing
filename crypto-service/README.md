# Crypto Service — permukaan `library/v1/*`

⭐ Service **terpisah** dari server ticketing. Satu-satunya komponen yang
memegang master key kartu (MK / MC / WK).

> Lihat `docs/crypto-service/Kontrak-Library-Crypto.md` untuk kontrak lengkap
> (terverifikasi byte-per-byte dari DEX APK loket existing).

## Kenapa terpisah

| Service | Secret |
|:--|:--|
| Server ticketing | token device, kredensial DB |
| ⭐ Crypto service | ⭐ **MK / MC / WK** |

Kunci tidak pernah ada di version control, tidak pernah ada di server
ticketing, dan tidak pernah dicetak ke stdout.

## Isi

```
src/Crypto/Aes.php           AES-256-CBC/PKCS5, IV 16 byte NOL
src/Crypto/DeriveKey.php     Turunkan DK (3 tahap) + encrypt/decrypt payload
src/Crypto/KeyStore.php      Material kunci per-situs (mode 600)
src/Http/Upstream.php        Interface ke server ticketing
src/Http/HttpUpstream.php    Implementasi HTTP
src/Http/LibraryEndpoints.php  9 endpoint library/v1/*
src/Http/LibraryGateway.php  decrypt -> forward -> encrypt
public/index.php             Front controller
```

## Menjalankan

```bash
export CRYPTO_KEY_FILE=/etc/ticketing/crypto/keys.json
export CRYPTO_UPSTREAM_BASE_URL=http://127.0.0.1:8080
export CRYPTO_UPSTREAM_TOKEN=<token internal>
export CRYPTO_UPSTREAM_TIMEOUT=20

php -S 127.0.0.1:8090 -t public public/index.php
```

`GET /health` -> `OK`

## Provisioning kunci

```bash
php tools/provision_keys.php --site=ECOPARK --mkey=<96 hex> --out=/etc/ticketing/crypto/keys.json
```

Nilai kunci **tidak pernah** dicetak ke stdout.

## Verifikasi

```bash
php ../backend/vendor/bin/phpunit -c phpunit.xml   # 26 test
./tools/verify_parity.sh                            # Java JCE vs PHP OpenSSL
./tools/e2e_http_test.sh                            # server nyata + curl
php tools/lint_psr4.php                             # kepatuhan PSR-4
```

## Catatan produksi

- ⛔ Wajib HTTPS (repo lokal boleh HTTP)
- ⛔ `CRYPTO_UPSTREAM_TOKEN` wajib diisi
- ⬜ Audit log akses belum ada
- ⬜ Rotasi kunci belum dirancang
