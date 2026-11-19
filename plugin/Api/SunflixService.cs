using System;
using System.Collections.Generic;
using System.Linq;
using System.Net.Http;
using System.Text;
using System.Threading.Tasks;
using MediaBrowser.Controller.Net;
using MediaBrowser.Model.Services;

namespace Sunflix.Api
{
    public class AiMessage
    {
        public string Role { get; set; }
        public string Content { get; set; }
    }

    [Route("/Sunflix/Info", "GET", Summary = "Was das Sunflix-Plugin anbietet")]
    [Authenticated]
    public class InfoRequest : IReturn<InfoResponse> { }

    public class InfoResponse
    {
        public string Version { get; set; }
        public bool Ai { get; set; }
        public string AiProvider { get; set; }
        public string AiModel { get; set; }
        public bool Seerr { get; set; }
        public string SeerrUrl { get; set; }
        public bool Sonarr { get; set; }
        public bool Radarr { get; set; }
        public bool Sab { get; set; }
        public bool SongId { get; set; }
        public bool YouTube { get; set; }
        public List<string> YouTubeChannels { get; set; }
    }

    [Route("/Sunflix/Ai", "POST", Summary = "KI-Anfrage über den Server")]
    [Authenticated]
    public class AiRequest : IReturn<AiResponse>
    {
        public List<AiMessage> Messages { get; set; }
        public double? Temperature { get; set; }
        public int? MaxTokens { get; set; }
    }

    public class AiResponse
    {
        public string Text { get; set; }
        public string Error { get; set; }
    }

    [Route("/Sunflix/Proxy", "POST", Summary = "Seerr/Sonarr/Radarr/SABnzbd über den Server (nur Administratoren)")]
    [Authenticated(Roles = "Admin")]
    public class ProxyRequest : IReturn<ProxyResponse>
    {
        public string Service { get; set; }
        public string Method { get; set; }
        public string Path { get; set; }
        public string Body { get; set; }
    }

    public class ProxyResponse
    {
        public int Status { get; set; }
        public string Body { get; set; }
    }

    [Route("/Sunflix/SongId", "POST", Summary = "Song-Erkennung (AudD) über den Server")]
    [Authenticated]
    public class SongIdRequest : IReturn<ProxyResponse>
    {
        public string AudioBase64 { get; set; }
    }

    [Route("/Sunflix/YouTube", "POST", Summary = "YouTube Data API über den Server")]
    [Authenticated]
    public class YouTubeRequest : IReturn<ProxyResponse>
    {
        /// <summary>z. B. /search?part=snippet&amp;q=…</summary>
        public string Path { get; set; }
    }

    [Route("/Sunflix/Test", "POST", Summary = "Alle eingerichteten Dienste testen")]
    [Authenticated(Roles = "Admin")]
    public class TestRequest : IReturn<TestResponse> { }

    public class TestResponse
    {
        public string Report { get; set; }
    }

    public class SunflixService : IService
    {
        private static PluginConfiguration Config => Plugin.Instance.Configuration;

        public object Get(InfoRequest request)
        {
            var c = Config;
            return new InfoResponse
            {
                Version = typeof(Plugin).Assembly.GetName().Version?.ToString(),
                Ai = Ai.IsConfigured(c),
                AiProvider = c.AiProvider,
                AiModel = Ai.ActiveModel(c),
                Seerr = Has(c.SeerrUrl, c.SeerrKey),
                SeerrUrl = c.SeerrUrl ?? "",
                Sonarr = Has(c.SonarrUrl, c.SonarrKey),
                Radarr = Has(c.RadarrUrl, c.RadarrKey),
                Sab = Has(c.SabUrl, c.SabKey),
                SongId = !string.IsNullOrWhiteSpace(c.AuddKey),
                YouTube = !string.IsNullOrWhiteSpace(c.YouTubeKey),
                YouTubeChannels = (c.YouTubeChannels ?? "")
                    .Split(new[] { ',', '\n', '\r', ';' }, StringSplitOptions.RemoveEmptyEntries)
                    .Select(x => x.Trim()).Where(x => x.Length > 0).ToList(),
            };
        }

