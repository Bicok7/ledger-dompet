# Laporan Pengujian: Ledger Dompet

Tanggal: 30 November 2026, diperbarui 8 Desember 2026 sebelum rilis
Lingkungan: Windows 11, Java 21.0.2, Node 20.19, Rust 1.100 (rustup), PostgreSQL 18 lokal, Chromium dari Playwright 1.65, WebView2 158, axe-core 4.14
Versi: server 0.2.0 (Spring Boot 4.2), aplikasi desktop 0.2.0 (Tauri 2.13, React 19)

Versi 0.2.0 mengganti tampilan web (Thymeleaf) dengan aplikasi desktop Tauri. Server tetap sama, ditambah endpoint yang dibutuhkan aplikasi (login dengan token sesi, ringkasan beranda, detail transaksi, status top up, token pribadi, admin). Semua test di bawah dijalankan ulang setelah perubahan itu.

## Ringkasan

| Pemeriksaan | Hasil |
| --- | --- |
| Server: unit test | 17 / 17 lulus |
| Server: test integrasi ke Postgres | 54 / 54 lulus |
| Desktop: unit test TypeScript (Vitest) | 34 / 34 lulus |
| Desktop: unit test Rust | 4 / 4 lulus |
| Desktop: end-to-end di Chromium | 37 / 37 lulus (2 test screenshot dilewati, memang hanya jalan dengan `SCREENSHOTS=1`) |
| Aksesibilitas axe, WCAG 2.1 AA | 0 pelanggaran di 15 layar, ukuran jendela 1240x820 dan 960x640, tema terang dan gelap |
| Uji asap aplikasi hasil build (tauri-driver, WebView2) | 9 / 9 pemeriksaan lolos |
| Invarian buku besar | Terpenuhi setelah setiap test integrasi |
| Build installer Windows | `Ledger Dompet_0.2.0_x64-setup.exe`, 1,74 MB |
| Image Docker server dan `docker compose up --build` | Berjalan, lihat [Pemeriksaan sebelum rilis](#pemeriksaan-sebelum-rilis) |

Test integrasi dijalankan dua kali: dengan Testcontainers (Postgres 17, sama seperti CI) dan dengan `TEST_DATABASE_URL` ke Postgres 18 lokal yang dibuat ulang sebelum dijalankan.

## Server

### Unit test (tanpa database)

| Kelas | Jumlah | Yang diuji |
| --- | --- | --- |
| `RupiahTest` | 5 | Format `Rp 1.250.000` dengan spasi tidak terputus, nol, angka negatif |
| `PaymentSignatureTest` | 4 | SHA-512 dari gabungan field; mengubah satu field atau server key membuat verifikasi gagal; pecahan selain `.00` ditolak; waktu notifikasi dibaca sebagai WIB |
| `ReconcilerTest` | 4 | Semua cocok; ketiga jenis selisih; order yang tercatat dua kali; kedua sisi kosong |
| `AccountTest` | 2 | Akun aset bertambah di debit, dompet (kewajiban) bertambah di kredit |
| `ArchitectureTest` | 2 | Hanya paket `gateway` yang menyentuh tabel `gateway_sim`; hanya `AccountRepository` yang menulis `UPDATE accounts` |

Parsing nominal yang diketik pengguna pindah ke aplikasi desktop, jadi test-nya juga pindah ke Vitest (lihat di bawah).

### Test integrasi

Database tidak dibersihkan antar test, karena tabel jurnal memang tidak bisa dihapus. Setiap test membuat pengguna sendiri, dan setelah setiap test semua invarian buku besar diperiksa: total debit = total kredit, setiap jurnal seimbang, saldo tersimpan = saldo dihitung dari jurnal, total dompet = kas di gateway, tidak ada saldo negatif.

#### `LedgerDatabaseIT`: jaring pengaman di database

SQL ditulis langsung, melewati aplikasi.

| Skenario | Hasil |
| --- | --- |
| Jurnal debit Rp 10.000, kredit Rp 9.999 | Ditolak saat COMMIT, jurnal tidak tersimpan |
| Jurnal dengan satu baris, dan jurnal tanpa baris | Ditolak saat COMMIT |
| `UPDATE` dan `DELETE` baris jurnal, `UPDATE` jurnal, `TRUNCATE entries` | Ditolak trigger append-only, saldo tidak berubah |
| `UPDATE accounts SET balance = -1` untuk dompet | Ditolak `CHECK balance_not_negative` |

#### `TransferConcurrencyIT`

Semua thread menunggu di gerbang yang sama, lalu dilepas bersamaan.

| Skenario | Hasil |
| --- | --- |
| Saldo Rp 100.000, dua transfer Rp 70.000 serentak ke dua orang | 1 berhasil, 1 `insufficient_balance`, sisa Rp 30.000 |
| Saldo Rp 1.000.000, 50 transfer Rp 30.000 serentak (16 thread) | 33 berhasil, 17 ditolak, sisa Rp 10.000, penerima Rp 990.000 |
| 100 transfer A ke B dan 100 transfer B ke A serentak | Semua berhasil, tidak ada deadlock, saldo kembali Rp 500.000 masing-masing |
| Transfer ke diri sendiri dan ke email yang tidak terdaftar | Ditolak, saldo tidak berubah |
| Transfer yang membuat saldo penerima melewati Rp 20.000.000 | Ditolak; transfer yang pas di batas diterima |

#### `IdempotencyIT`

| Skenario | Hasil |
| --- | --- |
| Transfer yang sama dikirim dua kali dengan key yang sama | 1 jurnal; permintaan kedua mendapat receipt yang sama, ditandai replayed |
| 20 permintaan serentak dengan key yang sama | 1 jurnal, 1 id transfer, 19 replayed |
| Key yang sama, nominal berbeda | Ditolak `idempotency_key_reused` |
| Saldo kurang, lalu diisi, lalu diulang dengan key yang sama | Tetap jawaban pertama (ditolak); saldo tidak terpotong |
| Key yang sama dipakai dua pengguna berbeda | Tidak bertabrakan, keduanya diproses |
| Key terlalu pendek atau mengandung spasi | Ditolak dan tidak disimpan |

#### `TopupWebhookIT`

Alur lengkap lewat HTTP: server membuat tagihan ke gateway simulasi, gateway mengirim webhook kembali ke server.

| Skenario | Hasil |
| --- | --- |
| Bayar normal | Saldo +Rp 150.000, status BERHASIL lewat WEBHOOK |
| Webhook dobel serentak | Saldo bertambah sekali; log webhook: `DIBUKUKAN` dan `SUDAH_DIBUKUKAN` |
| Tanda tangan dibuat dengan server key tebakan | 401, saldo tetap, top up tetap MENUNGGU |
| Tanda tangan valid, nominal Rp 5.000.000 untuk tagihan Rp 50.000 | Tidak dibukukan (`NOMINAL_BEDA`) |
| Order tidak dikenal | 404 |
| Webhook hilang, lalu cek status ke gateway | Dibukukan lewat CEK_STATUS; cek kedua kali tidak menambah saldo |
| Pembayaran dibatalkan | Top up GAGAL, saldo tetap |
| Nominal Rp 5.000 (di bawah minimum) | Ditolak sebelum ke gateway |

#### `ReconciliationIT`

Setiap test memakai tanggal sendiri di tahun 2025.

| Skenario | Hasil |
| --- | --- |
| Lunas di gateway, webhook hilang | Dibukukan otomatis dengan waktu lunas dari gateway; dijalankan ulang: cocok, saldo tidak bertambah lagi |
| Tercatat di buku tanpa catatan lunas di gateway | `TIDAK_ADA_DI_GATEWAY`, perlu dicek, tidak diubah |
| Nominal di buku Rp 90.000, di gateway Rp 100.000 | `NOMINAL_BEDA`, perlu dicek, saldo tetap |
| Lunas pukul 23.59.50 WIB | Masuk rekonsiliasi tanggal itu, bukan tanggal berikutnya |
| Kunci advisory sedang dipegang transaksi lain | Rekonsiliasi kedua dilewati; setelah kunci dilepas, berjalan normal |

#### `WalletApiIT`

| Skenario | Hasil |
| --- | --- |
| Tanpa token, token salah, token yang sudah dicabut | 401 `application/problem+json` dengan `code: unauthorized` |
| Transfer tanpa header `Idempotency-Key` | 400 `invalid_idempotency_key` |
| Transfer dengan key, lalu diulang | 201 dua kali, id sama, header `Idempotent-Replayed: true` di yang kedua |
| Saldo kurang | 422 `insufficient_balance` dengan pesan bahasa Indonesia |
| Riwayat 5 baris, `limit=3` | Halaman 1: 3 baris dan `next_cursor`; halaman 2: 2 baris tanpa cursor; filter `direction=in` benar |
| `GET /summary` setelah top up Rp 80.000 dan transfer Rp 30.000 | Saldo Rp 50.000, masuk dan keluar bulan ini benar, 2 transaksi terakhir, tanpa top up menunggu |
| Detail transaksi transfer Rp 15.000 | Pengirim melihat −15.000, penerima +15.000; debit = kredit; 2 baris jurnal |
| Detail transaksi milik orang lain | 404 `transaction_not_found` (bukan 403, supaya keberadaannya tidak bocor) |
| Cek penerima: email huruf besar, email tidak terdaftar, email sendiri | Ketemu; `recipient_not_found`; `self_transfer` |
| Top up lewat API, webhook hilang, lalu `POST /topups/{id}/check` | `pending` lalu `paid` lewat `status_check`, saldo +Rp 50.000 |
| Membuka status top up milik orang lain | 404 `topup_not_found` |

#### `ApiSecurityIT`

| Skenario | Hasil |
| --- | --- |
| Login dengan email huruf besar | Token sesi `lds_...` dengan masa berlaku; `GET /me` mengembalikan pengguna yang benar |
| Kata sandi salah, dan email yang tidak terdaftar | Keduanya 401 `invalid_credentials` dengan pesan yang sama persis |
| Logout | Token sesi tidak bisa dipakai lagi; token pribadi pengguna yang sama tetap berlaku |
| Token sesi yang sudah lewat masa berlaku | 401 |
| Daftar, lalu daftar lagi dengan email yang sama dalam huruf besar | Yang pertama 201 dengan token dan saldo Rp 0; yang kedua 400 dengan error di field `email` |
| Daftar dengan nama kosong, email salah, kata sandi pendek | 400 `invalid_input` dengan error untuk ketiga field |
| Login demo saat `DEMO_ENABLED=false` | `demo_enabled: false` di `/meta`, `POST /auth/demo` 404 |
| Pengguna biasa memanggil API admin | 403 `forbidden`; admin mendapat 200 |
| Token pribadi dipakai untuk membuat token baru | 403 `session_required`; dari sesi aplikasi berhasil, daftar hanya berisi token pribadi |
| Preflight CORS dari `http://tauri.localhost` dengan header `Idempotency-Key` | 200 dengan `Access-Control-Allow-Origin` yang sesuai |
| Preflight CORS dari origin lain | 403 tanpa header CORS |
| Halaman bayar gateway | CSP `default-src 'none'` tanpa `unsafe-inline`; form tanpa token CSRF 403; dengan token CSRF berhasil membatalkan tagihan |
| Alamat selain API dan gateway | 403; API tanpa token 401 |

#### `AdminApiIT`

| Skenario | Hasil |
| --- | --- |
| Buku besar | Tanpa pelanggaran invarian; debit = kredit; saldo dompet = kas gateway |
| Rekonsiliasi manual lewat API untuk tanggal dengan webhook hilang | 201; detail: 1 dibukukan otomatis untuk order itu; saldo pengguna bertambah |
| Tanggal di masa depan | 400 dengan error di field `date` |

#### `RandomOperationsIT`

8 thread, masing-masing 60 operasi acak (seed tetap) di antara 6 pengguna: top up, transfer ke orang lain, transfer ke diri sendiri, transfer melebihi saldo. Total saldo keenam pengguna sama persis dengan total top up mereka, dan tidak ada saldo negatif.

## Aplikasi desktop

### Unit test TypeScript (Vitest)

| Berkas | Jumlah | Yang diuji |
| --- | --- | --- |
| `rupiah.test.ts` | 21 | Format `Rp 1.250.000` dan `+Rp`/`−Rp`; input `150000`, `150.000`, `Rp 1.500.000`, ` rp. 25.000 ` diterima; `10,5`, `1.50.000`, `15.0000`, `-5000`, `1e6`, angka 16 digit ditolak |
| `api.test.ts` | 13 | Token dan `Idempotency-Key` terkirim; pesan dan kode dari problem+json; error per field; respons bukan JSON tetap jadi pesan yang bisa dibaca; server mati dibedakan (status 0) dari penolakan; 401 untuk token sesi memicu keluar, 401 salah kata sandi tidak; alamat server dinormalkan dan `file:`/`javascript:` ditolak |

### Unit test Rust

| Test | Yang diuji |
| --- | --- |
| `sesi_tersimpan_bisa_dibaca_lagi` | Simpan lalu baca menghasilkan sesi yang sama |
| `token_pribadi_dan_alamat_aneh_ditolak` | Token `ldk_` dan server `file:///` tidak disimpan |
| `isi_rusak_dianggap_belum_masuk` | Isi Credential Manager yang bukan JSON dianggap belum login, bukan error |
| `hapus_membuat_sesi_kosong` | Setelah dihapus, tidak ada sesi |

Penyimpanan diuji lewat trait `SecretStore` dengan implementasi di memori, supaya test tidak menyentuh Credential Manager. Penyimpanan sungguhan diuji di uji asap.

### End-to-end (Playwright, Chromium)

Tampilan aplikasi yang sama dengan yang dibundel Tauri, dijalankan di Chromium (WebView2 juga Chromium) dan terhubung ke server sungguhan dengan database `ledger_e2e` yang dibuat ulang setiap kali dijalankan, berisi data demo. Satu worker, karena semua test memakai akun demo yang sama.

| Skenario | Hasil |
| --- | --- |
| Masuk dengan akun demo, muat ulang tetap masuk, keluar, muat ulang tetap keluar | Lulus |
| Kata sandi salah | Pesan di bawah kolom, `aria-invalid`, tanpa menyebut email mana yang terdaftar |
| Daftar: kata sandi pendek, email sudah terdaftar, lalu berhasil | Pesan per kolom; setelah berhasil langsung di beranda dengan saldo Rp 0 |
| Server tidak bisa dihubungi, alamat tidak valid, lalu alamat benar | Pesan "Server localhost:9 tidak bisa dihubungi"; tombol demo hilang; alamat tidak valid ditolak; kembali normal |
| Transfer Rp 25.000 dengan layar konfirmasi | Nama penerima tampil, detail jurnal seimbang (Dompet Rina debit, Dompet Budi kredit), saldo berkurang tepat Rp 25.000 |
| Tombol kirim diklik tiga kali secepatnya | 1 transaksi di riwayat |
| Permintaan transfer sampai ke server, tapi koneksi diputus sebelum jawaban sampai; lalu **Kirim lagi** | Pesan "Koneksi terputus saat mengirim"; percobaan kedua dijawab `Idempotent-Replayed: true`; 1 transaksi, saldo berkurang sekali |
| Nominal melebihi saldo, penerima tidak ada, kirim ke email sendiri (huruf besar), nominal `10,5` | Masing-masing ditolak dengan pesan yang benar sebelum layar konfirmasi |
| Top up Rp 100.000 lewat tombol cepat, bayar di jendela gateway | Status berubah sendiri jadi berhasil lewat notifikasi gateway; jendela gateway tertutup otomatis; saldo +Rp 100.000 |
| Top up dengan notifikasi hilang | Status tetap menunggu walau ditanya ulang; **Cek status ke gateway** membukukannya lewat cek status manual; jurnal seimbang |
| Nominal top up Rp 5.000 | Ditolak sebelum tagihan dibuat |
| Filter riwayat masuk dan keluar | Hanya nominal `+` atau `−` yang tampil |
| Token API: tanpa nama, dibuat, muat ulang, dicabut | Pesan nama wajib; token utuh hanya tampil sekali, daftar hanya menampilkan awalan; hilang setelah muat ulang; dicabut |
| Pengguna biasa membuka `#/admin/buku-besar` | Menu admin tidak ada; layar "tidak ditemukan" |
| Admin menjalankan rekonsiliasi untuk kemarin, lalu menjalankan lagi | Top up demo Rp 200.000 yang webhook-nya hilang dibukukan otomatis; percobaan kedua tidak menemukan selisih; buku besar tetap lolos semua pemeriksaan |
| Tanggal rekonsiliasi 2099-01-01 | Ditolak "Tanggal tidak boleh di masa depan." |
| Top up dengan notifikasi dobel, lalu admin membuka log webhook | 2 baris untuk order itu: satu "Dibukukan", satu "Sudah dibukukan, diabaikan" |
| Batalkan di jendela gateway | Status top up berubah jadi "Top up tidak jadi" lewat notifikasi `cancel` |
| Tema gelap dipilih manual, aplikasi dimuat ulang | Tetap gelap, latar `#000000` |
| Keyboard: Tab pertama ke "Langsung ke isi", lalu menu sidebar, Enter | Fokus terlihat, pindah layar, `aria-current="page"` berpindah |

Pemeriksaan tampilan (`tampilan.spec.ts`) dijalankan di dua ukuran jendela (awal 1240x820 dan terkecil 960x640) dan dua tema. Layar yang diperiksa axe dan dicek tidak punya scroll horizontal: masuk, daftar, beranda, top up, transfer, transfer dengan error, konfirmasi transfer, riwayat, detail transaksi, token API, buku besar, rekonsiliasi, detail rekonsiliasi, log webhook, dan halaman bayar gateway.

### Uji asap aplikasi hasil build

`tests/tauri/smoke.mjs` menjalankan `ledger-dompet.exe` hasil `tauri build` lewat tauri-driver dan msedgedriver 158 (sama dengan versi WebView2), terhubung ke server di `localhost:8090`.

| Pemeriksaan | Hasil |
| --- | --- |
| Login demo dari origin `http://tauri.localhost` | Lulus: CORS diizinkan server |
| Berjalan di dalam Tauri | Lulus: `__TAURI_INTERNALS__` ada |
| Token tidak ada di `sessionStorage` maupun `localStorage` | Lulus |
| Token ada di Windows Credential Manager (`cmdkey /list`) | Lulus: `sesi.id.portofolio.ledger-dompet` |
| Aplikasi ditutup lalu dibuka lagi | Lulus: langsung di beranda tanpa login |
| Top up membuka jendela gateway terpisah | Lulus: handle jendela kedua muncul |
| Dari jendela gateway, memanggil `invoke('baca_sesi')` | Ditolak: `Command baca_sesi not allowed by ACL` |
| Bayar di jendela gateway | Lulus: jendela utama menampilkan "Saldo bertambah" |
| Keluar | Lulus: entri di Credential Manager terhapus |

Screenshot `docs/screenshots/aplikasi-desktop.png` diambil dari uji asap ini, jadi itu tampilan aplikasi sungguhan, bukan browser.

## Bug yang ditemukan saat pengujian

### Versi 0.2.0 (aplikasi desktop)

| # | Gejala | Penyebab | Perbaikan | Ditemukan oleh |
| --- | --- | --- | --- | --- |
| 1 | Filter "Masuk" di riwayat sempat tidak tercentang setelah diklik | Radio dikendalikan dari URL, dan perubahan URL berjalan sebagai transisi; selama itu React mengembalikan radio ke nilai lama | Pilihan disimpan di state, URL hanya ikut diperbarui | Playwright (`check()` melaporkan status tidak berubah) |
| 2 | Di jendela 960x640, isi layar buku besar tidak bisa digulir dengan keyboard | Area isi punya scroll sendiri tanpa elemen yang bisa difokus | Yang menggulir halaman, sidebar dibuat `sticky` | axe (`scrollable-region-focusable`) |
| 3 | Tombol "Pakai" di pengaturan server tertukar dengan "Pakai tema gelap" bagi pembaca layar | Nama tombol terlalu umum | Diganti "Ganti server" | Playwright (strict mode menemukan dua tombol) |
| 4 | Tombol "Buka halaman pembayaran" terlihat seperti teks biasa | Tombol sekunder dan kotak pesan sama-sama berwarna tint | Tombol sekunder di dalam pesan memakai latar putih/gelap | Review screenshot |
| 5 | Tombol "Ubah" lebih pendek dari "Kirim" di sebelahnya | Tinggi tombol quiet 44 px, tombol utama 48 px | Semua tombol 48 px | Review screenshot |
| 6 | Top up yang sudah lunas di gateway (webhook hilang) tampil "menunggu pembayaran" di beranda | Teks mengikuti status di server, padahal server hanya tahu belum ada konfirmasi | "Belum dikonfirmasi gateway" | Review screenshot |
| 7 | Test E2E bisa menimpa `dist/` yang sedang dibundel `tauri build`, sehingga aplikasi rilis menunjuk ke server test | Keduanya membangun ke folder yang sama | E2E membangun ke `dist-e2e/` | Review saat build dan E2E berjalan bersamaan |
| 8 | `cargo test` gagal: `tauri@2.13.0 requires rustc 1.92` | Di mesin pengujian ada Rust 1.91 terpasang terpisah yang mendahului rustup di PATH | Memakai toolchain rustup; syarat Rust 1.92+ ditulis di README | Build pertama |
| 9 | Health check image Docker memanggil `wget`, yang tidak ada di image JRE | | Memakai `/dev/tcp` milik bash; perintahnya dicoba langsung ke server lokal dan menghasilkan sehat | Review Dockerfile |

### Redesain tampilan (bentuk 50/50 dan komponen React Aria)

Hasil review: tampilan masih terasa template karena semua kotak berupa kartu bundar 16 px, angka kunci masing-masing di kartu sendiri, pesan dan badge berupa blok warna dengan ikon di kotak berwarna. Yang diubah: sudut 6 px untuk panel kerja, tombol, input, tabel, pesan, dan tag; 16 px hanya untuk kartu saldo, angka kunci (satu kartu dibagi garis), dan ringkasan transaksi. Pesan memakai garis warna 5 px di kiri. Logo berupa dua batang sama panjang (debit dan kredit). Menu sidebar yang aktif ditandai garis di kiri. Filter riwayat, tanggal rekonsiliasi, pencabutan token, pengaturan server, dan tombol tema memakai React Aria Components 1.22.

| # | Gejala | Penyebab | Perbaikan | Ditemukan oleh |
| --- | --- | --- | --- | --- |
| 1 | Token bisa dicabut dengan satu klik tanpa peringatan | Tidak ada konfirmasi untuk aksi yang tidak bisa dibatalkan | Dialog konfirmasi (`alertdialog`) dengan tombol Batal sebagai fokus awal | Review alur saat redesain |
| 2 | Tanggal rekonsiliasi tampil sebagai `11/29/2026` di Windows berbahasa Inggris | Input tanggal bawaan mengikuti bahasa sistem | Pemilih tanggal React Aria dengan locale `id-ID` | Review screenshot |
| 3 | Badge "Seimbang" turun ke baris baru di bawah judul Jurnal | Teks penjelasan di kepala panel mengambil lebar penuh | Teks penjelasan boleh menyusut, badge tetap di kanan | Review screenshot |
| 4 | Dua tombol akun demo tidak sejajar (satu per baris) | Lebar keduanya sedikit melebihi kolom form | Grid dua kolom sama lebar | Review screenshot |

Setelah perubahan: typecheck lulus, 34 unit test lulus, 37 test E2E lulus (axe 0 pelanggaran di 15 layar x 2 ukuran jendela x 2 tema), uji asap aplikasi hasil build 9/9 lolos, installer 1,90 MB.
### Versi 0.1.0 (tampilan web, sudah diganti)

| # | Gejala | Penyebab | Perbaikan |
| --- | --- | --- | --- |
| 1 | Server gagal start saat membuat data demo: `record "new" has no field "journal_id"` | Fungsi trigger yang sama dipakai untuk tabel `journals` dan `entries` | `IF`/`ELSE` terpisah |
| 2 | `TopupService.refresh` memanggil `settle` tanpa transaksi | `@Transactional` tidak berlaku untuk panggilan ke method di kelas yang sama | `settle` memakai `TransactionTemplate` |
| 3 | Pelanggaran trigger append-only muncul sebagai `BadSqlGrammarException` | Kode error kelas 42 dipetakan Spring sebagai kesalahan SQL | Kode error `restrict_violation` |
| 4 | Riwayat rekonsiliasi demo menampilkan "0 cocok" | Data demo menjalankan rekonsiliasi untuk tanggal tanpa top up | Dijalankan untuk tanggal yang ada top up-nya |
| 5 | Port 8080 bentrok dengan aplikasi lain di mesin pengujian | | Port bawaan 8090 |

Bug lain di versi 0.1.0 berasal dari template Thymeleaf dan tidak relevan lagi setelah tampilan web diganti.

## Batasan yang diketahui

- Top up yang menunggu tidak kedaluwarsa otomatis.
- Belum ada rate limit untuk login dan API.
- Payment gateway adalah simulasi di proses yang sama. Belum diuji ke sandbox Midtrans atau Xendit.
- Installer belum ditandatangani (Windows SmartScreen akan memberi peringatan) dan belum ada pembaruan otomatis.
- Aplikasi desktop baru dibangun dan diuji di Windows. Build macOS dan Linux belum dicoba.
- Uji asap aplikasi hasil build hanya jalan di Windows (tauri-driver belum mendukung macOS).

## Tidak diukur

Lighthouse tidak lagi relevan, karena tidak ada halaman web untuk pengguna; ukuran dan kecepatan aplikasi desktop diukur dari ukuran installer.

## Perapian kode

- Aplikasi desktop: tema gelap ditulis sekali dengan `light-dark()`, termasuk kartu saldo dan tombol merah yang sebelumnya punya aturan khusus tema gelap. Fungsi `formatDate` yang tidak dipakai dibuang, `export` yang tidak perlu dilepas, Prettier dipasang dan ikut dicek di CI, kode Rust dirapikan dengan `cargo fmt` (`cargo clippy -D warnings` bersih).
- Server: Mockito dipasang sebagai agent JVM di surefire. Sebelumnya setiap `mvn test` mencetak peringatan bahwa self-attach akan diblokir di JDK berikutnya.

Setelah perapian: 71 test server, 34 unit test TypeScript, 4 test Rust, dan 37 test E2E lulus.

## Revisi bentuk, warna, dan font

- Sudut kotak: hanya kiri atas dan kanan bawah yang membulat, dua sudut lainnya tajam. Ditulis sebagai token (`border-radius: 10px 0`), jadi berlaku sama di semua kotak: tombol, input, panel, kartu, pesan, tag.
- Warna diganti dari palet bawaan Tailwind (slate, cyan, merah, hijau standar) ke palet sendiri: navy `#173F66` di atas latar kertas hangat untuk tema terang, grafit dengan aksen biru baja untuk tema gelap. Kontras dicek ulang dengan axe di tema terang dan gelap.
- Font Inter diganti Plus Jakarta Sans. Spasi antarkata ditambah sedikit karena bawaan font ini rapat, sehingga `Rp 89.000` sempat terbaca menempel.
- Favicon dan ikon aplikasi dibuat ulang dengan bentuk sudut dan warna yang sama.

Setelah revisi: 37 test E2E lulus, uji asap aplikasi hasil build 9/9 lolos, installer 1,74 MB, screenshot diperbarui.

## Revisi bentuk kotak

Bentuk diagonal (hanya kiri atas dan kanan bawah membulat) sekarang khusus untuk kontrol: tombol, input, daftar pilihan, segmented control, dan tag. Kotak dibagi dua: kotak kerja (panel, tabel, pesan, area impor) bersudut tajam, kotak ringkasan (kartu angka, grafik, saldo, ringkasan transaksi, dialog) membulat penuh 16 px. Popover dan tooltip membulat 10 px.

Setelah revisi: semua test E2E lulus lagi (axe tema terang dan gelap), screenshot diperbarui.

## Revisi kotak pesan

Kotak pesan tidak lagi memakai garis warna tebal di kiri. Latarnya sekarang diisi warna nada pesannya (oranye untuk peringatan, merah untuk kesalahan, hijau untuk berhasil, biru untuk info) dengan opasitas 12% lewat `color-mix()`, bertepi tipis dari warna yang sama, dan judul serta ikonnya memakai versi warna yang kontras. Kontras teks dicek ulang dengan axe di tema terang dan gelap; semua test E2E lulus dan screenshot diperbarui.

## Revisi warna

Palet navy di atas kertas hangat diganti hitam-putih. Latar putih `#FFFFFF` dengan teks `#111111` di tema terang, latar hitam `#000000` dengan teks putih di tema gelap; kotak dipisah garis tipis, tanpa latar abu-abu. Tombol utama dan kartu saldo hitam `#111111` di tema terang; di tema gelap tombol utama putih dengan teks hitam.

Menu sidebar yang aktif sekarang diisi penuh warna utama (sebelumnya abu-abu muda dengan garis di kiri). Badge status diisi penuh hijau, oranye, atau merah, badge netral polos bergaris; ikon uang masuk di riwayat bergaris hijau tanpa latar; kotak pesan berlatar polos dengan garis tepi warna nadanya; kepala tabel tidak lagi berlatar abu-abu. Kontras dicek ulang dengan axe di tema terang dan gelap.

Halaman gateway simulasi di server tetap dibuat beda karena mewakili pihak ketiga: tombol biru `#0B57D0` di tema terang, putih di tema gelap. Font Inter di halaman itu diganti font bawaan sistem, jadi file `fonts/inter-latin-wght-normal.woff2` dan izin aksesnya di `SecurityConfig` dibuang. Ikon aplikasi, favicon, dan ikon installer dibuat ulang dengan warna hitam.

Setelah revisi: 71 test server, 37 test E2E lulus, uji asap aplikasi hasil build 9/9 lolos, installer 1,74 MB, screenshot diperbarui. Catatan: test `ReconciliationIT` memakai tanggal tetap, jadi gagal kalau database test yang sama dipakai ulang tanpa dikosongkan; di CI databasenya selalu baru.

Hover tombol hapus sekarang memakai `--error-hover`; sebelumnya di tema gelap warnanya sama dengan warna biasa, jadi hover tidak terlihat.

## Pemeriksaan sebelum rilis

Tanggal: 8 Desember 2026.

| # | Temuan | Penyebab | Perbaikan | Bukti |
| --- | --- | --- | --- | --- |
| 1 | Setelah top up berhasil, Beranda sempat menampilkan saldo lama. Test E2E "top up normal" gagal dua kali berturut-turut saat seluruh suite dijalankan (saldo terbaca Rp 1.142.000, seharusnya Rp 1.242.000), tapi lulus kalau dijalankan sendiri | Halaman status top up menandai data saldo sebagai basi, tapi data itu baru diambil ulang saat Beranda dibuka. Sampai jawaban server datang, yang tampil adalah saldo dari cache | Data saldo, riwayat, dan daftar top up langsung diambil ulang begitu top up lunas (`refetchType: 'all'`), walau layarnya sedang tidak tampil | Seluruh suite E2E dijalankan tiga kali setelah perbaikan: 37/37 lulus setiap kali |
| 2 | `./mvnw` akan gagal "Permission denied" di CI Linux, di `docker build` di Linux, dan bagi siapa pun yang meng-clone repo di Linux atau macOS | Repo dibuat di Windows, dan git di Windows tidak menyimpan izin eksekusi file kecuali diminta | `server/mvnw` ditandai bisa dieksekusi di git (mode 100755), dan Dockerfile menyalinnya dengan `--chmod=755` | Mode file dicek dengan `git ls-files -s`; `docker build` ulang berhasil |

Docker Desktop di mesin pengujian sudah bisa dipakai lagi, jadi yang sebelumnya belum dijalankan sekarang sudah:

- `docker compose up --build` dari nol: image server ter-build, database sehat, health check container `healthy`, `/actuator/health` menjawab `UP`. Lewat API: login demo, transfer dengan idempotency key yang sama dua kali (kedua dijawab `Idempotent-Replayed: true`, saldo terpotong sekali), dan buku besar admin seimbang (debit = kredit, total dompet = kas gateway, 0 pelanggaran invarian).
- Test server dengan Testcontainers (Postgres 17): 71 / 71 lulus.
- Uji asap aplikasi hasil build ke server di Docker: 9 / 9 lolos.

Hasil lain: Prettier dan typecheck bersih, 34 unit test TypeScript dan 4 test Rust lulus, `npm audit --omit=dev` 0 kerentanan, installer 1,74 MB. knip hanya melaporkan `tests/tauri/smoke.mjs` (skrip yang dijalankan langsung dengan `node`) dan perintah `java` di skrip E2E, keduanya bukan kode mati.
