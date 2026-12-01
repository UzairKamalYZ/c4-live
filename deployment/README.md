# Running ArchLens (C4) as systemd user services

Postgres and Redis run in Docker. The backend and frontend run on the host, so the
default LLM provider (`claude-cli`) can use your logged-in `claude` CLI.

| Unit | Runs | Port |
|---|---|---|
| `c4-db.service` | `docker compose up postgres redis` | 5432, 6379 |
| `c4-backend.service` | builds the jar (`./mvnw package`), then `java -jar` | 8080 |
| `c4-frontend.service` | `npm install`, then the Vite dev server (`npm run dev`, proxies `/api` to :8080) | 5173 |
| `c4.target` | groups the three | |

The units assume the clone is at `~/c4-live`. Edit the paths in them if it's elsewhere.

## Needs

- Docker, usable by your user (`docker ps` works without sudo)
- JDK 21 (`java -version`) at `/usr/bin/java`
- Node.js + npm
- `claude`, logged in, at `~/.local/bin/claude` (or set `ARCHLENS_CLAUDE_CLI` in `.env` to its full path)
- `~/c4-live/.env` (`cp .env.example .env`). Set `ARCHLENS_TOKEN_ENCRYPTION_KEY`
  (`openssl rand -base64 32`), and add `https://c4.kamtechsolutions.eu` to `ARCHLENS_ALLOWED_ORIGINS`.

## Install

```bash
mkdir -p ~/.config/systemd/user
cp ~/c4-live/deployment/c4*.service ~/c4-live/deployment/c4.target ~/.config/systemd/user/
systemctl --user daemon-reload
systemctl --user enable c4-db c4-backend c4-frontend c4.target
systemctl --user start c4.target
sudo loginctl enable-linger $USER    # keep running after logout and start at boot
```

The first start takes a few minutes: Maven and npm download and build.
The UI is at http://localhost:5173.

Point the domain's proxy (Caddy or cloudflared) at port **5173**. The frontend listens on
`127.0.0.1`. If Caddy runs in Docker, set `C4_LISTEN=172.17.0.1` in `c4-frontend.service`.

## Day to day

| Task | Command |
|---|---|
| Status | `systemctl --user status 'c4*'` |
| Logs | `journalctl --user -u c4-backend -f` (or `c4-frontend`, `c4-db`) |
| Restart all | `systemctl --user restart c4.target` |
| Stop all | `systemctl --user stop c4.target` |
| Deploy new code | `cd ~/c4-live && git pull && systemctl --user restart c4.target` |

After editing `.env`, restart the backend: `systemctl --user restart c4-backend`.
After editing a unit file, run `systemctl --user daemon-reload` first.