        public async Task<object> Post(AiRequest request)
        {
            try
            {
                var text = await Ai.Ask(Config, request.Messages, request.Temperature, request.MaxTokens).ConfigureAwait(false);
                return new AiResponse { Text = text };
            }
            catch (AiException e)
            {
                return new AiResponse { Error = e.Message };
            }
            catch (TaskCanceledException)
            {
                return new AiResponse { Error = "Die KI hat zu lange gebraucht – bitte nochmal versuchen" };
            }
            catch (Exception e)
            {
                return new AiResponse { Error = "KI nicht erreichbar: " + e.Message };
            }
        }

        public async Task<object> Post(ProxyRequest request)
        {
            var c = Config;
            string baseUrl, key;
            var service = (request.Service ?? "").ToLowerInvariant();
            switch (service)
            {
                case "seerr": baseUrl = c.SeerrUrl; key = c.SeerrKey; break;
                case "sonarr": baseUrl = c.SonarrUrl; key = c.SonarrKey; break;
                case "radarr": baseUrl = c.RadarrUrl; key = c.RadarrKey; break;
                case "sabnzbd": baseUrl = c.SabUrl; key = c.SabKey; break;
                default: return new ProxyResponse { Status = 400, Body = "Unbekannter Dienst" };
            }
            if (!Has(baseUrl, key))
                return new ProxyResponse { Status = 503, Body = service + " ist im Sunflix-Plugin nicht eingerichtet" };

            var path = request.Path ?? "/";
            if (!path.StartsWith("/") || path.Contains("://"))
                return new ProxyResponse { Status = 400, Body = "Ungültiger Pfad" };

            try
            {
                var (status, body) = await Forward(service, baseUrl, key, request.Method, path, request.Body).ConfigureAwait(false);
                return new ProxyResponse { Status = status, Body = body };
            }
            catch (Exception e)
            {
                return new ProxyResponse { Status = 502, Body = service + " nicht erreichbar: " + e.Message };
            }
        }

        public async Task<object> Post(SongIdRequest request)
        {
            var c = Config;
            if (string.IsNullOrWhiteSpace(c.AuddKey))
                return new ProxyResponse { Status = 503, Body = "Im Sunflix-Plugin ist kein AudD-Schlüssel eingetragen" };
            try
            {
                var audio = Convert.FromBase64String(request.AudioBase64 ?? "");
                using (var form = new MultipartFormDataContent())
                {
                    form.Add(new StringContent(c.AuddKey.Trim()), "api_token");
                    form.Add(new StringContent("spotify"), "return");
                    var file = new ByteArrayContent(audio);
                    file.Headers.ContentType = new System.Net.Http.Headers.MediaTypeHeaderValue("audio/mpeg");
                    form.Add(file, "file", "snippet.mp3");
                    var resp = await Http.Client.PostAsync("https://api.audd.io/", form).ConfigureAwait(false);
                    return new ProxyResponse
                    {
                        Status = (int)resp.StatusCode,
                        Body = await resp.Content.ReadAsStringAsync().ConfigureAwait(false)
                    };
                }
            }
            catch (Exception e)
            {
                return new ProxyResponse { Status = 502, Body = "AudD nicht erreichbar: " + e.Message };
            }
        }

        private static readonly string[] YouTubeAllowed = { "/search", "/videos", "/channels", "/playlistItems", "/videoCategories" };

        public async Task<object> Post(YouTubeRequest request)
        {
            var c = Config;
            if (string.IsNullOrWhiteSpace(c.YouTubeKey))
                return new ProxyResponse { Status = 503, Body = "Im Sunflix-Plugin ist kein YouTube-Schlüssel eingetragen" };
            var path = request.Path ?? "";
            if (!YouTubeAllowed.Any(a => path.StartsWith(a + "?")) || path.Contains("://"))
                return new ProxyResponse { Status = 400, Body = "Ungültige YouTube-Anfrage" };
            try
            {
                var url = "https://www.googleapis.com/youtube/v3" + path + "&key=" + Uri.EscapeDataString(c.YouTubeKey.Trim());
                var resp = await Http.Client.GetAsync(url).ConfigureAwait(false);
                return new ProxyResponse
                {
                    Status = (int)resp.StatusCode,
                    Body = await resp.Content.ReadAsStringAsync().ConfigureAwait(false)
                };
            }
            catch (Exception e)
            {
                return new ProxyResponse { Status = 502, Body = "YouTube nicht erreichbar: " + e.Message };
            }
        }

