package com.mo.glasstv;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;

/** Invisible activity that asks the TV once for screen-capture approval, then closes. */
public class CaptureActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        try { startActivityForResult(m.createScreenCaptureIntent(), 1); }
        catch (Exception e) { ScreenCast.onDenied(); finish(); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (res == RESULT_OK && data != null) ScreenCast.onGranted(getApplicationContext(), res, data);
        else ScreenCast.onDenied();
        finish();
        overridePendingTransition(0, 0);
    }
}
