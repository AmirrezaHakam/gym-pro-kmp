# GymPro VPS Deployment Guide

GymPro runs cleanly as a single backend fat JAR (`gympro-server-all.jar`) backed by SQLite WAL, fronted by Caddy serving the Compose Web (`wasmJs`) static bundle on the same origin with automatic HTTPS.

---

## 1. Build Production Artifacts Locally

From the repository root:

```powershell
.\gradlew.bat :server:buildFatJar :composeApp:wasmJsBrowserDistribution --console=plain
```

Generated artifacts:
- Backend executable JAR: `server/build/libs/gympro-server-all.jar`
- Web (`wasmJs`) static bundle: `composeApp/build/dist/wasmJs/productionExecutable/`

---

## 2. Option A — Docker-Free `systemd` + Caddy (Recommended for Low-RAM VPS)

### 2.1 Install Java 21 JRE & Caddy (Ubuntu / Debian)
```bash
sudo apt-get update
sudo apt-get install -y openjdk-21-jre-headless caddy sqlite3
```

### 2.2 Create Dedicated Service User & Directories
```bash
sudo useradd --system --no-create-home --shell /usr/sbin/nologin gympro
sudo mkdir -p /opt/gympro /var/lib/gympro/backups /srv/gympro-web
sudo chown -R gympro:gympro /opt/gympro /var/lib/gympro
```

### 2.3 Upload Artifacts & Configure Environment
Upload `gympro-server-all.jar` to `/opt/gympro/gympro-server-all.jar` and the contents of `composeApp/build/dist/wasmJs/productionExecutable/` to `/srv/gympro-web/`:
```bash
scp server/build/libs/gympro-server-all.jar user@vps:/tmp/
scp -r composeApp/build/dist/wasmJs/productionExecutable/* user@vps:/tmp/gympro-web/

# On the VPS:
sudo mv /tmp/gympro-server-all.jar /opt/gympro/gympro-server-all.jar
sudo chown gympro:gympro /opt/gympro/gympro-server-all.jar
sudo rm -rf /srv/gympro-web/* && sudo mv /tmp/gympro-web/* /srv/gympro-web/
```

Create `/opt/gympro/.env` from `deploy/.env.example`:
```bash
sudo cp deploy/.env.example /opt/gympro/.env
sudo chmod 600 /opt/gympro/.env
sudo chown gympro:gympro /opt/gympro/.env
# Generate separate secrets for JWT signing and backup encryption:
openssl rand -base64 48
openssl rand -base64 32
```
Edit `/opt/gympro/.env` and set `GYM_JWT_SECRET`, `GYM_BACKUP_ENCRYPTION_KEY`, `GYM_SEED_OWNER_PASSWORD`, and `GYM_DOMAIN`. Store the exact backup key separately from the encrypted backups.

> **Startup Guardrail:** In `GYM_ENV=production`, the server refuses to boot if `GYM_JWT_SECRET` is the dev default or shorter than 32 characters, if `GYM_BACKUP_ENCRYPTION_KEY` is missing or shorter than the minimum of 32 decoded bytes or 32 passphrase characters, or if `GYM_SEED_ENABLED=true` while `GYM_SEED_OWNER_PASSWORD=Owner@1234`.

### 2.4 Enable `systemd` & Caddy
```bash
sudo cp deploy/gympro-server.service /etc/systemd/system/gympro-server.service
sudo systemctl daemon-reload
sudo systemctl enable --now gympro-server

# Configure Caddy (set GYM_DOMAIN in /etc/caddy/Caddyfile or systemd override)
sudo cp deploy/Caddyfile /etc/caddy/Caddyfile
sudo sed -i 's/{$GYM_DOMAIN:localhost}/gym.example.com/g' /etc/caddy/Caddyfile
sudo systemctl reload caddy
```

Verify health:
```bash
curl -fsS http://127.0.0.1:8080/health
# Expected: {"status":"ok","db":"ok"}
```

---

## 3. Option B — Docker & Docker Compose

