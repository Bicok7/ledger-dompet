/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** Alamat server API bawaan di layar masuk. Bisa diganti pengguna. */
  readonly VITE_SERVER_URL?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
