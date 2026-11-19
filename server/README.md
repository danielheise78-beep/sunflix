# Sunflix-Server (Docker)

KI, Seerr, Sonarr, Radarr, SABnzbd, AudD und YouTube für alle Sunflix-Apps – mit Weboberfläche.
Alle Schlüssel liegen nur hier, die Apps brauchen keine.

## Starten

```yaml
services:
  sunflix-server:
    image: ghcr.io/danielheise78-beep/sunflix-server:latest
    container_name: sunflix-server
    restart: unless-stopped
    ports:
      - "8090:8080"
    volumes:
      - ./sunflix-server:/config
    environment:
      - TZ=Europe/Berlin
```

Dann `http://<server>:8090` öffnen → Emby-Adresse eintragen → mit Emby-Admin anmelden.

## Damit die Apps den Server finden

Entweder in der App unter Einstellungen → API-Schlüssel / Wünsche → „Sunflix-Server“ die Adresse eintragen,
oder im Reverse-Proxy unter der Emby-Domain den Pfad `/sunflix/` auf den Container leiten – dann finden ihn alle Apps automatisch:

```nginx
location /sunflix/ {
    proxy_pass http://sunflix-server:8080/;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_read_timeout 200s;
}
```
