# ☀ Sunflix

Eigener Emby-Client für Android, Android TV und Tablets – mit DVD-/Blu-ray-Menüs, KI-Suche, Szenen-Suche, X-Ray, TV-Sendern und vielem mehr.

## Bauen

Jeder Push auf `main` baut automatisch eine neue Version (**Sunflix 1.N**) über GitHub Actions.
Die fertige APK liegt unter **Releases** – auf dem Handy öffnen und installieren.

Benötigte Repository-Secrets:

| Secret | Inhalt |
|---|---|
| `OPENROUTER_KEY` | API-Schlüssel für die KI-Funktionen (optional) |
| `UPDATE_TOKEN` | GitHub-Token (fine-grained, nur dieses Repo, *Contents: Read-only*) – damit sich die App selbst aktualisieren kann |