1. Build the fat JAR and Web bundle locally (Section 1).
2. Copy `deploy/.env.example` to `deploy/.env` and fill in `GYM_JWT_SECRET`, `GYM_BACKUP_ENCRYPTION_KEY`, `GYM_SEED_OWNER_PASSWORD`, and `GYM_DOMAIN`.
3. Start the stack from the repository root:
   ```bash
   docker compose -f deploy/docker-compose.yml up -d --build
   ```
4. Check status and health:
   ```bash
   docker compose -f deploy/docker-compose.yml ps
   curl -fsS https://your-domain.example/health
   ```

---

## 4. Restoring a `VACUUM INTO` Backup Safely

Manual backups from `/api/v1/admin/backup` and scheduled backups in production are encrypted. The scheduler first runs about 30 seconds after startup and then every `GYM_BACKUP_INTERVAL_HOURS` hours (default 24). Set `GYM_BACKUP_SCHEDULER=false` to disable scheduled runs. Both paths apply `GYM_BACKUP_RETENTION_DAYS` (default 30, minimum 1) and copy to `GYM_BACKUP_OFFSITE_DIR` when configured.

Recover the exact key used to create the `.db.enc` file and decrypt it with the server's `BackupCrypto.decryptFile` before using the SQLite restore steps below. Because the production database uses SQLite WAL (`gym-pro.db`, `gym-pro.db-wal`, `gym-pro.db-shm`), stop the server and remove stale WAL/SHM files before replacing the database.

```bash
# 1. Stop the server cleanly
sudo systemctl stop gympro-server

# 2. Verify backup integrity before replacing
sqlite3 /var/lib/gympro/backups/gym-pro-backup-YYYYMMDD-HHMMSS-xxxxxx.db "PRAGMA integrity_check;"

# 3. Preserve current files as a safety copy and remove WAL/SHM sidecars
sudo mv /var/lib/gympro/gym-pro.db /var/lib/gympro/gym-pro.db.pre-restore
sudo rm -f /var/lib/gympro/gym-pro.db-wal /var/lib/gympro/gym-pro.db-shm

# 4. Copy the verified snapshot into place and restore ownership
sudo cp /var/lib/gympro/backups/gym-pro-backup-YYYYMMDD-HHMMSS-xxxxxx.db /var/lib/gympro/gym-pro.db
sudo chown gympro:gympro /var/lib/gympro/gym-pro.db
sudo chmod 640 /var/lib/gympro/gym-pro.db

# 5. Start the server and verify /health
sudo systemctl start gympro-server
curl -fsS http://127.0.0.1:8080/health
```

---

## 5. Client Release Builds

### 5.1 Android Release APK (`:composeApp:assembleRelease`)
1. Generate a local release keystore (kept outside git):
   ```powershell
   keytool -genkeypair -v -keystore release-keystore.jks -alias gympro-release -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Copy `keystore.properties.example` to `keystore.properties` (gitignored) and fill in `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`.
3. Build the release APK:
   ```powershell
   .\gradlew.bat :composeApp:assembleRelease --console=plain
   ```
   - With `keystore.properties` present: `composeApp/build/outputs/apk/release/composeApp-release.apk`
   - Without `keystore.properties` (CI / unsigned verification): `composeApp/build/outputs/apk/release/composeApp-release-unsigned.apk`

### 5.2 Windows Desktop Distribution (`jpackage`)
- **Portable app directory** (requires JDK 17/21 only, no WiX needed):
  ```powershell
  .\gradlew.bat :composeApp:createDistributable --console=plain
  ```
  Output: `composeApp/build/compose/binaries/main/app/GymProAdmin/GymProAdmin.exe`

- **Windows `.msi` installer** (requires WiX Toolset installed on Windows):
  ```powershell
  .\gradlew.bat :composeApp:packageMsi --console=plain
  ```
  Output: `composeApp/build/compose/binaries/main/msi/GymProAdmin-1.0.0.msi`

### 5.3 Web (`wasmJs`) Production Bundle Upload
```powershell
.\gradlew.bat :composeApp:wasmJsBrowserDistribution --console=plain
scp -r composeApp/build/dist/wasmJs/productionExecutable/* user@vps:/tmp/gympro-web/
# On the VPS:
sudo rm -rf /srv/gympro-web/* && sudo mv /tmp/gympro-web/* /srv/gympro-web/
```
