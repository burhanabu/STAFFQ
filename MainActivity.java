package com.officehelp.staff;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.TextView;
import android.app.Activity;

import java.util.Random;

public class MainActivity extends Activity {

    private static final int REQ_SCREEN_CAPTURE = 1001;
    public static final String PREFS = "office_helper_prefs";
    public static final String KEY_PAIRING_CODE = "pairing_code";

    private TextView textPairingCode;
    private TextView textStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        textPairingCode = findViewById(R.id.textPairingCode);
        textStatus = findViewById(R.id.textStatus);

        String code = getOrCreatePairingCode();
        textPairingCode.setText(code);

        findViewById(R.id.btnGrantAccessibility).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        findViewById(R.id.btnStart).setOnClickListener(v -> requestScreenCapture());

        findViewById(R.id.btnStop).setOnClickListener(v -> {
            stopService(new Intent(this, ScreenCaptureService.class));
            textStatus.setText("Status: Band hai");
        });
    }

    private String getOrCreatePairingCode() {
        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String code = prefs.getString(KEY_PAIRING_CODE, null);
        if (code == null) {
            code = String.format("%06d", new Random().nextInt(1000000));
            prefs.edit().putString(KEY_PAIRING_CODE, code).apply();
        }
        return code;
    }

    private void requestScreenCapture() {
        MediaProjectionManager mgr =
                (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mgr.createScreenCaptureIntent(), REQ_SCREEN_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SCREEN_CAPTURE && data != null) {
            String code = getOrCreatePairingCode();
            Intent svc = new Intent(this, ScreenCaptureService.class);
            svc.putExtra("resultCode", resultCode);
            svc.putExtra("data", data);
            svc.putExtra("pairingCode", code);
            startForegroundService(svc);
            textStatus.setText("Status: Chalu hai (" + code + ")");
        }
    }
}
