package com.voicenote.ptt;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.StrictMode;
import android.os.SystemClock;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import android.content.SharedPreferences;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class PTTAccessibilityService extends AccessibilityService {

    private static final String TAG = "PTTVoiceNote";
    private static final String MSG_PLUS_PKG = "com.verizon.messaging.vzmsgs";
    private static final String COMPOSE_ACTIVITY = "com.verizon.mms.ui.ComposeMessageActivity";

    private int triggerKeycode = 287;
    private int triggerScancode = 231;

    // Minimum recording duration in ms to avoid accidental taps
    private static final long MIN_RECORD_MS = 500;

    private boolean isInComposeScreen = false;
    private boolean isRecording = false;
    private long recordStartTime = 0;
    private MediaRecorder recorder = null;
    private String currentRecordingPath = null;
    private Handler handler = new Handler();
    private String pendingGroupAttachment = null;

    @Override
    public void onServiceConnected() {
        Log.i(TAG, "Accessibility service connected");
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            setServiceInfo(info);
        }
        StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().build());
        loadTriggerKey();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence className = event.getClassName();
            CharSequence pkg = event.getPackageName();
            String pkgStr = pkg != null ? pkg.toString() : "";
            if (MSG_PLUS_PKG.equals(pkgStr)) {
                isInComposeScreen = COMPOSE_ACTIVITY.equals(
                        className != null ? className.toString() : "");
                Log.d(TAG, "Window changed: compose=" + isInComposeScreen);
            } else if (pendingGroupAttachment == null) {
                isInComposeScreen = false;
            }
        }

        if (pendingGroupAttachment != null) {
            handlePendingAttachment();
        }
    }

    private void handlePendingAttachment() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;

        // Look for menu items to auto-click through
        AccessibilityNodeInfo target = findNodeByText(root, "Add Attachments");
        if (target != null) {
            Log.d(TAG, "Auto-clicking: Add Attachments");
            clickNode(target);
            root.recycle();
            return;
        }

        target = findNodeByText(root, "Audio");
        if (target != null) {
            // Make sure this is in a menu, not in message content
            AccessibilityNodeInfo parent = target.getParent();
            if (parent != null) {
                String parentClass = parent.getClassName() != null ? parent.getClassName().toString() : "";
                if (parentClass.contains("RelativeLayout") || parentClass.contains("LinearLayout")) {
                    Log.d(TAG, "Auto-clicking: Audio");
                    clickNode(target);
                    parent.recycle();
                    root.recycle();
                    return;
                }
                parent.recycle();
            }
            target.recycle();
        }

        // Look for our picker app in the "Open with" dialog
        java.util.List<AccessibilityNodeInfo> allNodes =
                root.findAccessibilityNodeInfosByText("Voicenotes");
        if (allNodes != null) {
            for (AccessibilityNodeInfo node : allNodes) {
                CharSequence nodeText = node.getText();
                if (nodeText != null && nodeText.toString().contains("Voicenotes")) {
                    Log.d(TAG, "Auto-clicking: our audio picker (" + nodeText + ")");
                    clickNode(node);
                    pendingGroupAttachment = null;
                    root.recycle();
                    return;
                }
                node.recycle();
            }
        }

        root.recycle();
    }

    private AccessibilityNodeInfo findNodeByText(AccessibilityNodeInfo root, String text) {
        if (root == null) return null;
        java.util.List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(text);
        if (nodes != null) {
            for (AccessibilityNodeInfo node : nodes) {
                CharSequence nodeText = node.getText();
                if (nodeText != null && nodeText.toString().equals(text)) {
                    return node;
                }
                node.recycle();
            }
        }
        return null;
    }

    private void clickNode(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo clickable = node;
        while (clickable != null && !clickable.isClickable()) {
            AccessibilityNodeInfo parent = clickable.getParent();
            if (clickable != node) clickable.recycle();
            clickable = parent;
        }
        if (clickable != null) {
            clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            if (clickable != node) clickable.recycle();
        }
        node.recycle();
    }

    private void triggerOptionsMenu() {
        // Search the Message+ UI for clickable nodes that open the attachment flow
        // then fall back to screen tap, then to toast prompt
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (tryClickAttachButton()) return;
                if (tryScreenTap()) return;
                // Last resort: ask user to press Options
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(PTTAccessibilityService.this,
                                "Press Options to attach voice note",
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        }, 300);
    }

    private boolean tryClickAttachButton() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;

        // Log the full tree for debugging
        dumpNodeTree(root, 0);

        // Look for clickable nodes that could trigger the attachment/options flow
        String[] keywords = {"attach", "add", "option", "menu", "more", "clip"};
        AccessibilityNodeInfo found = findClickableByKeyword(root, keywords);
        if (found != null) {
            Log.d(TAG, "Found attachment button — clicking it");
            found.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            found.recycle();
            root.recycle();
            return true;
        }

        // Look for ImageButton/ImageView nodes that might be icon-only buttons
        // (e.g. a "+" or paperclip with no text, only contentDescription)
        AccessibilityNodeInfo iconBtn = findIconButton(root);
        if (iconBtn != null) {
            Log.d(TAG, "Found icon button — clicking it");
            iconBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            iconBtn.recycle();
            root.recycle();
            return true;
        }

        root.recycle();
        return false;
    }

    private AccessibilityNodeInfo findClickableByKeyword(AccessibilityNodeInfo node, String[] keywords) {
        if (node == null) return null;

        // Check this node's text and contentDescription
        String text = node.getText() != null ? node.getText().toString().toLowerCase() : "";
        String desc = node.getContentDescription() != null ? node.getContentDescription().toString().toLowerCase() : "";

        for (String keyword : keywords) {
            if (text.contains(keyword) || desc.contains(keyword)) {
                if (node.isClickable()) {
                    Log.d(TAG, "Keyword match (clickable): text='" + text + "' desc='" + desc + "'");
                    return node;
                }
                // Try parent
                AccessibilityNodeInfo parent = node.getParent();
                if (parent != null && parent.isClickable()) {
                    Log.d(TAG, "Keyword match (parent clickable): text='" + text + "' desc='" + desc + "'");
                    return parent;
                }
                if (parent != null) parent.recycle();
            }
        }

        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                AccessibilityNodeInfo result = findClickableByKeyword(child, keywords);
                if (result != null) return result;
                child.recycle();
            }
        }
        return null;
    }

    private AccessibilityNodeInfo findIconButton(AccessibilityNodeInfo node) {
        if (node == null) return null;
        String cls = node.getClassName() != null ? node.getClassName().toString() : "";
        if ((cls.contains("ImageButton") || cls.contains("ImageView")) && node.isClickable()) {
            String desc = node.getContentDescription() != null ? node.getContentDescription().toString() : "";
            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            // Look for buttons in the compose bar area (bottom half, small size)
            if (bounds.top > 160 && bounds.width() < 80 && bounds.height() < 80) {
                Log.d(TAG, "Icon button candidate: class=" + cls + " desc='" + desc +
                        "' bounds=" + bounds);
                return node;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                AccessibilityNodeInfo result = findIconButton(child);
                if (result != null) return result;
                child.recycle();
            }
        }
        return null;
    }

    private boolean tryScreenTap() {
        // Hide keyboard and try tapping bottom-right
        try {
            getSoftKeyboardController().setShowMode(SHOW_MODE_HIDDEN);
        } catch (Exception e) {}

        Path tapPath = new Path();
        tapPath.moveTo(200, 305);
        GestureDescription.Builder builder = new GestureDescription.Builder();
        builder.addStroke(new GestureDescription.StrokeDescription(tapPath, 0, 50));
        final boolean[] succeeded = {false};
        boolean dispatched = dispatchGesture(builder.build(),
                new GestureResultCallback() {
                    @Override
                    public void onCompleted(GestureDescription gestureDescription) {
                        Log.d(TAG, "Screen tap completed");
                        succeeded[0] = true;
                        restoreKeyboard();
                    }
                    @Override
                    public void onCancelled(GestureDescription gestureDescription) {
                        Log.w(TAG, "Screen tap cancelled");
                        restoreKeyboard();
                    }
                }, handler);
        Log.d(TAG, "Screen tap dispatched: " + dispatched);
        return dispatched;
    }

    private void restoreKeyboard() {
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    getSoftKeyboardController().setShowMode(SHOW_MODE_AUTO);
                } catch (Exception e) {}
            }
        }, 2000);
    }

    private void dumpNodeTree(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 10) return;
        String indent = new String(new char[depth]).replace('\0', ' ');
        String cls = node.getClassName() != null ? node.getClassName().toString() : "null";
        String text = node.getText() != null ? node.getText().toString() : "";
        String desc = node.getContentDescription() != null ? node.getContentDescription().toString() : "";
        String viewId = node.getViewIdResourceName() != null ? node.getViewIdResourceName() : "";
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        Log.d(TAG, indent + cls + " click=" + node.isClickable() +
                " text='" + text + "' desc='" + desc + "' id='" + viewId +
                "' bounds=" + bounds);
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                dumpNodeTree(child, depth + 1);
                child.recycle();
            }
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        int keyCode = event.getKeyCode();

        // Reload trigger key in case user changed it
        loadTriggerKey();

        if (keyCode != triggerKeycode && event.getScanCode() != triggerScancode) {
            // Let the right soft key (Options) pass through — when pendingGroupAttachment
            // is set, the menu opens and handlePendingAttachment() auto-clicks through
            return false;
        }

        if (!isInComposeScreen) {
            return false; // Not in a Message+ chat, let it pass
        }

        // If there's a pending group attachment, next PTT press clears it and starts fresh
        if (pendingGroupAttachment != null && event.getAction() == KeyEvent.ACTION_DOWN && !isRecording) {
            Log.d(TAG, "PTT pressed while pending — clearing pending attachment, starting new recording");
            pendingGroupAttachment = null;
        }

        if (event.getAction() == KeyEvent.ACTION_DOWN && !isRecording) {
            startRecording();
            return true; // Consume the event
        } else if (event.getAction() == KeyEvent.ACTION_UP && isRecording) {
            stopRecordingAndAttach();
            return true; // Consume the event
        }

        return true; // Consume repeat events while recording
    }

    private void loadTriggerKey() {
        SharedPreferences prefs = getSharedPreferences("ptt_prefs", MODE_PRIVATE);
        triggerKeycode = prefs.getInt("trigger_keycode", 287);
        triggerScancode = prefs.getInt("trigger_scancode", 231);
    }

    private void startRecording() {
        // Prepare output file
        File dir = new File(Environment.getExternalStorageDirectory(), "VoiceNotes");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        currentRecordingPath = new File(dir, "VN_" + timestamp + ".amr").getAbsolutePath();

        try {
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.AMR_NB);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB);
            recorder.setOutputFile(currentRecordingPath);
            recorder.prepare();
            recorder.start();

            isRecording = true;
            recordStartTime = SystemClock.elapsedRealtime();

            // Brief vibration/toast to confirm recording started
            handler.post(new Runnable() {
                @Override
                public void run() {
                    Toast.makeText(PTTAccessibilityService.this,
                            "🎙 Recording...", Toast.LENGTH_SHORT).show();
                }
            });

            Log.i(TAG, "Recording started: " + currentRecordingPath);
        } catch (IOException e) {
            Log.e(TAG, "Failed to start recording", e);
            cleanupRecorder();
        }
    }

    private void stopRecordingAndAttach() {
        if (!isRecording || recorder == null) return;

        long duration = SystemClock.elapsedRealtime() - recordStartTime;
        isRecording = false;

        try {
            recorder.stop();
        } catch (RuntimeException e) {
            Log.e(TAG, "Error stopping recorder", e);
        }
        cleanupRecorder();

        // If too short, discard
        if (duration < MIN_RECORD_MS) {
            Log.i(TAG, "Recording too short (" + duration + "ms), discarding");
            File f = new File(currentRecordingPath);
            f.delete();
            handler.post(new Runnable() {
                @Override
                public void run() {
                    Toast.makeText(PTTAccessibilityService.this,
                            "Too short, discarded", Toast.LENGTH_SHORT).show();
                }
            });
            return;
        }

        Log.i(TAG, "Recording stopped (" + duration + "ms), attaching...");

        SharedPreferences prefs = getSharedPreferences("ptt_prefs", MODE_PRIVATE);
        String method = prefs.getString("attach_method", "auto");
        Log.d(TAG, "Attach method: " + method);

        String screenText = readScreenName();
        boolean isGroup = screenText != null &&
                (screenText.contains(" + ") || screenText.contains(", "));

        // "menu" mode: always use Options menu automation
        if ("menu".equals(method)) {
            Log.d(TAG, "Menu mode — using menu attach for all chats");
            pendingGroupAttachment = currentRecordingPath;
            prefs.edit().putString("pending_attachment", currentRecordingPath).apply();
            triggerOptionsMenu();
            return;
        }

        // "quick" mode: skip panel reading, just use name → phone lookup
        if ("quick".equals(method)) {
            String address = null;
            if (isGroup && screenText != null) {
                String firstPart = screenText.contains(" + ") ?
                        screenText.split(" \\+ ")[0].trim() :
                        screenText.split(",")[0].trim();
                String number = firstPart.replaceAll("[^0-9+]", "");
                if (number.length() >= 7) {
                    address = findGroupAddresses(number);
                } else {
                    String looked = lookupPhoneNumber(firstPart);
                    address = looked != null ? findGroupAddresses(looked) : null;
                }
            } else if (screenText != null) {
                String cleaned = screenText.replaceAll("[^0-9+]", "");
                if (cleaned.length() >= 7) {
                    address = cleaned;
                } else {
                    address = lookupPhoneNumber(screenText);
                }
            }
            attachToMessagePlus(address, -1);
            return;
        }

        // "auto" mode (default): smart detection with panel reading

        // Figure out expected member count from screen text
        int expectedMembers = 0;
        if (isGroup && screenText != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\+\\s*(\\d+)").matcher(screenText);
            if (m.find()) {
                String beforePlus = screenText.split("\\+")[0];
                int visibleNames = beforePlus.split(",").length;
                expectedMembers = visibleNames + Integer.parseInt(m.group(1));
            } else {
                expectedMembers = screenText.split(",").length;
            }
        }

        String address;
        if (isGroup) {
            address = readAllNumbersFromPanel();

            int foundCount = 0;
            if (address != null) {
                foundCount = address.split(";").length;
            }

            if (address != null && expectedMembers > 0 && foundCount < expectedMembers) {
                Log.w(TAG, "Group has " + expectedMembers + " members but only found " + foundCount + " — using menu attach");
                pendingGroupAttachment = currentRecordingPath;
                prefs.edit().putString("pending_attachment", currentRecordingPath).apply();
                triggerOptionsMenu();
                return;
            }

            if (address == null) {
                String firstNumber = readFirstNumberFromPanel();
                if (firstNumber != null) {
                    address = findGroupAddresses(firstNumber);
                }
            }
            if (address == null && screenText != null) {
                String firstPart = screenText.contains(" + ") ?
                        screenText.split(" \\+ ")[0].trim() :
                        screenText.split(",")[0].trim();
                String number = firstPart.replaceAll("[^0-9+]", "");
                if (number.length() >= 7) {
                    address = findGroupAddresses(number);
                } else {
                    String looked = lookupPhoneNumber(firstPart);
                    address = looked != null ? findGroupAddresses(looked) : null;
                }
            }
        } else {
            address = readFirstNumberFromPanel();
            if (address == null && screenText != null) {
                String cleaned = screenText.replaceAll("[^0-9+]", "");
                if (cleaned.length() >= 7) {
                    address = cleaned;
                } else {
                    address = lookupPhoneNumber(screenText);
                }
            }
        }

        attachToMessagePlus(address, -1);
    }

    private long getMostRecentThreadId() {
        long threadId = -1;
        try {
            ContentResolver cr = getContentResolver();
            // Query the system SMS/MMS provider for the most recently active conversation
            Uri uri = Uri.parse("content://mms-sms/conversations?simple=true");
            Cursor cursor = cr.query(uri, new String[]{"_id"},
                    null, null, "date DESC");
            if (cursor != null) {
                if (cursor.moveToFirst()) {
                    threadId = cursor.getLong(0);
                }
                cursor.close();
            }
            Log.d(TAG, "Most recent thread_id: " + threadId);
        } catch (Exception e) {
            Log.e(TAG, "Error querying thread_id", e);
        }
        return threadId;
    }

    private String readScreenName() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return null;
            AccessibilityNodeInfo nameNode = findNodeById(root, "com.verizon.messaging.vzmsgs:id/txtName");
            String result = null;
            if (nameNode != null) {
                CharSequence text = nameNode.getText();
                nameNode.recycle();
                if (text != null) {
                    result = text.toString().trim();
                    Log.d(TAG, "txtName on screen: " + result);
                }
            }
            root.recycle();
            return result;
        } catch (Exception e) {
            Log.e(TAG, "Error reading screen name", e);
        }
        return null;
    }

    private String readAllNumbersFromPanel() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return null;
            AccessibilityNodeInfo nameNode = findNodeById(root, "com.verizon.messaging.vzmsgs:id/txtName");
            if (nameNode == null) { root.recycle(); return null; }

            AccessibilityNodeInfo parent = nameNode.getParent();
            nameNode.recycle();
            if (parent != null) {
                parent.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                parent.recycle();
            }
            root.recycle();

            try { Thread.sleep(700); } catch (InterruptedException e) {}

            java.util.LinkedHashSet<String> allNumbers = new java.util.LinkedHashSet<>();

            for (int attempt = 0; attempt < 15; attempt++) {
                root = getRootInActiveWindow();
                if (root == null) break;

                java.util.List<AccessibilityNodeInfo> phoneNodes =
                        root.findAccessibilityNodeInfosByViewId("com.verizon.messaging.vzmsgs:id/phoneNumber");

                int beforeCount = allNumbers.size();
                if (phoneNodes != null) {
                    for (AccessibilityNodeInfo phoneNode : phoneNodes) {
                        CharSequence text = phoneNode.getText();
                        phoneNode.recycle();
                        if (text != null) {
                            String raw = text.toString();
                            int colonIdx = raw.indexOf(':');
                            if (colonIdx >= 0) raw = raw.substring(colonIdx + 1);
                            String num = raw.replaceAll("[^0-9+]", "");
                            if (num.length() >= 7) allNumbers.add(num);
                        }
                    }
                }
                root.recycle();

                if (attempt > 0 && allNumbers.size() == beforeCount) break;

                // Swipe up to scroll down using dispatchGesture (API 24+)
                Path swipePath = new Path();
                swipePath.moveTo(120, 220);
                swipePath.lineTo(120, 80);
                GestureDescription.Builder builder = new GestureDescription.Builder();
                builder.addStroke(new GestureDescription.StrokeDescription(swipePath, 0, 300));
                dispatchGesture(builder.build(), null, null);

                try { Thread.sleep(500); } catch (InterruptedException e) {}
            }

            performGlobalAction(GLOBAL_ACTION_BACK);
            try { Thread.sleep(300); } catch (InterruptedException e) {}

            if (allNumbers.isEmpty()) return null;

            StringBuilder sb = new StringBuilder();
            for (String num : allNumbers) {
                if (sb.length() > 0) sb.append(";");
                sb.append(num);
            }
            String result = sb.toString();
            Log.d(TAG, "All numbers from panel (" + allNumbers.size() + " members): " + result);
            return result;
        } catch (Exception e) {
            Log.e(TAG, "Error reading all numbers from panel", e);
            performGlobalAction(GLOBAL_ACTION_BACK);
            try { Thread.sleep(300); } catch (InterruptedException e2) {}
            return null;
        }
    }

    private String getAddressFromScreen(String screenText) {
        if (screenText == null) return null;
        String cleaned = screenText.replaceAll("[^0-9+]", "");
        if (cleaned.length() >= 7) return cleaned;
        return lookupPhoneNumber(screenText);
    }

    private String readFirstNumberFromPanel() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return null;
            AccessibilityNodeInfo nameNode = findNodeById(root, "com.verizon.messaging.vzmsgs:id/txtName");
            if (nameNode == null) { root.recycle(); return null; }

            AccessibilityNodeInfo parent = nameNode.getParent();
            nameNode.recycle();
            if (parent != null) {
                parent.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                parent.recycle();
            }
            root.recycle();

            try { Thread.sleep(500); } catch (InterruptedException e) {}

            root = getRootInActiveWindow();
            if (root == null) return null;
            java.util.List<AccessibilityNodeInfo> phoneNodes =
                    root.findAccessibilityNodeInfosByViewId("com.verizon.messaging.vzmsgs:id/phoneNumber");

            String firstNumber = null;
            if (phoneNodes != null) {
                for (AccessibilityNodeInfo phoneNode : phoneNodes) {
                    CharSequence text = phoneNode.getText();
                    phoneNode.recycle();
                    if (text != null && firstNumber == null) {
                        String raw = text.toString();
                        int colonIdx = raw.indexOf(':');
                        if (colonIdx >= 0) raw = raw.substring(colonIdx + 1);
                        String num = raw.replaceAll("[^0-9+]", "");
                        if (num.length() >= 7) firstNumber = num;
                    }
                }
            }
            root.recycle();

            performGlobalAction(GLOBAL_ACTION_BACK);
            try { Thread.sleep(300); } catch (InterruptedException e) {}

            Log.d(TAG, "First number from recipient panel: " + firstNumber);
            return firstNumber;
        } catch (Exception e) {
            Log.e(TAG, "Error reading recipient panel", e);
            performGlobalAction(GLOBAL_ACTION_BACK);
        }
        return null;
    }

    private String findGroupAddresses(String address) {
        try {
            ContentResolver cr = getContentResolver();
            String cleanTarget = address.replaceAll("[^0-9]", "");

            Uri uri = Uri.parse("content://mms-sms/conversations?simple=true");
            Cursor cursor = cr.query(uri, new String[]{"_id", "recipient_ids"},
                    null, null, "date DESC");
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    long tid = cursor.getLong(0);
                    String recipientIds = cursor.getString(1);
                    if (recipientIds == null) continue;

                    String[] ids = recipientIds.trim().split("\\s+");
                    if (ids.length < 2) continue;

                    // Resolve all addresses and check if target is among them
                    java.util.List<String> addresses = new java.util.ArrayList<>();
                    boolean found = false;
                    for (String rid : ids) {
                        String addr = lookupCanonicalAddress(Long.parseLong(rid.trim()));
                        if (addr != null) {
                            addresses.add(addr);
                            String cleanAddr = addr.replaceAll("[^0-9]", "");
                            if (cleanAddr.endsWith(cleanTarget) || cleanTarget.endsWith(cleanAddr)) {
                                found = true;
                            }
                        }
                    }
                    if (found && addresses.size() >= 2) {
                        cursor.close();
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < addresses.size(); i++) {
                            if (i > 0) sb.append(";");
                            sb.append(addresses.get(i));
                        }
                        String result = sb.toString();
                        Log.d(TAG, "Group addresses for thread " + tid + ": " + result);
                        return result;
                    }
                }
                cursor.close();
            }
        } catch (Exception e) {
            Log.e(TAG, "Error finding group addresses", e);
        }
        return null;
    }

    private String lookupCanonicalAddress(long recipientId) {
        try {
            ContentResolver cr = getContentResolver();
            Cursor cursor = cr.query(
                    Uri.parse("content://mms-sms/canonical-address/" + recipientId),
                    null, null, null, null);
            if (cursor != null) {
                if (cursor.moveToFirst()) {
                    String addr = cursor.getString(0);
                    cursor.close();
                    return addr;
                }
                cursor.close();
            }
        } catch (Exception e) {
            Log.e(TAG, "Error looking up canonical address " + recipientId, e);
        }
        return null;
    }

    private String lookupPhoneNumber(String contactName) {
        try {
            ContentResolver cr = getContentResolver();
            Uri uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI;
            Cursor cursor = cr.query(uri,
                    new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER},
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " = ?",
                    new String[]{contactName}, null);
            if (cursor != null) {
                java.util.List<String> numbers = new java.util.ArrayList<>();
                while (cursor.moveToNext()) {
                    String num = cursor.getString(0);
                    if (num != null) numbers.add(num);
                }
                cursor.close();
                Log.d(TAG, "Contact " + contactName + " has " + numbers.size() + " numbers");

                if (numbers.size() == 1) return numbers.get(0);
                if (numbers.isEmpty()) return null;

                // Multiple numbers: pick the one with the most recent conversation
                String best = null;
                long bestDate = -1;
                for (String num : numbers) {
                    String clean = num.replaceAll("[^0-9+]", "");
                    long date = getMostRecentDateForAddress(clean);
                    Log.d(TAG, "  " + num + " -> last msg date " + date);
                    if (date > bestDate) {
                        bestDate = date;
                        best = num;
                    }
                }
                if (best != null) {
                    Log.d(TAG, "Best match for " + contactName + ": " + best);
                    return best;
                }
                return numbers.get(0);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error looking up contact", e);
        }
        return null;
    }

    private long getMostRecentDateForAddress(String address) {
        try {
            ContentResolver cr = getContentResolver();
            Cursor cursor = cr.query(Uri.parse("content://sms"),
                    new String[]{"date"},
                    "address LIKE ?", new String[]{"%" + address.replaceAll("[^0-9]", "")},
                    "date DESC LIMIT 1");
            if (cursor != null) {
                if (cursor.moveToFirst()) {
                    long date = cursor.getLong(0);
                    cursor.close();
                    return date;
                }
                cursor.close();
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying date for " + address, e);
        }
        return -1;
    }

    private AccessibilityNodeInfo findScrollableNode(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isScrollable()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                AccessibilityNodeInfo result = findScrollableNode(child);
                if (result != null) return result;
                child.recycle();
            }
        }
        return null;
    }

    private AccessibilityNodeInfo findNodeById(AccessibilityNodeInfo root, String viewId) {
        if (root == null) return null;
        java.util.List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(viewId);
        if (nodes != null && !nodes.isEmpty()) {
            return nodes.get(0);
        }
        return null;
    }

    private void attachToMessagePlus(String address, long threadId) {
        try {
            File audioFile = new File(currentRecordingPath);
            Uri audioUri = Uri.fromFile(audioFile);

            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("audio/amr");
            intent.putExtra(Intent.EXTRA_STREAM, audioUri);
            intent.setClassName(MSG_PLUS_PKG, COMPOSE_ACTIVITY);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);

            if (threadId > 0) {
                intent.putExtra("thread_id", threadId);
            } else if (address != null) {
                intent.putExtra("address", address);
            }

            startActivity(intent);

            handler.post(new Runnable() {
                @Override
                public void run() {
                    Toast.makeText(PTTAccessibilityService.this,
                            "Voice note attached", Toast.LENGTH_SHORT).show();
                }
            });

            Log.i(TAG, "Attachment intent sent (addr=" + address + ", thread=" + threadId + ")");
        } catch (Exception e) {
            Log.e(TAG, "Error sending attachment intent", e);
            handler.post(new Runnable() {
                @Override
                public void run() {
                    Toast.makeText(PTTAccessibilityService.this,
                            "Error attaching voice note", Toast.LENGTH_SHORT).show();
                }
            });
        }
    }

    private void cleanupRecorder() {
        if (recorder != null) {
            try {
                recorder.release();
            } catch (Exception e) {
                // ignore
            }
            recorder = null;
        }
    }

    @Override
    public void onInterrupt() {
        Log.w(TAG, "Accessibility service interrupted");
        if (isRecording) {
            cleanupRecorder();
            isRecording = false;
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (isRecording) {
            cleanupRecorder();
            isRecording = false;
        }
    }
}
