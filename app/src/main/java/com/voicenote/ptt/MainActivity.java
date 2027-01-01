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
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.StrictMode;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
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
    public static final String KEY_ATTACH_METHOD = "attach_method";
    public static final String KEY_AUDIO_QUALITY = "audio_quality";
    public static final int DEFAULT_KEYCODE = 287;
    public static final int DEFAULT_SCANCODE = 231;

    private static final String[] ATTACH_METHODS = {"auto", "menu", "quick"};
    private static final String[] ATTACH_LABELS = {
            "Auto — reads group members, menu fallback for large groups",
            "Menu — always uses Options menu (most reliable)",
            "Quick — name lookup only, skips panel (fastest)"
    };
    private static final String[] ATTACH_SHORT = {"Auto", "Menu Always", "Quick"};

    private static final String[] QUALITY_KEYS = {"low", "medium", "high"};
    private static final String[] QUALITY_LABELS = {
            "Low — AMR, ~1 KB/s (recommended for texting)",
            "Medium — AMR-WB, ~3 KB/s (clearer voice)",
            "High — AAC, ~8 KB/s (best clarity)"
    };
    private static final String[] QUALITY_SHORT = {"Low (AMR)", "Medium (AMR-WB)", "High (AAC)"};

    private static final int BG_DARK = 0xFF2D2D3A;
    private static final int BG_CARD = 0xFF3A3A4A;
    private static final int ACCENT = 0xFF5566AA;
    private static final int HIGHLIGHT = 0xFFFF6B6B;
    private static final int TEXT_PRIMARY = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0xFFBBBBBB;
    private static final int GREEN = 0xFF66DD77;
    private static final int RED = 0xFFFF6B6B;

    private TextView statusText;
    private TextView buttonInfoText;
    private TextView methodInfoText;
    private TextView qualityInfoText;
    private TextView updateText;
    private Button setButtonBtn;
    private Button updateBtn;
    private boolean waitingForKey = false;
    private long downloadId = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().build());
        if (getActionBar() != null) getActionBar().hide();

        ScrollView scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(BG_DARK);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(12, 8, 12, 12);

        // --- Header ---
        TextView title = new TextView(this);
        try {
            String ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            title.setText("Msg+ Voicenotes  v" + ver);
        } catch (Exception e) {
            title.setText("Msg+ Voicenotes");
        }
        title.setTextSize(18);
        title.setTextColor(TEXT_PRIMARY);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, 4);
        layout.addView(title);

        // --- Status card ---
        LinearLayout statusCard = makeCard();
        statusText = new TextView(this);
        statusText.setTextSize(14);
        statusText.setTextColor(TEXT_PRIMARY);
        statusCard.addView(statusText);
        layout.addView(statusCard);

        // --- Trigger button card ---
        LinearLayout triggerCard = makeCard();

        TextView triggerLabel = new TextView(this);
        triggerLabel.setText("Trigger Button");
        triggerLabel.setTextSize(13);
        triggerLabel.setTextColor(HIGHLIGHT);
        triggerLabel.setTypeface(null, Typeface.BOLD);
        triggerCard.addView(triggerLabel);

        buttonInfoText = new TextView(this);
        buttonInfoText.setTextSize(14);
        buttonInfoText.setTextColor(TEXT_PRIMARY);
        buttonInfoText.setPadding(0, 2, 0, 4);
        triggerCard.addView(buttonInfoText);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        setButtonBtn = makeSmallButton("Set Button");
        setButtonBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                waitingForKey = true;
                setButtonBtn.setText("Press key...");
                buttonInfoText.setText("Press the hardware button\nyou want to use.");
                buttonInfoText.setTextColor(HIGHLIGHT);
            }
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        lp1.setMargins(0, 0, 4, 0);
        setButtonBtn.setLayoutParams(lp1);
        btnRow.addView(setButtonBtn);

        Button resetBtn = makeSmallButton("Reset (PTT)");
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
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        lp2.setMargins(4, 0, 0, 0);
        resetBtn.setLayoutParams(lp2);
        btnRow.addView(resetBtn);

        triggerCard.addView(btnRow);
        layout.addView(triggerCard);

        // --- Attach Method card ---
        LinearLayout methodCard = makeCard();

        TextView methodLabel = new TextView(this);
        methodLabel.setText("Attach Method");
        methodLabel.setTextSize(13);
        methodLabel.setTextColor(HIGHLIGHT);
        methodLabel.setTypeface(null, Typeface.BOLD);
        methodCard.addView(methodLabel);

        methodInfoText = new TextView(this);
        methodInfoText.setTextSize(12);
        methodInfoText.setTextColor(TEXT_DIM);
        methodInfoText.setPadding(0, 2, 0, 4);
        methodCard.addView(methodInfoText);

        Button methodBtn = makeSmallButton("Change Method");
        methodBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                String current = prefs.getString(KEY_ATTACH_METHOD, "auto");
                int idx = 0;
                for (int i = 0; i < ATTACH_METHODS.length; i++) {
                    if (ATTACH_METHODS[i].equals(current)) { idx = i; break; }
                }
                idx = (idx + 1) % ATTACH_METHODS.length;
                prefs.edit().putString(KEY_ATTACH_METHOD, ATTACH_METHODS[idx]).apply();
                updateMethodInfo();
            }
        });
        methodCard.addView(methodBtn);
        layout.addView(methodCard);

        // --- Audio Quality card ---
        LinearLayout qualityCard = makeCard();

        TextView qualityLabel = new TextView(this);
        qualityLabel.setText("Audio Quality");
        qualityLabel.setTextSize(13);
        qualityLabel.setTextColor(HIGHLIGHT);
        qualityLabel.setTypeface(null, Typeface.BOLD);
        qualityCard.addView(qualityLabel);

        qualityInfoText = new TextView(this);
        qualityInfoText.setTextSize(12);
        qualityInfoText.setTextColor(TEXT_DIM);
        qualityInfoText.setPadding(0, 2, 0, 4);
        qualityCard.addView(qualityInfoText);

        Button qualityBtn = makeSmallButton("Change Quality");
        qualityBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                String current = prefs.getString(KEY_AUDIO_QUALITY, "low");
                int idx = 0;
                for (int i = 0; i < QUALITY_KEYS.length; i++) {
                    if (QUALITY_KEYS[i].equals(current)) { idx = i; break; }
                }
                idx = (idx + 1) % QUALITY_KEYS.length;
                prefs.edit().putString(KEY_AUDIO_QUALITY, QUALITY_KEYS[idx]).apply();
                updateQualityInfo();
            }
        });
        qualityCard.addView(qualityBtn);
        layout.addView(qualityCard);

        // --- Setup card ---
        LinearLayout setupCard = makeCard();

        TextView setupLabel = new TextView(this);
        setupLabel.setText("Setup");
        setupLabel.setTextSize(13);
        setupLabel.setTextColor(HIGHLIGHT);
        setupLabel.setTypeface(null, Typeface.BOLD);
        setupLabel.setPadding(0, 0, 0, 4);
        setupCard.addView(setupLabel);

        LinearLayout setupRow = new LinearLayout(this);
        setupRow.setOrientation(LinearLayout.HORIZONTAL);

        Button permBtn = makeSmallButton("Permissions");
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
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        lp3.setMargins(0, 0, 4, 0);
        permBtn.setLayoutParams(lp3);
        setupRow.addView(permBtn);

        Button accessBtn = makeSmallButton("Accessibility");
        accessBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                startActivity(intent);
            }
        });
        LinearLayout.LayoutParams lp4 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        lp4.setMargins(4, 0, 0, 0);
        accessBtn.setLayoutParams(lp4);
        setupRow.addView(accessBtn);

        setupCard.addView(setupRow);
        layout.addView(setupCard);

        // --- Update card ---
        LinearLayout updateCard = makeCard();

        updateText = new TextView(this);
        updateText.setTextSize(14);
        updateText.setTextColor(TEXT_PRIMARY);
        updateText.setText("Press to check for updates");
        updateText.setTextColor(TEXT_DIM);
        updateCard.addView(updateText);

        updateBtn = makeSmallButton("Check for Updates");
        updateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkForUpdates();
            }
        });
        updateCard.addView(updateBtn);

        layout.addView(updateCard);

        scrollView.addView(layout);
        setContentView(scrollView);
        updateStatus();
        updateButtonInfo();
        updateMethodInfo();
        updateQualityInfo();

        registerReceiver(onDownloadComplete, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(10, 6, 10, 6);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(BG_CARD);
        bg.setCornerRadius(8);
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 4, 0, 4);
        card.setLayoutParams(lp);
        return card;
    }

    private Button makeSmallButton(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextSize(13);
        btn.setTextColor(TEXT_PRIMARY);
        btn.setAllCaps(false);

        final GradientDrawable normalBg = new GradientDrawable();
        normalBg.setColor(ACCENT);
        normalBg.setCornerRadius(6);

        final GradientDrawable focusBg = new GradientDrawable();
        focusBg.setColor(HIGHLIGHT);
        focusBg.setCornerRadius(6);
        focusBg.setStroke(3, 0xFFFFFFFF);

        btn.setBackground(normalBg);
        btn.setPadding(8, 6, 8, 6);
        btn.setMinimumHeight(0);
        btn.setMinHeight(0);
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(false);

        btn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) {
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(HIGHLIGHT);
                    bg.setCornerRadius(6);
                    bg.setStroke(3, 0xFFFFFFFF);
                    v.setBackground(bg);
                } else {
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(ACCENT);
                    bg.setCornerRadius(6);
                    v.setBackground(bg);
                }
            }
        });

        return btn;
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
        updateText.setText("Checking...");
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
                                updateText.setText("Up to date!");
                                updateText.setTextColor(GREEN);
                            } else if (downloadUrl != null) {
                                updateText.setText("Update available: " + tagName);
                                updateText.setTextColor(HIGHLIGHT);
                                updateBtn.setText("Download & Install");
                                updateBtn.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        downloadAndInstall(downloadUrl, tagName);
                                    }
                                });
                            } else {
                                updateText.setText("Update " + tagName + " found but no APK.");
                                updateText.setTextColor(RED);
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            updateBtn.setEnabled(true);
                            updateText.setText("Update check failed");
                            updateText.setTextColor(TEXT_DIM);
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

            File oldFile = new File(dir, fileName);
            if (oldFile.exists()) oldFile.delete();

            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(apkUrl));
            request.setTitle("Msg+ Voicenotes " + tagName);
            request.setDescription("Downloading update...");
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);

            downloadId = dm.enqueue(request);
            updateText.setText("Downloading " + tagName + "...");
            updateText.setTextColor(TEXT_PRIMARY);
            updateBtn.setEnabled(false);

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
            setButtonBtn.setText("Set Button");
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
        updateMethodInfo();
        updateQualityInfo();
    }

    private void updateQualityInfo() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String current = prefs.getString(KEY_AUDIO_QUALITY, "low");
        int idx = 0;
        for (int i = 0; i < QUALITY_KEYS.length; i++) {
            if (QUALITY_KEYS[i].equals(current)) { idx = i; break; }
        }
        qualityInfoText.setText(QUALITY_SHORT[idx] + ": " + QUALITY_LABELS[idx]);
    }

    private void updateMethodInfo() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String current = prefs.getString(KEY_ATTACH_METHOD, "auto");
        int idx = 0;
        for (int i = 0; i < ATTACH_METHODS.length; i++) {
            if (ATTACH_METHODS[i].equals(current)) { idx = i; break; }
        }
        methodInfoText.setText(ATTACH_SHORT[idx] + ": " + ATTACH_LABELS[idx]);
    }

    private void updateButtonInfo() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int keycode = prefs.getInt(KEY_KEYCODE, DEFAULT_KEYCODE);
        int scancode = prefs.getInt(KEY_SCANCODE, DEFAULT_SCANCODE);
        String name = KeyEvent.keyCodeToString(keycode);
        // Make it more readable
        if (name.startsWith("KEYCODE_")) name = name.substring(8);
        name = name.replace('_', ' ');
        buttonInfoText.setText(name + " (key " + keycode + ")");
        buttonInfoText.setTextColor(TEXT_PRIMARY);
    }

    private void updateStatus() {
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        boolean sms = checkSelfPermission(Manifest.permission.READ_SMS)
                == PackageManager.PERMISSION_GRANTED;
        boolean contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED;
        boolean storage = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
        boolean accessible = isAccessibilityEnabled();

        boolean allGood = mic && sms && contacts && storage && accessible;

        StringBuilder sb = new StringBuilder();
        sb.append(mic ? "Mic OK" : "Mic NEEDED");
        sb.append("  |  ").append(sms ? "SMS OK" : "SMS NEEDED");
        sb.append("  |  ").append(contacts ? "Contacts OK" : "Contacts NEEDED");
        sb.append("\nStorage: ").append(storage ? "OK" : "NEEDED");
        sb.append("  |  Accessibility: ").append(accessible ? "OK" : "NEEDED");

        if (allGood) {
            sb.append("\n\nReady! Hold trigger button in a Message+ chat to record.");
            statusText.setTextColor(GREEN);
        } else {
            sb.append("\n\nSetup needed - grant permissions below.");
            statusText.setTextColor(RED);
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
