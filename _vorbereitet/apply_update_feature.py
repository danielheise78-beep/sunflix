"""Baut das Selbst-Update in das Sunflix-Projekt ein (nach dem Import aufs GitHub-Repo ausführen)."""
import shutil, os, sys
root = sys.argv[1]
src = os.path.dirname(os.path.abspath(__file__))
for rel in ["app/src/main/java/com/example/sunflix/data/Updater.kt",
            "app/src/main/java/com/example/sunflix/ui/UpdateDialog.kt",
            "app/src/main/res/xml/update_paths.xml"]:
    os.makedirs(os.path.dirname(os.path.join(root, rel)), exist_ok=True)
    shutil.copy(os.path.join(src, rel), os.path.join(root, rel))

def sub(p, a, b):
    p = os.path.join(root, p)
    s = open(p, encoding="utf-8").read()
    assert a in s, (p, a[:70])
    open(p, "w", encoding="utf-8").write(s.replace(a, b, 1))

# Build: Token + Repo als BuildConfig, Version aus CI (SUNFLIX_BUILD) oder version.properties
sub("app/build.gradle.kts",
    '''        buildConfigField("String", "OPENROUTER_KEY",''',
    '''        buildConfigField("String", "UPDATE_TOKEN", "\\"${localProps.getProperty("github.update.token", "")}\\"")
        buildConfigField("String", "GITHUB_REPO", "\\"danielheise78-beep/sunflix\\"")
        buildConfigField("String", "OPENROUTER_KEY",''')
sub("app/build.gradle.kts",
    '''}.getProperty("nextBuild", "0").trim().toInt()''',
    '''}.getProperty("nextBuild", "0").trim().toInt().let { local ->
    // Auf GitHub Actions gibt der Workflow die fortlaufende Nummer vor
    System.getenv("SUNFLIX_BUILD")?.toIntOrNull() ?: local
}''')

# Manifest: Installieren erlauben + FileProvider
sub("app/src/main/AndroidManifest.xml",
    '''    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />''',
    '''    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />''')
sub("app/src/main/AndroidManifest.xml",
    '''        <!-- Startbildschirm-Widget „Weiterschauen“ -->''',
    '''        <!-- Selbst-Update: heruntergeladene APK an den Installer übergeben -->
        <provider
            android:name="androidx.core.content.FileProvider"
            android:authorities="${applicationId}.updates"
            android:exported="false"
            android:grantUriPermissions="true">
            <meta-data
                android:name="android.support.FILE_PROVIDER_PATHS"
                android:resource="@xml/update_paths" />
        </provider>

        <!-- Startbildschirm-Widget „Weiterschauen“ -->''')

# Beim Start prüfen
sub("app/src/main/java/com/example/sunflix/MainActivity.kt",
    '''    // Aus Widget/Benachrichtigung: Titel direkt öffnen''',
    '''    // Neue Version auf GitHub? (höchstens 1× am Tag)
    com.example.sunflix.ui.AutoUpdateCheck()

    // Aus Widget/Benachrichtigung: Titel direkt öffnen''')

# Einstellungen: Updates
sub("app/src/main/java/com/example/sunflix/ui/SettingsScreen.kt",
    '''            Card("Info") {
                Text("Sunflix ${com.example.sunflix.BuildConfig.VERSION_NAME}")
            }''',
    '''            Card("🔄 Updates") {
                Text("Installiert: Sunflix ${com.example.sunflix.BuildConfig.VERSION_NAME}")
                if (!com.example.sunflix.data.Updater.available) {
                    Text("Selbst-Update ist in diesem Build nicht eingerichtet.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    var auto by remember { mutableStateOf(com.example.sunflix.data.Updater.autoCheck(context)) }
                    var checking by remember { mutableStateOf(false) }
                    var result by remember { mutableStateOf<String?>(null) }
                    var found by remember { mutableStateOf<com.example.sunflix.data.UpdateInfo?>(null) }
                    val updateScope = androidx.compose.runtime.rememberCoroutineScope()
                    Choice("Automatisch nach Updates suchen", auto) {
                        auto = !auto; com.example.sunflix.data.Updater.setAutoCheck(context, auto)
                    }
                    OutlinedButton(enabled = !checking, onClick = {
                        checking = true; result = null
                        updateScope.launch {
                            result = try {
                                val u = com.example.sunflix.data.Updater.check(context)
                                found = u
                                if (u == null) "✓ Du hast die neueste Version." else null
                            } catch (e: Exception) { "Fehler: ${e.message}" }
                            checking = false
                        }
                    }) { Text(if (checking) "Suche …" else "Nach Updates suchen") }
                    result?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    found?.let { com.example.sunflix.ui.UpdateDialog(it, onDismiss = { found = null }) }
                }
            }

            Card("Info") {
                Text("Sunflix ${com.example.sunflix.BuildConfig.VERSION_NAME}")
            }''')

# Hintergrund: Benachrichtigung bei neuer Version
sub("app/src/main/java/com/example/sunflix/data/BackgroundSync.kt",
    '''        if (client != null && Settings(ctx).notifyNew) runCatching { BackgroundSync.checkNewItems(ctx, client) }''',
    '''        if (client != null && Settings(ctx).notifyNew) runCatching { BackgroundSync.checkNewItems(ctx, client) }
        if (Updater.dueForCheck(ctx)) runCatching { Updater.check(ctx)?.let { BackgroundSync.notifyUpdate(ctx, it) } }''')
sub("app/src/main/java/com/example/sunflix/data/BackgroundSync.kt",
    '''    private fun canNotify(context: Context) =''',
    '''    /** „Sunflix 1.25 ist da“ – Tippen öffnet die App, dort erscheint der Update-Dialog. */
    fun notifyUpdate(context: Context, info: UpdateInfo) {
        if (!canNotify(context)) return
        ensureChannel(context)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("☀ ${info.title} ist da")
            .setContentText(info.notes.lines().firstOrNull()?.ifBlank { null } ?: "Tippen zum Aktualisieren")
            .setContentIntent(ContinueWidget.openIntent(context, null, 90))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(9001, n)
    }

    private fun canNotify(context: Context) =''')
print("Selbst-Update eingebaut")

# ---- Neues App-Icon (adaptiv + einfarbig) ----
for rel in ["app/src/main/res/drawable/ic_launcher_foreground.xml",
            "app/src/main/res/drawable/ic_launcher_background.xml",
            "app/src/main/res/drawable/ic_launcher_monochrome.xml",
            "app/src/main/res/drawable/ic_stat_sunflix.xml",
            "app/src/main/res/mipmap-anydpi/ic_launcher.xml",
            "app/src/main/res/mipmap-anydpi/ic_launcher_round.xml"]:
    shutil.copy(os.path.join(src, rel), os.path.join(root, rel))
# Benachrichtigungen: einfarbiges Symbol statt buntem Vordergrund
p = os.path.join(root, "app/src/main/java/com/example/sunflix/data/BackgroundSync.kt")
s = open(p, encoding="utf-8").read().replace("R.drawable.ic_launcher_foreground", "R.drawable.ic_stat_sunflix")
open(p, "w", encoding="utf-8").write(s)
print("Icon eingebaut")
