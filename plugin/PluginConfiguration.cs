using MediaBrowser.Model.Plugins;

namespace Sunflix
{
    public class PluginConfiguration : BasePluginConfiguration
    {
        /// <summary>"anthropic" oder "openrouter"</summary>
        public string AiProvider { get; set; } = "anthropic";
        public string AnthropicKey { get; set; } = "";
        public string AnthropicModel { get; set; } = "claude-haiku-5-5";
        public string OpenRouterKey { get; set; } = "";
        public string OpenRouterModel { get; set; } = "google/gemini-2.5-flash";

        public string SeerrUrl { get; set; } = "";
        public string SeerrKey { get; set; } = "";
        public string SonarrUrl { get; set; } = "";
        public string SonarrKey { get; set; } = "";
        public string RadarrUrl { get; set; } = "";
        public string RadarrKey { get; set; } = "";
        public string SabUrl { get; set; } = "";
        public string SabKey { get; set; } = "";
        public string AuddKey { get; set; } = "";

        /// <summary>YouTube Data API v3 (Google Cloud Console)</summary>
        public string YouTubeKey { get; set; } = "";
        /// <summary>Lieblingskanäle, eine pro Zeile oder mit Komma: @handle oder Kanal-ID</summary>
        public string YouTubeChannels { get; set; } = "";
    }
}
