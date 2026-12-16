package com.nubia.nx733j.parts;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.preference.ListPreference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Material 3 Settings activity for configuring the Nubia side slider and camera button. */
public class PartsActivity extends CollapsingToolbarBaseActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                            new NubiaButtonFragment())
                    .commit();
        }
    }

    public static class NubiaButtonFragment extends PreferenceFragmentCompat {
        private static final String[] ACTION_KEYS = {
            Actions.KEY_SLIDE_ON,
            Actions.KEY_SLIDE_OFF,
            Actions.KEY_CAM_HALF,
            Actions.KEY_CAM_FULL,
            Actions.KEY_CAM_DOUBLE
        };

        private static final class AppRow {
            final String label;
            final String component;
            final Drawable icon;

            AppRow(String label, String component, Drawable icon) {
                this.label = label;
                this.component = component;
                this.icon = icon;
            }
        }

        private String[] mActionIds;
        private String[] mActionLabels;
        private List<AppRow> mApps;

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.nubia_button_settings, rootKey);
            mActionIds = getResources().getStringArray(R.array.action_ids);
            mActionLabels = getResources().getStringArray(R.array.action_labels);

            for (String key : ACTION_KEYS) {
                bindActionPref(key);
            }
            bindDelayPref();
            bindSwitchPref(Actions.KEY_CAM_PASSTHROUGH, true);
            bindSwitchPref(Actions.KEY_CAM_SCREEN_OFF, true);
            bindSwitchPref(Actions.KEY_BTN_HAPTIC, true);
            bindGlobalListPref(SpeakerAudioEnhancer.KEY_SPEAKER_EQ,
                    String.valueOf(SpeakerAudioEnhancer.PROFILE_BALANCED));
            bindGlobalListPref("nubia_vibrator_gain", "212");
        }

        private void bindGlobalListPref(String key, String defaultVal) {
            ListPreference pref = findPreference(key);
            if (pref == null) return;
            int cur = Settings.Global.getInt(requireContext().getContentResolver(),
                    key, Integer.parseInt(defaultVal));
            String valStr = String.valueOf(cur);
            if (pref.findIndexOfValue(valStr) < 0) valStr = defaultVal;
            pref.setValue(valStr);
            // SimpleSummaryProvider avoids String.format() crashing on '%' in entries (e.g. "166%").
            pref.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
            pref.setOnPreferenceChangeListener((p, newVal) -> {
                String v = String.valueOf(newVal);
                Settings.Global.putInt(requireContext().getContentResolver(),
                        key, Integer.parseInt(v));
                return true;
            });
        }

        private void bindActionPref(String key) {
            ListPreference pref = findPreference(key);
            if (pref == null) return;
            updateActionPref(pref, Actions.get(requireContext(), key, Actions.NONE));
            pref.setOnPreferenceChangeListener((p, newVal) -> {
                String v = String.valueOf(newVal);
                if (Actions.APP_PREFIX.equals(v)) {
                    showAppPicker(pref, key);
                    return false;
                }
                Settings.System.putString(requireContext().getContentResolver(), key, v);
                updateActionPref(pref, v);
                return true;
            });
        }

        private void bindDelayPref() {
            ListPreference pref = findPreference(Actions.KEY_CAM_HALF_DELAY);
            if (pref == null) return;
            String cur = String.valueOf(Actions.getInt(
                    requireContext(), Actions.KEY_CAM_HALF_DELAY, 350));
            pref.setValue(cur);
            pref.setSummary(pref.getEntry());
            pref.setOnPreferenceChangeListener((p, newVal) -> {
                String v = String.valueOf(newVal);
                Settings.System.putInt(requireContext().getContentResolver(),
                        Actions.KEY_CAM_HALF_DELAY, Integer.parseInt(v));
                int idx = pref.findIndexOfValue(v);
                if (idx >= 0) pref.setSummary(pref.getEntries()[idx]);
                return true;
            });
        }

        private void bindSwitchPref(String key, boolean def) {
            SwitchPreferenceCompat pref = findPreference(key);
            if (pref == null) return;
            ContentResolver cr = requireContext().getContentResolver();
            pref.setChecked(Actions.getBool(requireContext(), key, def));
            pref.setOnPreferenceChangeListener((p, newVal) -> {
                Settings.System.putInt(cr, key, Boolean.TRUE.equals(newVal) ? 1 : 0);
                return true;
            });
        }

        private void updateActionPref(ListPreference pref, String value) {
            if (value != null && value.startsWith(Actions.APP_PREFIX)) {
                pref.setValue(Actions.APP_PREFIX);
                String comp = value.substring(Actions.APP_PREFIX.length());
                pref.setSummary(getString(R.string.launch_app_prefix, resolveAppLabel(comp)));
                return;
            }
            String v = (value == null) ? Actions.NONE : value;
            pref.setValue(v);
            for (int i = 0; i < mActionIds.length && i < mActionLabels.length; i++) {
                if (mActionIds[i].equals(v)) {
                    pref.setSummary(mActionLabels[i]);
                    return;
                }
            }
            pref.setSummary(mActionLabels[0]);
        }

        private String resolveAppLabel(String component) {
            PackageManager pm = requireContext().getPackageManager();
            ComponentName cn = ComponentName.unflattenFromString(component);
            if (cn != null) {
                try {
                    return String.valueOf(pm.getActivityInfo(cn, 0).loadLabel(pm));
                } catch (PackageManager.NameNotFoundException ignored) {
                }
            }
            return component;
        }

        private List<AppRow> getApps() {
            if (mApps != null) return mApps;
            PackageManager pm = requireContext().getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = pm.queryIntentActivities(main, 0);
            List<AppRow> rows = new ArrayList<>(resolved.size());
            for (ResolveInfo ri : resolved) {
                ComponentName cn = new ComponentName(
                        ri.activityInfo.packageName, ri.activityInfo.name);
                rows.add(new AppRow(String.valueOf(ri.loadLabel(pm)),
                        cn.flattenToString(), ri.loadIcon(pm)));
            }
            Collections.sort(rows, (a, b) -> a.label.compareToIgnoreCase(b.label));
            mApps = rows;
            return mApps;
        }

        private void showAppPicker(ListPreference pref, String key) {
            final List<AppRow> rows = getApps();
            final Context ctx = requireContext();
            final int iconSize = (int) (32 * getResources().getDisplayMetrics().density);
            ArrayAdapter<AppRow> adapter = new ArrayAdapter<>(ctx,
                    android.R.layout.select_dialog_item, android.R.id.text1, rows) {
                @NonNull
                @Override
                public View getView(int pos, View convertView, @NonNull ViewGroup parent) {
                    TextView tv = (TextView) super.getView(pos, convertView, parent);
                    AppRow r = rows.get(pos);
                    tv.setText(r.label);
                    Drawable d = r.icon;
                    if (d != null) {
                        d.setBounds(0, 0, iconSize, iconSize);
                        tv.setCompoundDrawablesRelative(d, null, null, null);
                        tv.setCompoundDrawablePadding(iconSize / 2);
                    }
                    return tv;
                }
            };
            new AlertDialog.Builder(ctx)
                    .setTitle(R.string.pick_app_title)
                    .setAdapter(adapter, (d, which) -> {
                        String val = Actions.APP_PREFIX + rows.get(which).component;
                        Settings.System.putString(ctx.getContentResolver(), key, val);
                        updateActionPref(pref, val);
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }
    }
}
