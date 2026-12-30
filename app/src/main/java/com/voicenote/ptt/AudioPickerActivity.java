package com.voicenote.ptt;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import java.io.File;

public class AudioPickerActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences prefs = getSharedPreferences("ptt_prefs", MODE_PRIVATE);
        String filePath = prefs.getString("pending_attachment", null);
        if (filePath != null && new File(filePath).exists()) {
            Uri contentUri = getContentUriForFile(filePath);
            if (contentUri != null) {
                Intent result = new Intent();
                result.setData(contentUri);
                result.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                setResult(RESULT_OK, result);
                prefs.edit().remove("pending_attachment").apply();
            } else {
                setResult(RESULT_CANCELED);
            }
        } else {
            setResult(RESULT_CANCELED);
        }
        finish();
    }

    private Uri getContentUriForFile(String filePath) {
        // Register in MediaStore to get a content:// URI that Message+ can read
        ContentValues values = new ContentValues();
        values.put(MediaStore.Audio.Media.DATA, filePath);
        values.put(MediaStore.Audio.Media.DISPLAY_NAME, new File(filePath).getName());
        values.put(MediaStore.Audio.Media.MIME_TYPE, "audio/amr");
        try {
            Uri existing = findExistingMediaUri(filePath);
            if (existing != null) return existing;
            return getContentResolver().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values);
        } catch (Exception e) {
            // Fallback to file:// URI
            return Uri.fromFile(new File(filePath));
        }
    }

    private Uri findExistingMediaUri(String filePath) {
        try {
            android.database.Cursor c = getContentResolver().query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Audio.Media._ID},
                    MediaStore.Audio.Media.DATA + "=?",
                    new String[]{filePath}, null);
            if (c != null) {
                if (c.moveToFirst()) {
                    long id = c.getLong(0);
                    c.close();
                    return Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, String.valueOf(id));
                }
                c.close();
            }
        } catch (Exception e) { /* ignore */ }
        return null;
    }
}
