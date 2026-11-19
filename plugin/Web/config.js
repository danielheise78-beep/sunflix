define(['loading', 'emby-input', 'emby-button', 'emby-select', 'emby-checkbox'], function (loading) {
    'use strict';

    var pluginId = '6a3c2f1e-5b7d-4e0a-9c41-2f8d7e3b1a90';
    var fields = ['AiProvider', 'AnthropicKey', 'AnthropicModel', 'OpenRouterKey', 'OpenRouterModel',
        'SeerrUrl', 'SeerrKey', 'SonarrUrl', 'SonarrKey', 'RadarrUrl', 'RadarrKey', 'SabUrl', 'SabKey', 'AuddKey', 'YouTubeKey', 'YouTubeChannels'];

    function load(view) {
        loading.show();
        ApiClient.getPluginConfiguration(pluginId).then(function (config) {
            fields.forEach(function (f) {
                var el = view.querySelector('#' + f);
                if (el) el.value = config[f] || '';
            });
            if (!view.querySelector('#AiProvider').value) view.querySelector('#AiProvider').value = 'anthropic';
            loading.hide();
        });
    }

    function save(view) {
        loading.show();
        return ApiClient.getPluginConfiguration(pluginId).then(function (config) {
            fields.forEach(function (f) {
                var el = view.querySelector('#' + f);
                if (el) config[f] = (el.value || '').trim();
            });
            return ApiClient.updatePluginConfiguration(pluginId, config).then(function (result) {
                loading.hide();
                Dashboard.processPluginConfigurationUpdateResult(result);
            });
        });
    }

    function test(view) {
        var out = view.querySelector('#sunflixTestResult');
        out.textContent = 'Teste …';
        save(view).then(function () {
            return ApiClient.ajax({ type: 'POST', url: ApiClient.getUrl('Sunflix/Test'), dataType: 'json' });
        }).then(function (res) {
            if (res && typeof res.json === 'function') return res.json();
            return res;
        }).then(function (res) {
            out.textContent = (res && res.Report) || 'Keine Antwort';
        }).catch(function (e) {
            out.textContent = 'Test fehlgeschlagen: ' + (e && (e.statusText || e.message) || e);
        });
    }

    return function (view) {
        view.querySelector('form').addEventListener('submit', function (e) {
            e.preventDefault();
            e.stopPropagation();
            save(view);
            return false;
        });
        view.querySelector('#btnSunflixTest').addEventListener('click', function () { test(view); });
        view.addEventListener('viewshow', function () { load(view); });
    };
});
