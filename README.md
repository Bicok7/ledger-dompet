# Ledger Dompet

Dompet digital dengan buku besar double-entry, dalam bentuk **aplikasi desktop** (Tauri) yang terhubung ke **server API** (Spring Boot + Postgres). Pengguna bisa top up lewat payment gateway, transfer ke pengguna lain, dan melihat riwayat. Fokus proyek ini ada di server: saldo tidak boleh selisih satu rupiah pun, walau ada klik ganda, koneksi putus di tengah transfer, webhook yang datang dua kali, webhook yang hilang, atau puluhan transfer dari dompet yang sama dalam detik yang sama.

![Aplikasi desktop: beranda dengan saldo, ringkasan bulan ini, dan transaksi terakhir](docs/screenshots/aplikasi-desktop.png)

<sub>Diambil dari aplikasi hasil build (WebView2 di Windows 11) saat uji asap. Screenshot lain di README dibuat oleh test E2E.</sub>

**Coba tanpa daftar:** jalankan server dan aplikasinya (lihat [Menjalankan](#menjalankan)), lalu tekan **Masuk sebagai Rina** atau **Masuk sebagai admin** di layar masuk. Data demo berisi tiga minggu riwayat top up dan transfer antara tiga pengguna.

> Payment gateway di proyek ini adalah **simulasi** yang berjalan di server yang sama. Tidak ada uang sungguhan yang berpindah. Detailnya ada di bagian [Payment gateway simulasi](#payment-gateway-simulasi).

## Fitur

- **Akun dan dompet**: daftar dengan email, masuk dengan token sesi yang disimpan di Windows Credential Manager (atau Keychain di macOS), bukan di file.
- **Top up** lewat payment gateway (simulasi) yang terbuka di jendela terpisah. Saldo baru bertambah setelah gateway mengirim notifikasi bertanda tangan bahwa pembayaran lunas.
- **Transfer antar pengguna** dua langkah: isi form, lalu konfirmasi dengan nama penerima. Kalau koneksi putus saat mengirim, tombol **Kirim lagi** aman dipakai karena memakai idempotency key yang sama.
- **Riwayat** dengan filter masuk/keluar dan paginasi. Setiap transaksi bisa dibuka untuk melihat baris jurnal double-entry-nya.
- **API dengan token pribadi**: cek saldo, riwayat, top up, dan transfer dengan header `Idempotency-Key`. Aplikasi desktop memakai API yang sama.
- **Sisi admin**: neraca semua akun dengan pemeriksaan invarian, rekonsiliasi harian dengan gateway, dan log webhook.

| Detail transaksi dan jurnalnya | Konfirmasi transfer | Rekonsiliasi (admin) |
| --- | --- | --- |
| ![Detail transaksi dengan tabel debit dan kredit yang seimbang](docs/screenshots/detail-jurnal.png) | ![Layar konfirmasi transfer dengan nama penerima dan saldo setelah transfer](docs/screenshots/konfirmasi-transfer.png) | ![Daftar hasil rekonsiliasi harian](docs/screenshots/admin-rekonsiliasi.png) |

## Arsitektur

```
┌──────────────────────────┐        HTTPS + token sesi        ┌───────────────────────────────┐
│ Aplikasi desktop (Tauri) │  ─────────────────────────────▶  │ Server API (Spring Boot)      │
│  React di WebView2       │                                   │  ledger, transfer, top up,    │
│  Rust: simpan token di   │  ◀── jendela bayar gateway ────   │  rekonsiliasi, API token      │
│  Credential Manager      │                                   │  + gateway simulasi (terpisah │
└──────────────────────────┘                                   │    lewat skema DB dan HTTP)   │
                                                               └──────────────┬────────────────┘
                                                                              │
                                                                        PostgreSQL 17
```

Buku besar tidak pernah ada di perangkat pengguna. Aplikasi desktop hanya menampilkan dan mengirim permintaan; semua aturan saldo, kunci, dan idempotency dijalankan server dan dijaga database. Ini sama seperti aplikasi bank atau dompet digital sungguhan: kalau aplikasinya diubah orang, buku besarnya tetap aman.

| Folder | Isi |
| --- | --- |
| [`server/`](server) | Java 21, Spring Boot 4.2, JdbcClient, Flyway, PostgreSQL. Satu-satunya yang menulis ke buku besar |
| [`desktop/`](desktop) | Tauri 2, React 19, TypeScript, TanStack Query. Bagian Rust hanya menyimpan token sesi |

## Desain

Sama dengan proyek portofolio saya yang lain: gabungan panduan **Institutional Trust** dan **Pristine iOS**. Bentuk kotak dibagi dua: kotak kerja (panel, tabel, pesan) bersudut tajam, kotak ringkasan (kartu angka, grafik, saldo, dialog) membulat penuh 16 px. Kontrol seperti tombol, input, dan daftar pilihan hanya membulat di kiri atas dan kanan bawah. Dari Institutional: teks minimal 16 px, area klik minimal 44 px, label di atas input, tombol utama solid, tombol sekunder bertepi, kontras WCAG AA. Dari iOS: judul besar rata kiri, ruang lega, ikon outline seragam, dan tema gelap. Kalau keduanya bertabrakan, aksesibilitas yang menang.

Warna: hitam-putih. Tombol utama, menu aktif, dan kartu saldo hitam `#111111` di tema terang; di tema gelap tombol utama putih. Latar putih `#FFFFFF` dengan teks `#111111` di tema terang, latar hitam `#000000` dengan teks putih di tema gelap; kotak dipisah garis tipis, tanpa latar abu-abu. Tag dan pesan tidak memakai warna pudar: tag status yang perlu dilihat diisi penuh (hijau, oranye, merah dari palet Material Google, teks putih), tag lainnya polos bergaris; kotak pesan berlatar polos dengan garis tepi warna nadanya. Font [Plus Jakarta Sans](https://github.com/tokotype/PlusJakartaSans), huruf buatan Tokotype untuk identitas kota Jakarta.

Komponen interaktif yang tidak ada di HTML biasa memakai [React Aria Components](https://react-spectrum.adobe.com/react-aria/) dari Adobe: pemilih tanggal dengan kalender untuk rekonsiliasi (format hh/bb/tttt), segmented control dengan penanda yang bergeser untuk filter riwayat, dialog konfirmasi sebelum mencabut token, bagian buka-tutup untuk alamat server, dan tooltip. Perilaku keyboard dan pembaca layarnya ditangani pustaka; tampilannya ditulis sendiri.

Karena ini aplikasi desktop, navigasinya sidebar di kiri, seperti aplikasi desktop pada umumnya. Ukuran jendela awal 1240x820, terkecil 960x640; keduanya diuji. Tema gelap mengikuti setelan Windows dan bisa diganti lewat tombol di sidebar. Uang masuk ditandai hijau dengan tanda +, uang keluar memakai warna teks biasa, karena merah disimpan untuk kesalahan. Halaman gateway simulasi sengaja dibuat dengan gaya berbeda supaya jelas itu pihak ketiga.

| Masuk (gelap) | Detail jurnal (gelap) | Gateway simulasi (gelap) |
| --- | --- | --- |
| ![Layar masuk dalam tema gelap](docs/screenshots/masuk-gelap.png) | ![Detail jurnal dalam tema gelap](docs/screenshots/detail-jurnal-gelap.png) | ![Jendela bayar gateway simulasi](docs/screenshots/gateway-simulasi-gelap.png) |

## Menjalankan

### Server

Butuh Docker.

```bash
docker compose up --build
```

Server siap di http://localhost:8090 dengan data demo. Postgres dijalankan di port 5437 supaya tidak bentrok dengan Postgres lain di mesin.

Untuk pengembangan server tanpa image: `docker compose up -d db`, lalu `cd server && ./mvnw spring-boot:run`.

### Aplikasi desktop

Butuh Node.js 20+, Rust 1.92+, dan [prasyarat Tauri](https://v2.tauri.app/start/prerequisites/) (di Windows: Visual Studio Build Tools dengan C++ dan WebView2, yang sudah ada di Windows 11).

```bash
cd desktop
npm install
npm run tauri dev      # jendela aplikasi dengan hot reload
npm run tauri build    # installer di src-tauri/target/release/bundle/nsis/
```

Alamat server bisa diganti di layar masuk (bagian **Server**). Installer Windows hasil build berukuran 1,74 MB, karena memakai WebView2 bawaan Windows, bukan Chromium yang dibundel.

### Perintah dan variabel

| Perintah | Fungsi |
| --- | --- |
| `cd server && ./mvnw test` | Unit test dan test integrasi ke Postgres (Testcontainers) |
| `cd desktop && npm test` | Unit test TypeScript (Vitest) |
| `cd desktop && npm run typecheck && npm run format:check` | Pemeriksaan statis (TypeScript, Prettier) |
| `cd desktop/src-tauri && cargo test` | Unit test Rust (penyimpanan sesi) |
| `cd desktop && npx playwright test` | End-to-end: tampilan aplikasi di Chromium, terhubung ke server sungguhan |
| `cd desktop && node tests/tauri/smoke.mjs` | Uji asap aplikasi desktop hasil build lewat tauri-driver (Windows) |
| `cd desktop && SCREENSHOTS=1 npx playwright test screenshots --project=jendela` | Memperbarui gambar di `docs/screenshots/` |

| Variabel server | Bawaan | Keterangan |
| --- | --- | --- |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5437/ledger` | |
| `PORT` | `8090` | |
| `APP_URL` | (dihitung dari port) | Alamat publik, dipakai untuk URL webhook dan halaman bayar |
| `CORS_ORIGINS` | origin Tauri dan server dev Vite | Origin yang boleh memanggil API dari WebView |
| `GATEWAY_SERVER_KEY` | nilai contoh | Rahasia untuk tanda tangan webhook. Wajib diganti di luar mesin lokal |
| `GATEWAY_URL` | (simulator internal) | Alamat API gateway |
| `DEMO_ENABLED` | `true` | Membuat akun demo dan tombol masuk tanpa kata sandi |

Test integrasi butuh Docker untuk Testcontainers. Di mesin tanpa Docker, isi `TEST_DATABASE_URL` dengan database Postgres kosong; test akan memakainya.

Test E2E butuh jar server (`cd server && ./mvnw package -DskipTests`) dan Postgres yang boleh membuat database. Bawaannya Postgres dari `docker compose up -d db`; untuk Postgres lain, isi `E2E_PG_ADMIN_URL` (misalnya `postgres://ledger:ledger@localhost:5432/postgres`). Test membuat ulang database `ledger_e2e` setiap kali dijalankan.

## Cara kerja

### Double-entry

Setiap perubahan saldo adalah satu jurnal dengan minimal dua baris, dan total debit selalu sama dengan total kredit.

| Kejadian | Debit | Kredit |
| --- | --- | --- |
| Top up Rp 200.000 lunas | Kas di gateway (aset) | Dompet pengguna (kewajiban) |
| Rina transfer Rp 60.000 ke Budi | Dompet Rina | Dompet Budi |

Dompet dicatat sebagai **kewajiban**: uang itu milik pengguna yang sedang dipegang platform. Karena hanya ada top up dan transfer, total semua saldo dompet harus selalu sama dengan kas di gateway. Ini salah satu invarian yang diperiksa.

Aturan ini dijaga di dua tempat:

- **Aplikasi**: `LedgerService` adalah satu-satunya kode yang mengubah saldo (dicek oleh `ArchitectureTest`).
- **Database**: constraint trigger Postgres menolak jurnal yang tidak seimbang saat `COMMIT`, trigger lain menolak `UPDATE`, `DELETE`, dan `TRUNCATE` di tabel jurnal, dan `CHECK` menolak saldo dompet negatif. Kalaupun ada bug di aplikasi, atau seseorang menulis SQL langsung, buku besar tetap tidak bisa rusak. `LedgerDatabaseIT` membuktikannya dengan sengaja menulis SQL yang salah.

### Transfer bersamaan

`LedgerService` mengunci baris akun dengan `SELECT ... FOR UPDATE` sebelum menghitung saldo baru. Kuncinya selalu diambil **urut menurut id akun**, jadi transfer A ke B dan B ke A yang berjalan bersamaan tidak saling menunggu. Tanpa urutan ini, Postgres akan mendeteksi deadlock dan membatalkan salah satunya.

### Idempotency key

Setiap transfer membawa idempotency key. Aplikasi desktop membuatnya saat layar konfirmasi muncul dan memakai key yang sama untuk setiap percobaan kirim; klien API mengirimnya lewat header `Idempotency-Key`.

Key disisipkan ke tabel `idempotency_keys` di awal transaksi yang sama dengan transfernya. Permintaan kedua dengan key yang sama tertahan di unique index sampai transaksi pertama selesai, lalu membaca hasil yang tersimpan. Tidak ada jendela waktu di mana keduanya sama-sama menjalankan transfer, dan tidak perlu Redis atau kunci terdistribusi.

- Key yang sama dengan isi berbeda ditolak (`idempotency_key_reused`).
- Penolakan bisnis (saldo kurang, penerima tidak ada) juga disimpan. Mengulang dengan key yang sama memberi jawaban yang sama, walau saldo sudah diisi di antaranya.
- Kesalahan format (nominal di luar batas, key terlalu pendek) tidak disimpan.
- Key disimpan 24 jam.

Di aplikasi desktop, ini terlihat sebagai perilaku yang bisa dicoba: kalau koneksi putus setelah server menerima transfer tapi sebelum jawabannya sampai, aplikasi menampilkan **Koneksi terputus saat mengirim** dan tombol **Kirim lagi**. Server menjawab percobaan kedua dengan hasil yang pertama (header `Idempotent-Replayed: true`), jadi saldo hanya terpotong sekali. Test E2E mensimulasikan persis kejadian ini.

### Top up, webhook, dan rekonsiliasi

```mermaid
sequenceDiagram
    participant P as Aplikasi desktop
    participant S as Server API
    participant G as Gateway (simulasi)
    P->>S: POST /api/v1/topups
    S->>G: POST /api/charge (Basic auth server key)
    G-->>S: redirect_url
    S-->>P: payment_url
    P->>G: buka jendela bayar, pengguna membayar
    G->>S: POST /api/webhooks/payment (signature SHA-512)
    S->>S: verifikasi tanda tangan, kunci baris top up, bukukan jurnal
    P->>S: GET /api/v1/topups/{id} setiap 2 detik
    S-->>P: status paid, jendela bayar ditutup
    Note over S,G: Setiap 00.30 WIB
    S->>G: GET /api/settlement?date=kemarin
    S->>S: cocokkan dengan top up yang sudah dibukukan
```

Satu pembayaran bisa sampai ke buku besar lewat tiga jalur: **webhook**, tombol **Cek status ke gateway** (kalau webhook tidak datang), atau **rekonsiliasi harian**. Ketiganya memakai fungsi yang sama, `TopupService.settle`, yang mengunci baris top up dengan `FOR UPDATE`. Kolom `journals.external_ref` (berisi order id) juga `UNIQUE`, sebagai pengaman terakhir.

Aplikasi desktop tidak pernah menganggap pembayaran lunas karena halaman gateway bilang begitu. Statusnya hanya berubah kalau server sudah membukukan, dan server hanya membukukan dari notifikasi bertanda tangan atau dari jawaban API gateway.

| Temuan rekonsiliasi | Tindakan |
| --- | --- |
| Lunas di gateway, belum tercatat | Dibukukan otomatis (biasanya webhook yang hilang) |
| Tercatat di buku, tidak dilaporkan gateway | Ditandai untuk dicek manusia |
| Nominal beda | Ditandai untuk dicek manusia |

Hanya kasus pertama yang diperbaiki otomatis, karena di situ gateway (pihak yang memegang uang) jelas menyatakan pembayaran lunas. Tanggal yang dipakai adalah **waktu lunas menurut gateway**, bukan waktu webhook diterima. Dua rekonsiliasi tidak bisa berjalan bersamaan karena dijaga `pg_try_advisory_xact_lock`.

### Keamanan aplikasi desktop

- **Token sesi** (`lds_...`, berlaku 30 hari) disimpan lewat perintah Rust ke Windows Credential Manager atau Keychain macOS, tidak di `localStorage`. Server hanya menyimpan hash SHA-256-nya. **Keluar** mencabut token di server dan menghapusnya dari perangkat.
- **Jendela bayar gateway** adalah halaman pihak ketiga. Izin Tauri (`capabilities/default.json`) hanya diberikan ke jendela utama, jadi halaman gateway tidak bisa memanggil perintah aplikasi. Uji asap memeriksa ini dengan mencoba membaca sesi dari jendela gateway.
- **CSP** aplikasi hanya mengizinkan skrip dan style dari paket aplikasi sendiri. Server hanya menerima CORS dari origin WebView Tauri.
- **Token pribadi** untuk skrip (`ldk_...`) tidak bisa dipakai untuk membuat token baru; itu hanya bisa dari sesi aplikasi.
- **Login** memberi pesan yang sama untuk email tidak terdaftar dan kata sandi salah, dan tetap menjalankan pengecekan hash kata sandi di kedua kasus supaya waktunya tidak membocorkan email mana yang terdaftar.

### Payment gateway simulasi

Gateway ditiru oleh paket `gateway` di server: tagihan disimpan di skema Postgres terpisah (`gateway_sim`), dan bagian dompet hanya berbicara dengannya lewat HTTP (`GatewayClient`), sama seperti ke gateway sungguhan. Format notifikasi dan tanda tangannya mengikuti pola notifikasi HTTP Midtrans: `signature_key = SHA512(order_id + status_code + gross_amount + server_key)`.

Di halaman bayar ada tiga skenario: notifikasi normal, notifikasi hilang, dan notifikasi terkirim dua kali bersamaan. Dua yang terakhir ada untuk memperlihatkan bagaimana sistem menangani gangguan.

Sandbox Midtrans dan Xendit gratis, tapi butuh akun dan URL webhook publik. Untuk memakainya, ganti `GATEWAY_URL`, `GATEWAY_SERVER_KEY`, dan bentuk request di `GatewayClient`.

## API

Buat token di layar **Token API**. Token hanya ditampilkan sekali; yang disimpan di database hanya hash-nya.

```bash
curl http://localhost:8090/api/v1/balance -H "Authorization: Bearer ldk_..."

curl http://localhost:8090/api/v1/transfers \
  -H "Authorization: Bearer ldk_..." \
  -H "Idempotency-Key: 6f1c2b9e-transfer-kopi" \
  -H "Content-Type: application/json" \
  -d '{"recipient_email":"budi@demo.test","amount":25000,"note":"Kopi"}'
```

| Endpoint | Keterangan |
| --- | --- |
| `GET /api/v1/balance` | Saldo dalam rupiah utuh |
| `GET /api/v1/summary` | Saldo, ringkasan bulan ini, 6 transaksi terakhir, top up yang menunggu |
| `GET /api/v1/transactions?limit=20&before=&direction=all\|in\|out` | Riwayat dengan cursor (`next_cursor`) |
| `GET /api/v1/transactions/{id}` | Detail dengan baris jurnal. 404 kalau bukan transaksi milikmu |
| `GET /api/v1/recipients?email=` | Memeriksa penerima sebelum transfer |
| `POST /api/v1/transfers` | Wajib `Idempotency-Key`. Permintaan ulang dijawab dengan respons pertama dan header `Idempotent-Replayed: true` |
| `POST /api/v1/topups` | Mengembalikan `payment_url` di gateway |
| `GET /api/v1/topups/{id}`, `POST /api/v1/topups/{id}/check` | Status top up; `check` menanyakan langsung ke gateway |
| `POST /api/v1/auth/login`, `/register`, `/logout` | Dipakai aplikasi desktop; menghasilkan token sesi |
| `GET /api/v1/admin/...` | Buku besar, rekonsiliasi, log webhook. Hanya peran admin |

Kesalahan dijawab dengan `application/problem+json` (RFC 9457) dan field `code` yang stabil, misalnya `insufficient_balance` atau `idempotency_key_reused`. Pesan di `detail` berbahasa Indonesia dan aman ditampilkan ke pengguna; aplikasi desktop menampilkannya apa adanya.

## Hasil pengujian

Terakhir dijalankan pada 8 Desember 2026 di Windows 11, Java 21, Node 20, Rust 1.100, Docker 29 (PostgreSQL 17 lewat Testcontainers dan Docker Compose), Chromium dari Playwright 1.65, WebView2 158.

| Jenis | Jumlah | Hasil |
| --- | --- | --- |
| Server: unit test (format rupiah, tanda tangan, pencocokan rekonsiliasi, aturan arsitektur) | 17 | Semua lulus |
| Server: test integrasi ke Postgres | 54 | Semua lulus |
| Desktop: unit test TypeScript (parsing nominal, klien API) | 34 | Semua lulus |
| Desktop: unit test Rust (penyimpanan sesi) | 4 | Semua lulus |
| Desktop: end-to-end di Chromium, ukuran jendela awal dan terkecil | 37 | Semua lulus |
| Aksesibilitas axe (WCAG 2.1 AA): 15 layar x 2 ukuran jendela x 2 tema | | 0 pelanggaran |
| Uji asap aplikasi hasil build lewat tauri-driver di WebView2 | 9 pemeriksaan | Semua lulus |
| `docker compose up --build` dari nol | | Server sehat, login demo, transfer dengan idempotency key, dan invarian buku besar seimbang |

Yang paling penting:

| Skenario | Hasil |
| --- | --- |
| 2 transfer serentak masing-masing 70% saldo | Tepat 1 berhasil, 1 ditolak saldo kurang |
| 50 transfer serentak Rp 30.000 dari dompet berisi Rp 1.000.000 | Tepat 33 berhasil, sisa saldo Rp 10.000 |
| 200 transfer bolak-balik A ke B dan B ke A, 16 thread | 0 deadlock, saldo kembali seperti semula |
| 20 permintaan serentak dengan idempotency key yang sama | 1 transfer, 19 menerima respons yang sama |
| Di aplikasi: koneksi putus setelah server menerima transfer, lalu **Kirim lagi** | 1 transfer, saldo terpotong sekali |
| Di aplikasi: tombol kirim diklik tiga kali secepatnya | 1 transfer |
| Webhook terkirim dua kali bersamaan | Saldo bertambah sekali |
| Webhook dengan tanda tangan palsu | Ditolak 401, saldo tidak berubah |
| 480 operasi acak dari 8 thread | Total saldo sama persis dengan total top up |
| Aplikasi hasil build: tutup lalu buka lagi | Masih masuk; token dibaca dari Credential Manager |
| Jendela gateway mencoba membaca sesi lewat IPC Tauri | Ditolak |

Rincian setiap test ada di [docs/laporan-pengujian.md](docs/laporan-pengujian.md).

## Keputusan dan trade-off

- **Aplikasi desktop + server, bukan aplikasi desktop dengan database lokal.** Buku besar uang harus ada di satu tempat yang dijaga. Kalau setiap aplikasi menyimpan saldo sendiri, transfer antar pengguna dan rekonsiliasi dengan gateway tidak mungkin benar.
- **Tauri, bukan Electron.** Installer sekitar 2 MB karena memakai WebView2 bawaan Windows. Bagian Rust sengaja kecil: hanya penyimpanan token di Credential Manager, yang memang tidak bisa dilakukan dari JavaScript.
- **Halaman bayar di jendela terpisah, bukan di dalam jendela utama.** Gateway sungguhan (Midtrans Snap, Xendit) juga halaman pihak ketiga. Memisahkannya membuat batas izinnya jelas.
- **Status top up ditanya ulang ke server setiap 2 detik, bukan lewat WebSocket.** Paling sederhana dan cukup untuk satu layar yang menunggu. Polling berhenti begitu status final.
- **E2E di Chromium, bukan di aplikasi hasil build.** WebView2 adalah Chromium, jadi tampilannya sama; test di browser jauh lebih cepat dan bisa jalan di CI Linux. Bagian yang khusus desktop (Credential Manager, jendela bayar, izin IPC) diuji terpisah dengan uji asap di aplikasi hasil build.
- **Java + Spring Boot, bukan Go.** Panduan proyek menyebut keduanya. Saya memilih Spring Boot karena banyak sistem keuangan di Indonesia memakai Java.
- **SQL langsung (`JdbcClient`), bukan JPA.** Di ledger, urutan kunci, `FOR UPDATE`, dan `ON CONFLICT` adalah inti logikanya. Dengan SQL eksplisit, semuanya terlihat di kode.
- **Saldo disimpan di kolom, bukan dihitung dari jurnal setiap kali.** Cepat dibaca dan bisa dikunci. Konsistensinya dengan jurnal diperiksa sebagai invarian.
- **Rupiah sebagai bilangan bulat.** Rupiah tidak memakai sen dalam praktik. Input dengan koma (`10,5`) ditolak, bukan ditebak.

## Yang akan saya ubah kalau mengulang

- Top up yang menunggu lebih dari 24 jam belum kedaluwarsa otomatis.
- Belum ada rate limit untuk login dan API.
- Aplikasi desktop belum punya pembaruan otomatis (Tauri updater butuh server rilis dan kunci tanda tangan) dan installer belum ditandatangani, jadi Windows SmartScreen akan memberi peringatan.
- Build macOS dan Linux belum dicoba; kodenya tidak memakai apa pun yang khusus Windows selain uji asap.
- Riwayat belum bisa diekspor (CSV atau PDF).

## Struktur

```
server/
  src/main/java/id/portofolio/ledger/
    ledger/          akun, jurnal, LedgerService (satu-satunya yang mengubah saldo), invarian
    transfer/        transfer dan idempotency key
    topup/           top up, webhook, klien HTTP ke gateway
    gateway/         payment gateway simulasi (pihak ketiga)
    reconciliation/  rekonsiliasi harian
    api/             API JSON, token sesi dan token pribadi
    demo/            data demo
  src/main/resources/db/migration/   skema, trigger double-entry dan append-only
  src/test/java/.../unit             test tanpa database
  src/test/java/.../integration      test ke Postgres
desktop/
  src/               React: layar, klien API, sesi
  src-tauri/         Rust: penyimpanan token, konfigurasi jendela dan izin
  tests/unit         Vitest
  tests/e2e          Playwright dan axe, ke server sungguhan
  tests/tauri        uji asap aplikasi hasil build (tauri-driver)
```

## Lisensi

MIT. Ikon dari [Lucide](https://lucide.dev) (ISC), font [Plus Jakarta Sans](https://github.com/tokotype/PlusJakartaSans) (OFL).
