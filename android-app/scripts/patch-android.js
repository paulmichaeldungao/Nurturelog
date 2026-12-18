// Runs after `npx cap add android && npx cap sync android` (in GitHub Actions).
// Adds the real-alarm code, sounds, icons, permissions and a stable signing key setup.
const fs = require('fs'), path = require('path');
const root = path.join(__dirname, '..');
const app = path.join(root, 'android', 'app');
const main = path.join(app, 'src', 'main');
const res = path.join(main, 'res');
if (!fs.existsSync(res)) { console.error('Android project not found'); process.exit(1); }
const copy = (from, toDir, name) => { fs.mkdirSync(toDir, { recursive: true }); fs.copyFileSync(path.join(root, from), path.join(toDir, name || path.basename(from))); };

// 1) sounds + notification icon
copy('resources/nurture_alarm.wav', path.join(res, 'raw'));
copy('resources/nurture_chime.wav', path.join(res, 'raw'));
copy('resources/nl_wake.wav', path.join(res, 'raw'));
copy('resources/ic_stat_nurture.png', path.join(res, 'drawable'));

// 2) app icon (plain PNGs; drop the default adaptive icon)
for (const d of ['mdpi', 'hdpi', 'xhdpi', 'xxhdpi', 'xxxhdpi']) {
  const dir = path.join(res, 'mipmap-' + d);
  copy(`resources/ic_launcher_${d}.png`, dir, 'ic_launcher.png');
  copy(`resources/ic_launcher_${d}.png`, dir, 'ic_launcher_round.png');
  try { fs.unlinkSync(path.join(dir, 'ic_launcher_foreground.png')); } catch (e) {}
}
fs.rmSync(path.join(res, 'mipmap-anydpi-v26'), { recursive: true, force: true });

// 3) Java: the alarm plugin, receiver, ringing service, and MainActivity that registers the plugin
const javaDir = path.join(main, 'java', 'com', 'paulmichaeldungao', 'nurturelog');
fs.mkdirSync(javaDir, { recursive: true });
for (const f of fs.readdirSync(path.join(root, 'native'))) if (f.endsWith('.java')) copy('native/' + f, javaDir);
for (const f of fs.readdirSync(javaDir)) if (f === 'MainActivity.kt') fs.unlinkSync(path.join(javaDir, f));

// 4) manifest: permissions, receiver, service, show over lock screen
const manifest = path.join(main, 'AndroidManifest.xml');
let xml = fs.readFileSync(manifest, 'utf8');
const perms = [
  'android.permission.POST_NOTIFICATIONS', 'android.permission.USE_EXACT_ALARM', 'android.permission.RECEIVE_BOOT_COMPLETED',
  'android.permission.VIBRATE', 'android.permission.WAKE_LOCK', 'android.permission.USE_FULL_SCREEN_INTENT',
  'android.permission.FOREGROUND_SERVICE', 'android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK', 'android.permission.MODIFY_AUDIO_SETTINGS'
];
for (const p of perms) if (!xml.includes(`"${p}"`)) xml = xml.replace('<application', `<uses-permission android:name="${p}" />\n    <application`);
// Raj's voice: let the app find the phone's text-to-speech engine (Android 11+)
if (!xml.includes('TTS_SERVICE')) xml = xml.replace('<application', '<queries><intent><action android:name="android.intent.action.TTS_SERVICE" /></intent></queries>\n    <application');
if (!xml.includes('SCHEDULE_EXACT_ALARM')) xml = xml.replace('<application', '<uses-permission android:name="android.permission.SCHEDULE_EXACT_ALARM" android:maxSdkVersion="32" />\n    <application');
if (!xml.includes('.AlarmReceiver')) xml = xml.replace('</application>', `    <receiver android:name=".AlarmReceiver" android:exported="false" />
        <service android:name=".AlarmService" android:exported="false" android:foregroundServiceType="mediaPlayback" />
        <activity android:name=".AlarmActivity" android:exported="false" android:showWhenLocked="true" android:turnScreenOn="true" android:excludeFromRecents="true" android:launchMode="singleInstance" android:taskAffinity="" android:screenOrientation="portrait" android:theme="@style/AppTheme.NoActionBar" />
    </application>`);
xml = xml.replace(/<activity([^>]*?)android:name="\.MainActivity"/, (m, a) => m.includes('showWhenLocked') ? m : `<activity${a}android:showWhenLocked="true" android:turnScreenOn="true" android:name=".MainActivity"`);
fs.writeFileSync(manifest, xml);

// 5) sign every build with the same key, so new versions install over the old one
const gradle = path.join(app, 'build.gradle');
let g = fs.readFileSync(gradle, 'utf8');
if (!g.includes('signingConfigs.nl')) {
  g += `
android {
    signingConfigs {
        nl {
            storeFile file('nurturelog.jks')
            storePassword System.getenv('NL_KEY_PASS') ?: 'nurturelog'
            keyAlias 'nurturelog'
            keyPassword System.getenv('NL_KEY_PASS') ?: 'nurturelog'
        }
    }
    buildTypes {
        debug { signingConfig signingConfigs.nl }
        release { signingConfig signingConfigs.nl; minifyEnabled false }
    }
}
`;
  fs.writeFileSync(gradle, g);
}
console.log('NurtureLog: real alarms, sounds, icons, permissions and signing added');
