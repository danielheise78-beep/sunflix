# ☀ Sunflix

Eigener Emby-Client für Android, Android TV und Tablets – mit DVD-/Blu-ray-Menüs, KI-Suche, Szenen-Suche, X-Ray, TV-Sendern und vielem mehr.

## Bauen

Jeder Push auf `main` baut automatisch eine neue Version (**Sunflix 1.N**) über GitHub Actions.
Die fertige APK liegt unter **Releases** – auf dem Handy öffnen und installieren.

Vor jeder Veröffentlichung laufen die Tests. Repository-Secrets werden nicht gebraucht: In den Apps stecken **keine API-Schlüssel**, weil die Downloads öffentlich sind. Schlüssel werden im Sunflix-Server (oder Emby-Plugin) eingetragen.
