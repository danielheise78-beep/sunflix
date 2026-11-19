using System;
using System.Collections.Generic;
using System.Linq;
using System.Net.Http;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Threading.Tasks;

namespace Sunflix.Api
{
    public class AiException : Exception
    {
        public AiException(string message) : base(message) { }
    }

    /// <summary>Spricht mit Claude (Anthropic) oder OpenRouter – mit Prompt-Caching.</summary>
    public static class Ai
    {
        private const string AnthropicEndpoint = "https://api.anthropic.com/v1/messages";
        private const string OpenRouterEndpoint = "https://openrouter.ai/api/v1/chat/completions";
        private static readonly Regex QueryMarker = new Regex("\n\n(ANFRAGE|WUNSCH|SZENE|BEFEHL): ");

        public static bool IsConfigured(PluginConfiguration c) =>
            c.AiProvider == "openrouter" ? !string.IsNullOrWhiteSpace(c.OpenRouterKey) : !string.IsNullOrWhiteSpace(c.AnthropicKey);

        public static string ActiveModel(PluginConfiguration c) =>
            c.AiProvider == "openrouter" ? c.OpenRouterModel : c.AnthropicModel;

        public static Task<string> Ask(PluginConfiguration c, List<AiMessage> messages, double? temperature, int? maxTokens)
        {
            if (!IsConfigured(c)) throw new AiException("Im Sunflix-Plugin ist kein KI-Schlüssel eingetragen");
            messages = messages ?? new List<AiMessage>();
            return c.AiProvider == "openrouter"
                ? OpenRouter(c, messages, temperature, maxTokens)
                : Anthropic(c, messages, maxTokens);
        }

        private static Dictionary<string, object> Block(string text, bool cached)
        {
            var b = new Dictionary<string, object> { ["type"] = "text", ["text"] = text };
            if (cached) b["cache_control"] = new Dictionary<string, object> { ["type"] = "ephemeral" };
            return b;
        }

        /// <summary>Großen, gleichbleibenden Anfang der ersten Benutzer-Nachricht für den Cache markieren.</summary>
        private static List<object> CachedMessages(IEnumerable<AiMessage> messages)
        {
            var outList = new List<object>();
            var marked = false;
            foreach (var m in messages)
            {
                var role = m.Role == "assistant" ? "assistant" : "user";
                var content = m.Content ?? "";
                if (!marked && role == "user" && content.Length > 2000)
                {
                    var matches = QueryMarker.Matches(content);
                    var cut = matches.Count > 0 ? matches[matches.Count - 1].Index : -1;
                    var blocks = cut > 0
                        ? new List<object> { Block(content.Substring(0, cut), true), Block(content.Substring(cut), false) }
                        : new List<object> { Block(content, true) };
                    outList.Add(new Dictionary<string, object> { ["role"] = role, ["content"] = blocks });
                    marked = true;
                }
                else outList.Add(new Dictionary<string, object> { ["role"] = role, ["content"] = content });
            }
            return outList;
        }

        private static async Task<string> Anthropic(PluginConfiguration c, List<AiMessage> messages, int? maxTokens)
        {
            var system = string.Join("\n\n", messages.Where(m => m.Role == "system").Select(m => m.Content ?? ""));
            var req = new Dictionary<string, object>
            {
                ["model"] = string.IsNullOrWhiteSpace(c.AnthropicModel) ? "claude-haiku-5-5" : c.AnthropicModel.Trim(),
                ["max_tokens"] = maxTokens ?? 8192,
                ["messages"] = CachedMessages(messages.Where(m => m.Role != "system")),
                // wenig „Nachdenken“: schneller und günstiger
                ["output_config"] = new Dictionary<string, object> { ["effort"] = "low" },
            };
            if (system.Length > 0) req["system"] = new List<object> { Block(system, true) };

            var msg = new HttpRequestMessage(HttpMethod.Post, AnthropicEndpoint)
            {
                Content = new StringContent(JsonSerializer.Serialize(req), Encoding.UTF8, "application/json")
            };
            msg.Headers.Add("x-api-key", c.AnthropicKey.Trim());
            msg.Headers.Add("anthropic-version", "2023-06-01");
            var resp = await Http.Client.SendAsync(msg).ConfigureAwait(false);
            var text = await resp.Content.ReadAsStringAsync().ConfigureAwait(false);
            var code = (int)resp.StatusCode;
            if (code < 200 || code > 299)
            {
                var server = ErrorMessage(text);
                throw new AiException(
                    code == 401 ? "Claude-Schlüssel ungültig" :
                    server != null && server.IndexOf("credit", StringComparison.OrdinalIgnoreCase) >= 0 ? "Claude-Guthaben aufgebraucht – in der Anthropic Console aufladen" :
                    code == 404 ? $"Claude-Modell „{c.AnthropicModel}“ nicht gefunden" :
                    code == 429 ? "Zu viele Anfragen – kurz warten" :
                    code == 529 ? "Claude ist gerade überlastet – gleich nochmal versuchen" :
                    $"KI-Fehler ({code}){(server != null ? ": " + server : "")}");
            }
            using (var doc = JsonDocument.Parse(text))
            {
                var sb = new StringBuilder();
                if (doc.RootElement.TryGetProperty("content", out var content) && content.ValueKind == JsonValueKind.Array)
                    foreach (var b in content.EnumerateArray())
                        if (b.TryGetProperty("type", out var t) && t.GetString() == "text" && b.TryGetProperty("text", out var tx))
                            sb.Append(tx.GetString());
                return sb.ToString();
            }
        }

