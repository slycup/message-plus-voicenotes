package com.voicenote.ptt;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.StrictMode;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {

    private static final int PERM_REQUEST = 100;
    private static final String GITHUB_REPO = "slycup/message-plus-voicenotes";
    private static final String RELEASES_URL =
            "https://api.github.com/repos/" + GITHUB_REPO + "/releases/latest";

    public static final String PREFS_NAME = "ptt_prefs";
    public static final String KEY_KEYCODE = "trigger_keycode";
    public static final String KEY_SCANCODE = "trigger_scancode";
    public static final int DEFAULT_KEYCODE = 287;
    public static final int DEFAULT_SCANCODE = 231;

    private TextView statusText;
    private TextView buttonInfoText;
    private TextView updateText;
    private Button setButtonBtn;
    private Button updateBtn;
    private boolean waitingForKey = false;
    private long downloadId = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().build());

        android.widget.LinearLayout layout = new android.widget.LinearLayout(this);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        layout.setPadding(32, 32, 32, 32);

        statusText = new TextView(this);
        statusText.setTextSize(16);
        layout.addView(statusText);

        TextView spacer = new TextView(this);
        spacer.setText("\n");
        layout.addView(spacer);

        buttonInfoText = new TextView(this);
        buttonInfoText.setTextSize(14);
        layout.addView(buttonInfoText);

        setButtonBtn = new Button(this);
        setButtonBtn.setText("Set Trigger Button");
        setButtonBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                waitingForKey = true;
                setButtonBtn.setText("Press any button...");
                buttonInfoText.setText("Press the hardware button you want to use for recording.");
            }
        });
        layout.addView(setButtonBtn);

        Button resetBtn = new Button(this);
        resetBtn.setText("Reset to Default (PTT)");
        resetBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                prefs.edit()
                        .putInt(KEY_KEYCODE, DEFAULT_KEYCODE)
                        .putInt(KEY_SCANCODE, DEFAULT_SCANCODE)
                        .apply();
                updateButtonInfo();
            }
        });
        layout.addView(resetBtn);

        TextView spacer2 = new TextView(this);
        spacer2.setText("\n");
        layout.addView(spacer2);

        Button permBtn = new Button(this);
        permBtn.setText("Grant Permissions");
        permBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestPermissions(new String[]{
                        Manifest.permission.RECORD_AUDIO,
                        Manifest.permission.READ_SMS,
                        Manifest.permission.READ_CONTACTS,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        Manifest.permission.READ_EXTERNAL_STORAGE
                }, PERM_REQUEST);
            }
        });
        layout.addView(permBtn);

        Button accessBtn = new Button(this);
        accessBtn.setText("Open Accessibility Settings");
        accessBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                startActivity(intent);
            }
        });
        layout.addView(accessBtn);

        TextView spacer3 = new TextView(this);
        spacer3.setText("\n");
        layout.addView(spacer3);

        updateText = new TextView(this);
        updateText.setTextSize(14);
        updateText.setText("Checking for updates...");
        layout.addView(updateText);

        updateBtn = new Button(this);
        updateBtn.setText("Check for Updates");
        updateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkForUpdates();
            }
        });
        layout.addView(updateBtn);

        setContentView(layout);
        updateStatus();
        updateButtonInfo();
        checkForUpdates();

        registerReceiver(onDownloadComplete, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(onDownloadComplete); } catch (Exception e) {}
    }

    private final BroadcastReceiver onDownloadComplete = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            if (id == downloadId) {
                installDownloadedApk();
            }
        }
    };

    private void checkForUpdates() {
        updateText.setText("Checking for updates...");
        updateBtn.setEnabled(false);

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    URL url = new URL(RELEASES_URL);
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestProperty("Accept", "application/vnd.github.v3+json");
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(10000);

                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(conn.getInputStream()));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                    reader.close();

                    JSONObject release = new JSONObject(sb.toString());
                    final String tagName = release.getString("tag_name");
                    JSONArray assets = release.getJSONArray("assets");

                    String apkUrl = null;
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject asset = assets.getJSONObject(i);
                        if (asset.getString("name").endsWith(".apk")) {
                            apkUrl = asset.getString("browser_download_url");
                            break;
                        }
                    }

                    final String downloadUrl = apkUrl;
                    final String currentVersion = getPackageManager()
                            .getPackageInfo(getPackageName(), 0).versionName;

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            updateBtn.setEnabled(true);
                            String remoteVer = tagName.startsWith("v") ? tagName.substring(1) : tagName;
                            if (remoteVer.equals(currentVersion)) {
                                updateText.setText("You're up to date! (v" + currentVersion + ")");
                            } else if (downloadUrl != null) {
                                updateText.setText("Update available: " + tagName
                                        + " (current: v" + currentVersion + ")");
                                updateBtn.setText("Download & Install");
                                updateBtn.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        downloadAndInstall(downloadUrl, tagName);
                                    }
                                });
                            } else {
                                updateText.setText("Update " + tagName + " found but no APK attached.");
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            updateBtn.setEnabled(true);
                            updateText.setText("Update check failed: " + e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private void downloadAndInstall(String apkUrl, String tagName) {
        try {
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            String fileName = "message-plus-voicenotes-" + tagName + ".apk";

            // Remove old download if exists
            File oldFile = new File(dir, fileName);
            if (oldFile.exists()) oldFile.delete();

            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(apkUrl));
            request.setTitle("Message Plus Voicenotes " + tagName);
            request.setDescription("Downloading update...");
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);

            downloadId = dm.enqueue(request);
            updateText.setText("Downloading " + tagName + "...");
            updateBtn.setEnabled(false);

            // Store filename for install
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                    .putString("update_file", new File(dir, fileName).getAbsolutePath())
                    .apply();

        } catch (Exception e) {
            Toast.makeText(this, "Download failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            updateBtn.setEnabled(true);
        }
    }

    private void installDownloadedApk() {
        String path = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getString("update_file", null);
        if (path == null) return;

        File apkFile = new File(path);
        if (!apkFile.exists()) {
            Toast.makeText(this, "Downloaded file not found", Toast.LENGTH_SHORT).show();
            return;
        }

        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(Uri.fromFile(apkFile), "application/vnd.android.package-archive");
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);

        updateText.setText("Installing...");
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (waitingForKey) {
            SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            prefs.edit()
                    .putInt(KEY_KEYCODE, keyCode)
                    .putInt(KEY_SCANCODE, event.getScanCode())
                    .apply();
            waitingForKey = false;
            setButtonBtn.setText("Set Trigger Button");
            updateButtonInfo();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatus();
        updateButtonInfo();
    }

    private void updateButtonInfo() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int keycode = prefs.getInt(KEY_KEYCODE, DEFAULT_KEYCODE);
        int scancode = prefs.getInt(KEY_SCANCODE, DEFAULT_SCANCODE);
        String name = KeyEvent.keyCodeToString(keycode);
        buttonInfoText.setText("Trigger button: " + name + "\n(keycode=" + keycode + ", scancode=" + scancode + ")");
    }

    private void updateStatus() {
        StringBuilder sb = new StringBuilder();
        try {
            String ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            sb.append("Message Plus Voicenotes v").append(ver).append("\n\n");
        } catch (Exception e) {
            sb.append("Message Plus Voicenotes\n\n");
        }

        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        boolean sms = checkSelfPermission(Manifest.permission.READ_SMS)
                == PackageManager.PERMISSION_GRANTED;
        boolean contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED;
        boolean storage = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;

        sb.append("Microphone: ").append(mic ? "OK" : "NEEDED").append("\n");
        sb.append("Read SMS: ").append(sms ? "OK" : "NEEDED").append("\n");
        sb.append("Contacts: ").append(contacts ? "OK" : "NEEDED").append("\n");
        sb.append("Storage: ").append(storage ? "OK" : "NEEDED").append("\n");

        boolean accessible = isAccessibilityEnabled();
        sb.append("Accessibility: ").append(accessible ? "OK" : "NEEDED").append("\n");

        sb.append("\n");
        if (mic && sms && contacts && storage && accessible) {
            sb.append("All set! Open a chat in Message+ and hold the trigger button to record.");
        } else {
            sb.append("Grant all permissions and enable Accessibility to use.");
        }

        statusText.setText(sb.toString());
    }

    private boolean isAccessibilityEnabled() {
        try {
            String enabledServices = Settings.Secure.getString(
                    getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabledServices != null) {
                return enabledServices.contains("com.voicenote.ptt/.PTTAccessibilityService")
                        || enabledServices.contains("com.voicenote.ptt/com.voicenote.ptt.PTTAccessibilityService");
            }
        } catch (Exception e) {
            // ignore
        }
        return false;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        updateStatus();
    }
}
