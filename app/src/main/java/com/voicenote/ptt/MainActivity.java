package com.voicenote.ptt;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

public class MainActivity extends Activity {

    private static final int PERM_REQUEST = 100;
    public static final String PREFS_NAME = "ptt_prefs";
    public static final String KEY_KEYCODE = "trigger_keycode";
    public static final String KEY_SCANCODE = "trigger_scancode";
    public static final int DEFAULT_KEYCODE = 287;
    public static final int DEFAULT_SCANCODE = 231;

    private TextView statusText;
    private TextView buttonInfoText;
    private Button setButtonBtn;
    private boolean waitingForKey = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        android.widget.LinearLayout layout = new android.widget.LinearLayout(this);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        layout.setPadding(32, 32, 32, 32);

        statusText = new TextView(this);
        statusText.setTextSize(16);
        layout.addView(statusText);

        // Spacer
        TextView spacer = new TextView(this);
        spacer.setText("\n");
        layout.addView(spacer);

        // Button config section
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

        // Spacer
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

        setContentView(layout);
        updateStatus();
        updateButtonInfo();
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
        sb.append("Message++ Voice Note\n\n");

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
