/**
 * Menjalankan server API untuk test E2E dengan database kosong: database `ledger_e2e` dihapus lalu dibuat ulang,
 * kemudian server mengisinya dengan data demo. Dipanggil oleh webServer di playwright.config.ts.
 *
 * Butuh jar server (`cd ../server && ./mvnw package -DskipTests`) dan Postgres yang bisa membuat database.
 */
import { spawn } from 'node:child_process';
import { existsSync, readdirSync } from 'node:fs';
import { resolve } from 'node:path';
import pg from 'pg';

const ADMIN_URL = process.env.E2E_PG_ADMIN_URL ?? 'postgres://ledger:ledger@localhost:5437/postgres';
const DATABASE = 'ledger_e2e';
const PORT = process.env.E2E_SERVER_PORT ?? '8091';
const APP_ORIGIN = process.env.E2E_APP_ORIGIN ?? 'http://localhost:4174';

const targetDir = resolve(import.meta.dirname, '../../../server/target');
const jar = existsSync(targetDir) ? readdirSync(targetDir).find((f) => /^ledger-dompet-.*\.jar$/.test(f)) : undefined;
if (!jar) {
  console.error('Jar server belum ada. Jalankan dulu: cd server && ./mvnw package -DskipTests');
  process.exit(1);
}

const admin = new pg.Client({ connectionString: ADMIN_URL });
await admin.connect();
await admin.query(`DROP DATABASE IF EXISTS ${DATABASE} WITH (FORCE)`);
await admin.query(`CREATE DATABASE ${DATABASE}`);
await admin.end();

const url = new URL(ADMIN_URL);
const server = spawn('java', ['-jar', resolve(targetDir, jar)], {
  stdio: 'inherit',
  env: {
    ...process.env,
    DATABASE_URL: `jdbc:postgresql://${url.host}/${DATABASE}`,
    DATABASE_USER: decodeURIComponent(url.username),
    DATABASE_PASSWORD: decodeURIComponent(url.password),
    PORT,
    APP_URL: `http://localhost:${PORT}`,
    DEMO_ENABLED: 'true',
    CORS_ORIGINS: APP_ORIGIN,
  },
});

for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => server.kill(signal));
}
server.on('exit', (code) => process.exit(code ?? 0));