        private static async Task<string> OpenRouter(PluginConfiguration c, List<AiMessage> messages, double? temperature, int? maxTokens)
        {
            var model = string.IsNullOrWhiteSpace(c.OpenRouterModel) ? "google/gemini-2.5-flash" : c.OpenRouterModel.Trim();
            var isClaude = model.StartsWith("anthropic/");
            List<object> msgs;
            if (isClaude)
            {
                msgs = new List<object>();
                foreach (var m in messages.Where(m => m.Role == "system"))
                    msgs.Add(new Dictionary<string, object> { ["role"] = "system", ["content"] = new List<object> { Block(m.Content ?? "", true) } });
                msgs.AddRange(CachedMessages(messages.Where(m => m.Role != "system")));
            }
            else
            {
                msgs = messages.Select(m => (object)new Dictionary<string, object>
                {
                    ["role"] = m.Role == "system" ? "system" : m.Role == "assistant" ? "assistant" : "user",
                    ["content"] = m.Content ?? ""
                }).ToList();
            }
            var req = new Dictionary<string, object> { ["model"] = model, ["messages"] = msgs };
            if (!isClaude && temperature.HasValue) req["temperature"] = temperature.Value;
            if (maxTokens.HasValue) req["max_tokens"] = maxTokens.Value;

            var msg = new HttpRequestMessage(HttpMethod.Post, OpenRouterEndpoint)
            {
                Content = new StringContent(JsonSerializer.Serialize(req), Encoding.UTF8, "application/json")
            };
            msg.Headers.Add("Authorization", "Bearer " + c.OpenRouterKey.Trim());
            msg.Headers.Add("HTTP-Referer", "https://sunflix.local");
            msg.Headers.Add("X-Title", "Sunflix");
            var resp = await Http.Client.SendAsync(msg).ConfigureAwait(false);
            var text = await resp.Content.ReadAsStringAsync().ConfigureAwait(false);
            var code = (int)resp.StatusCode;
            if (code < 200 || code > 299)
            {
                var server = ErrorMessage(text);
                throw new AiException(
                    code == 401 ? "OpenRouter-Schlüssel ungültig" :
                    code == 402 ? "OpenRouter-Guthaben aufgebraucht" :
                    code == 429 ? "Zu viele Anfragen – kurz warten" :
                    $"KI-Fehler ({code}){(server != null ? ": " + server : "")}");
            }
            using (var doc = JsonDocument.Parse(text))
            {
                return doc.RootElement.GetProperty("choices")[0].GetProperty("message").GetProperty("content").GetString() ?? "";
            }
        }

        private static string ErrorMessage(string json)
        {
            try
            {
                using (var doc = JsonDocument.Parse(json))
                    if (doc.RootElement.TryGetProperty("error", out var e))
                        return e.ValueKind == JsonValueKind.Object && e.TryGetProperty("message", out var m) ? m.GetString() : e.ToString();
            }
            catch { }
            return null;
        }
    }

    internal static class Http
    {
        public static readonly HttpClient Client = new HttpClient { Timeout = TimeSpan.FromSeconds(180) };

        public static string Normalize(string url)
        {
            var u = (url ?? "").Trim().TrimEnd('/');
            return u.StartsWith("http://", StringComparison.OrdinalIgnoreCase) || u.StartsWith("https://", StringComparison.OrdinalIgnoreCase) ? u : "http://" + u;
        }
    }
}
