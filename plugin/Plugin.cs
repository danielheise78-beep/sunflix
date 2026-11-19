using System;
using System.Collections.Generic;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Common.Plugins;
using MediaBrowser.Model.Plugins;
using MediaBrowser.Model.Serialization;

namespace Sunflix
{
    /// <summary>
    /// Sunflix-Plugin: KI (Claude/OpenRouter), Seerr, Sonarr, Radarr, SABnzbd und AudD laufen über den Server.
    /// Alle Schlüssel bleiben hier – die App enthält keine mehr.
    /// </summary>
    public class Plugin : BasePlugin<PluginConfiguration>, IHasWebPages
    {
        public const string PluginId = "6a3c2f1e-5b7d-4e0a-9c41-2f8d7e3b1a90";

        public static Plugin Instance { get; private set; }

        public Plugin(IApplicationPaths applicationPaths, IXmlSerializer xmlSerializer)
            : base(applicationPaths, xmlSerializer)
        {
            Instance = this;
        }

        public override string Name => "Sunflix";

        public override string Description =>
            "KI und Dienste (Seerr, Sonarr, Radarr, SABnzbd, AudD) für die Sunflix-App – alle Schlüssel bleiben auf dem Server.";

        public override Guid Id => new Guid(PluginId);

        public IEnumerable<PluginPageInfo> GetPages()
        {
            return new[]
            {
                new PluginPageInfo
                {
                    Name = "sunflix",
                    DisplayName = "Sunflix",
                    EmbeddedResourcePath = GetType().Namespace + ".Web.config.html",
                    EnableInMainMenu = true,
                    MenuSection = "server",
                    MenuIcon = "smart_toy"
                },
                new PluginPageInfo
                {
                    Name = "sunflixjs",
                    EmbeddedResourcePath = GetType().Namespace + ".Web.config.js"
                }
            };
        }
    }
}
