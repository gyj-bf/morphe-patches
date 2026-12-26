package nl.johninnl.soundcloud;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

final class GeoRelayDialog {

    private GeoRelayDialog() {
    }

    static void show(final Activity activity, final Runnable onDismiss) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            if (onDismiss != null) onDismiss.run();
            return;
        }
        final float density = activity.getResources().getDisplayMetrics().density;
        int padH = Math.round(20 * density);
        int padV = Math.round(8 * density);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(padH, padV, padH, 0);

        TextView info = new TextView(activity);
        info.setText("Routes only geo-blocked SoundCloud API/media requests through your Cloudflare Worker relay. Normal traffic stays direct. Deploy cloudflare-worker/geo-relay and paste its URL below.");
        info.setTextSize(13);
        root.addView(info, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText urlInput = new EditText(activity);
        urlInput.setSingleLine(true);
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setHint("https://soundcloud-geo-relay.<subdomain>.workers.dev");
        urlInput.setText(GeoRelay.getRelayUrl(activity));
        root.addView(urlInput, marginParams(padV));

        final EditText tokenInput = new EditText(activity);
        tokenInput.setSingleLine(true);
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT);
        tokenInput.setHint("Relay token (optional)");
        tokenInput.setText(GeoRelay.getToken(activity));
        root.addView(tokenInput, marginParams(padV));

        final Switch enableSwitch = new Switch(activity);
        enableSwitch.setText("Enable regional relay");
        enableSwitch.setChecked(GeoRelay.isEnabled(activity));
        enableSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked && !GeoRelayPolicy.isValidRelayBase(urlInput.getText().toString())) {
                Toast.makeText(activity, "Enter a valid https relay URL first", Toast.LENGTH_SHORT).show();
                buttonView.setChecked(false);
                return;
            }
            GeoRelay.setEnabled(activity, isChecked);
        });
        root.addView(enableSwitch, marginParams(padV * 2));

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(root);

        final AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Regional availability relay")
                .setView(scroll)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null)
                .setOnDismissListener(d -> {
                    if (onDismiss != null) onDismiss.run();
                })
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String rawUrl = urlInput.getText().toString().trim();
            String token = tokenInput.getText().toString().trim();
            if (!rawUrl.isEmpty() && !GeoRelayPolicy.isValidRelayBase(rawUrl)) {
                Toast.makeText(activity, "Relay URL must be https://host with no path or query", Toast.LENGTH_SHORT).show();
                return;
            }
            String normalized = rawUrl.isEmpty() ? "" : GeoRelayPolicy.normalizeRelayBase(rawUrl);
            GeoRelay.saveConfig(activity, normalized, token);
            if (normalized.isEmpty()) {
                GeoRelay.setEnabled(activity, false);
                enableSwitch.setChecked(false);
            }
            Toast.makeText(activity, "Relay configuration saved", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });
    }

    private static LinearLayout.LayoutParams marginParams(int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = topMargin;
        return params;
    }
}
