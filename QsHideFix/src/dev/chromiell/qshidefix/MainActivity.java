package dev.chromiell.qshidefix;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {

    private TextView statusView;
    private TextView currentView;
    private TextView lastView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("QS Hide Fix");
        title.setTextSize(24f);
        root.addView(title);

        TextView desc = new TextView(this);
        desc.setText("Keeps OxygenOS's hidden Quick Settings tile list from growing past the "
                + "64 KB settings limit.\n\n"
                + "Trims Settings.Secure.op_sysui_qs_tiles_hide back to one entry at boot, "
                + "on package updates, on unlock (if delivered) and every 12 hours.");
        desc.setPadding(0, pad / 2, 0, pad);
        root.addView(desc);

        statusView = new TextView(this);
        statusView.setTypeface(Typeface.MONOSPACE);
        root.addView(statusView);

        currentView = new TextView(this);
        currentView.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(currentView);

        lastView = new TextView(this);
        lastView.setPadding(0, 0, 0, pad);
        root.addView(lastView);

        Button cleanButton = new Button(this);
        cleanButton.setText("Clean now");
        cleanButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Cleanup.run(MainActivity.this);
                refresh();
            }
        });
        root.addView(cleanButton);

        Button appInfoButton = new Button(this);
        appInfoButton.setText("App info / battery settings");
        appInfoButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            }
        });
        root.addView(appInfoButton);

        TextView help = new TextView(this);
        help.setPadding(0, pad, 0, 0);
        help.setText("One-time setup:\n"
                + "  adb shell pm grant dev.chromiell.qshidefix "
                + "android.permission.WRITE_SECURE_SETTINGS\n\n"
                + "Keep \"Disable permission monitoring\" enabled while granting. "
                + "Open this app once after installing so Android allows its boot receiver. "
                + "For reliability, set Battery usage to Unrestricted for this app.");
        root.addView(help);

        setContentView(scroll);

        // Start periodic cleanup as soon as the app is opened once.
        CleanupReceiver.scheduleRepeat(this);
        CleanupReceiver.scheduleFollowup(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        boolean granted = checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
        String key = Cleanup.readCurrent(this);
        int len = key == null ? 0 : key.length();
        int entries = Cleanup.countEntries(key);

        statusView.setText("WRITE_SECURE_SETTINGS: "
                + (granted ? "granted" : "NOT granted") + "\n"
                + "Current value: "
                + (key == null ? "null" : (len + " chars, " + entries + " entries")) + "\n"
                + "Overflow threshold: 65535 chars");

        if (key == null) {
            currentView.setText("(key not set)");
        } else {
            String shown = key.length() > 240 ? key.substring(0, 240) + "..." : key;
            currentView.setText(shown);
        }

        SharedPreferences prefs = getSharedPreferences(Cleanup.PREFS, MODE_PRIVATE);
        String last = prefs.getString(Cleanup.PREF_LAST, "No cleanup run recorded yet.");
        lastView.setText("Last cleanup:\n" + last);
    }
}
