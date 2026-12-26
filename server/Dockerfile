FROM python:3.12-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 SUNFLIX_DATA=/config
WORKDIR /srv
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
# Deutsche Stimme „Thorsten“ (CC0) für die Kino-Ansage, fest auf eine geprüfte Fassung
RUN python - <<'PY'
import hashlib, os, urllib.request
base = "https://huggingface.co/rhasspy/piper-voices/resolve/v1.0.0/de/de_DE/thorsten/high/de_DE-thorsten-high.onnx"
os.makedirs("voice", exist_ok=True)
for end, want in (("", "9df1c43c61149ef9b39e618e2b861fbe41e1fcea9390b2dac62e8761573ea4f1"),
                  (".json", "6de734444e4c3f9e33b7ebe2746dbc19b71e85f613e79c65acf623200b99a76a")):
    data = urllib.request.urlopen(base + end, timeout=300).read()
    if hashlib.sha256(data).hexdigest() != want:
        raise SystemExit("Prüfsumme der Stimme stimmt nicht")
    open("voice/thorsten.onnx" + end, "wb").write(data)
PY
COPY app ./app
# Spricht die Stimme im fertigen Abbild wirklich? (nur amd64 – unter Emulation wäre das zu langsam)
ARG TARGETARCH
RUN if [ "$TARGETARCH" = "amd64" ]; then SUNFLIX_DATA=/tmp/probe python -c "from app import voice; assert len(voice._make_local('Probe.', voice.config())) > 20000; import miniaudio" && rm -rf /tmp/probe; fi
ARG VERSION=dev
ENV SUNFLIX_VERSION=$VERSION
VOLUME /config
EXPOSE 8080
HEALTHCHECK --interval=60s --timeout=5s CMD python -c "import urllib.request;urllib.request.urlopen('http://127.0.0.1:8080/health')" || exit 1
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8080", "--proxy-headers", "--forwarded-allow-ips", "*"]