        public async Task<object> Post(TestRequest request)
        {
            var c = Config;
            var sb = new StringBuilder();

            if (Ai.IsConfigured(c))
            {
                try
                {
                    var answer = await Ai.Ask(c, new List<AiMessage> { new AiMessage { Role = "user", Content = "Antworte nur mit: OK" } }, null, 16).ConfigureAwait(false);
                    sb.AppendLine($"✓ KI ({Ai.ActiveModel(c)}): {answer.Trim()}");
                }
                catch (Exception e) { sb.AppendLine("✗ KI: " + e.Message); }
            }
            else sb.AppendLine("– KI: kein Schlüssel");

            await Check(sb, "Seerr", "seerr", c.SeerrUrl, c.SeerrKey, "/api/v1/status").ConfigureAwait(false);
            await Check(sb, "Sonarr", "sonarr", c.SonarrUrl, c.SonarrKey, "/api/v3/system/status").ConfigureAwait(false);
            await Check(sb, "Radarr", "radarr", c.RadarrUrl, c.RadarrKey, "/api/v3/system/status").ConfigureAwait(false);
            await Check(sb, "SABnzbd", "sabnzbd", c.SabUrl, c.SabKey, "/api?output=json&mode=version").ConfigureAwait(false);
            sb.AppendLine(string.IsNullOrWhiteSpace(c.AuddKey) ? "– AudD: kein Schlüssel" : "• AudD: Schlüssel eingetragen");
            if (string.IsNullOrWhiteSpace(c.YouTubeKey)) sb.AppendLine("– YouTube: kein Schlüssel");
            else
            {
                try
                {
                    var r = await Http.Client.GetAsync("https://www.googleapis.com/youtube/v3/videoCategories?part=snippet&regionCode=DE&key=" +
                        Uri.EscapeDataString(c.YouTubeKey.Trim())).ConfigureAwait(false);
                    var code = (int)r.StatusCode;
                    sb.AppendLine(code >= 200 && code < 300 ? "✓ YouTube" : code == 400 || code == 403 ? "✗ YouTube: Schlüssel ungültig oder API nicht aktiviert" : $"✗ YouTube: Fehler {code}");
                }
                catch (Exception e) { sb.AppendLine("✗ YouTube: nicht erreichbar (" + e.Message + ")"); }
            }
            return new TestResponse { Report = sb.ToString().Trim() };
        }

        private static async Task Check(StringBuilder sb, string label, string service, string url, string key, string path)
        {
            if (!Has(url, key)) { sb.AppendLine($"– {label}: nicht eingerichtet"); return; }
            try
            {
                var (status, _) = await Forward(service, url, key, "GET", path, null).ConfigureAwait(false);
                sb.AppendLine(status >= 200 && status < 300 ? $"✓ {label}" :
                    status == 401 || status == 403 ? $"✗ {label}: API-Schlüssel ungültig" : $"✗ {label}: Fehler {status}");
            }
            catch (Exception e) { sb.AppendLine($"✗ {label}: nicht erreichbar ({e.Message})"); }
        }

        private static async Task<(int, string)> Forward(string service, string baseUrl, string key, string method, string path, string body)
        {
            var url = Http.Normalize(baseUrl) + path;
            if (service == "sabnzbd") url += (path.Contains("?") ? "&" : "?") + "apikey=" + Uri.EscapeDataString(key.Trim());
            var msg = new HttpRequestMessage(new HttpMethod(string.IsNullOrWhiteSpace(method) ? "GET" : method.ToUpperInvariant()), url);
            if (service != "sabnzbd") msg.Headers.Add("X-Api-Key", key.Trim());
            msg.Headers.Add("Accept", "application/json");
            if (!string.IsNullOrEmpty(body)) msg.Content = new StringContent(body, Encoding.UTF8, "application/json");
            var resp = await Http.Client.SendAsync(msg).ConfigureAwait(false);
            return ((int)resp.StatusCode, await resp.Content.ReadAsStringAsync().ConfigureAwait(false));
        }

        private static bool Has(string url, string key) => !string.IsNullOrWhiteSpace(url) && !string.IsNullOrWhiteSpace(key);
    }
}
