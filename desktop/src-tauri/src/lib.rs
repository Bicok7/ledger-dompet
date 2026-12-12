//! Bagian Rust aplikasi desktop. Logika dompet ada di server; di sini hanya penyimpanan sesi
//! di penyimpanan kredensial sistem operasi (Windows Credential Manager, Keychain macOS, keyutils Linux).

use serde::{Deserialize, Serialize};

const SERVICE: &str = "id.portofolio.ledger-dompet";
const ACCOUNT: &str = "sesi";

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct User {
    pub id: i64,
    pub name: String,
    pub email: String,
    pub role: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct StoredSession {
    pub server: String,
    pub token: String,
    pub user: User,
}

impl StoredSession {
    /// Hanya token sesi (`lds_`) ke server http/https yang disimpan. Token pribadi untuk skrip
    /// tidak pernah lewat sini, jadi kalau ada yang mencoba menyimpannya, itu kesalahan.
    fn validate(&self) -> Result<(), String> {
        let server_ok = self.server.starts_with("http://") || self.server.starts_with("https://");
        if !server_ok {
            return Err("alamat server harus diawali http:// atau https://".into());
        }
        if !self.token.starts_with("lds_") || self.token.len() < 20 {
            return Err("bukan token sesi Ledger Dompet".into());
        }
        Ok(())
    }
}

/// Tempat menyimpan satu teks rahasia. Dipisah supaya bisa diuji tanpa menyentuh kredensial sistem.
pub trait SecretStore {
    fn put(&self, value: &str) -> Result<(), String>;
    fn get(&self) -> Result<Option<String>, String>;
    fn delete(&self) -> Result<(), String>;
}

pub struct KeyringStore;

impl KeyringStore {
    fn entry() -> Result<keyring::Entry, String> {
        keyring::Entry::new(SERVICE, ACCOUNT).map_err(|e| e.to_string())
    }
}

impl SecretStore for KeyringStore {
    fn put(&self, value: &str) -> Result<(), String> {
        Self::entry()?
            .set_password(value)
            .map_err(|e| e.to_string())
    }

    fn get(&self) -> Result<Option<String>, String> {
        match Self::entry()?.get_password() {
            Ok(value) => Ok(Some(value)),
            Err(keyring::Error::NoEntry) => Ok(None),
            Err(e) => Err(e.to_string()),
        }
    }

    fn delete(&self) -> Result<(), String> {
        match Self::entry()?.delete_credential() {
            Ok(()) | Err(keyring::Error::NoEntry) => Ok(()),
            Err(e) => Err(e.to_string()),
        }
    }
}

pub fn save(store: &impl SecretStore, session: &StoredSession) -> Result<(), String> {
    session.validate()?;
    let json = serde_json::to_string(session).map_err(|e| e.to_string())?;
    store.put(&json)
}

/// Isi yang rusak atau tidak valid dianggap tidak ada sesi: pengguna cukup masuk lagi.
pub fn load(store: &impl SecretStore) -> Result<Option<StoredSession>, String> {
    let Some(json) = store.get()? else {
        return Ok(None);
    };
    Ok(serde_json::from_str::<StoredSession>(&json)
        .ok()
        .filter(|s| s.validate().is_ok()))
}

#[tauri::command]
fn simpan_sesi(sesi: StoredSession) -> Result<(), String> {
    save(&KeyringStore, &sesi)
}

#[tauri::command]
fn baca_sesi() -> Result<Option<StoredSession>, String> {
    load(&KeyringStore)
}

#[tauri::command]
fn hapus_sesi() -> Result<(), String> {
    KeyringStore.delete()
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .invoke_handler(tauri::generate_handler![simpan_sesi, baca_sesi, hapus_sesi])
        .run(tauri::generate_context!())
        .expect("aplikasi gagal dijalankan");
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::RefCell;

    #[derive(Default)]
    struct MemoryStore(RefCell<Option<String>>);

    impl SecretStore for MemoryStore {
        fn put(&self, value: &str) -> Result<(), String> {
            *self.0.borrow_mut() = Some(value.to_owned());
            Ok(())
        }
        fn get(&self) -> Result<Option<String>, String> {
            Ok(self.0.borrow().clone())
        }
        fn delete(&self) -> Result<(), String> {
            *self.0.borrow_mut() = None;
            Ok(())
        }
    }

    fn session() -> StoredSession {
        StoredSession {
            server: "http://localhost:8090".into(),
            token: "lds_0123456789abcdefghijklmnop".into(),
            user: User {
                id: 7,
                name: "Rina".into(),
                email: "rina@demo.test".into(),
                role: "user".into(),
            },
        }
    }

    #[test]
    fn sesi_tersimpan_bisa_dibaca_lagi() {
        let store = MemoryStore::default();
        save(&store, &session()).unwrap();
        assert_eq!(load(&store).unwrap(), Some(session()));
    }

    #[test]
    fn token_pribadi_dan_alamat_aneh_ditolak() {
        let store = MemoryStore::default();
        let personal = StoredSession {
            token: "ldk_0123456789abcdefghijklmnop".into(),
            ..session()
        };
        let file_url = StoredSession {
            server: "file:///etc/passwd".into(),
            ..session()
        };
        assert!(save(&store, &personal).is_err());
        assert!(save(&store, &file_url).is_err());
        assert_eq!(store.get().unwrap(), None);
    }

    #[test]
    fn isi_rusak_dianggap_belum_masuk() {
        let store = MemoryStore::default();
        store.put("{bukan json").unwrap();
        assert_eq!(load(&store).unwrap(), None);
    }

    #[test]
    fn hapus_membuat_sesi_kosong() {
        let store = MemoryStore::default();
        save(&store, &session()).unwrap();
        store.delete().unwrap();
        assert_eq!(load(&store).unwrap(), None);
    }
}
