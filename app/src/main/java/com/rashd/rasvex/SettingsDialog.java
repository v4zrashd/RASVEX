package com.rashd.rasvex;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Provider / API key / agent settings dialog with live connection test.
 */
public class SettingsDialog {

    public static void show(final Activity activity, final Prefs prefs, final Runnable onSaved) {
        final View view = LayoutInflater.from(activity).inflate(R.layout.dialog_settings, null);

        final EditText apiKeyInput = (EditText) view.findViewById(R.id.apiKeyInput);
        final EditText baseUrlInput = (EditText) view.findViewById(R.id.baseUrlInput);
        final EditText modelInput = (EditText) view.findViewById(R.id.modelInput);
        final EditText maxStepsInput = (EditText) view.findViewById(R.id.maxStepsInput);
        final CheckBox showKeyCheck = (CheckBox) view.findViewById(R.id.showKeyCheck);
        final CheckBox rootCheck = (CheckBox) view.findViewById(R.id.rootCheck);
        final CheckBox confirmCheck = (CheckBox) view.findViewById(R.id.confirmCheck);
        final TextView modelsButton = (TextView) view.findViewById(R.id.modelsButton);
        final TextView testButton = (TextView) view.findViewById(R.id.testButton);
        final TextView testStatus = (TextView) view.findViewById(R.id.testStatus);
        final LinearLayout providerRow = (LinearLayout) view.findViewById(R.id.providerRow);

        apiKeyInput.setText(prefs.getApiKey());
        baseUrlInput.setText(prefs.getBaseUrl());
        modelInput.setText(prefs.getModel());
        rootCheck.setChecked(prefs.isRootEnabled());
        confirmCheck.setChecked(prefs.isConfirmActions());
        maxStepsInput.setText(String.valueOf(prefs.getMaxSteps()));

        // Provider preset chips
        final Prefs.Provider[] selected = new Prefs.Provider[1];
        final List<TextView> chips = new ArrayList<>();
        final List<Prefs.Provider> chipProviders = new ArrayList<>();
        LayoutInflater inflater = LayoutInflater.from(activity);
        String savedProvider = prefs.getProvider();
        for (final Prefs.Provider p : Prefs.PROVIDERS) {
            final TextView chip = (TextView) inflater.inflate(R.layout.item_provider_chip, providerRow, false);
            chip.setText(Prefs.chipLabel(p));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selected[0] = p;
                    if (!p.custom) {
                        baseUrlInput.setText(p.baseUrl);
                        modelInput.setText(p.defaultModel);
                    }
                    styleChips(chips, chipProviders, selected[0]);
                    if (p.name.startsWith("FreeLLMAPI")) {
                        showStatus(activity, testStatus,
                                "Start FreeLLMAPI (LAN server on :8080), paste its Unified API Key from the Server tab, then FETCH MODELS.",
                                true);
                    } else if (p.keyless) {
                        showStatus(activity, testStatus, "No API key needed for " + p.name + ". Tap TEST CONNECTION or just Save.", true);
                    }
                }
            });
            providerRow.addView(chip);
            chips.add(chip);
            chipProviders.add(p);
            if (p.name.equals(savedProvider)) selected[0] = p;
        }
        if (selected[0] == null) {
            for (Prefs.Provider p : Prefs.PROVIDERS) {
                if (p.custom) selected[0] = p;
            }
        }
        styleChips(chips, chipProviders, selected[0]);

        showKeyCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                int start = apiKeyInput.getSelectionEnd();
                int type = InputType.TYPE_CLASS_TEXT
                        | (isChecked ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD);
                apiKeyInput.setInputType(type);
                apiKeyInput.setTypeface(Typeface.MONOSPACE);
                if (start >= 0) {
                    apiKeyInput.setSelection(Math.min(start, apiKeyInput.length()));
                }
            }
        });

        final AlertDialog dialog = new AlertDialog.Builder(activity, R.style.DialogTheme)
                .setView(view)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", null)
                .create();
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }

        modelsButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String baseUrl = baseUrlInput.getText().toString().trim();
                final String key = apiKeyInput.getText().toString().trim();
                String lower = baseUrl.toLowerCase(Locale.US);
                if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                    showStatus(activity, testStatus, "✗ Enter a valid Base URL first", false);
                    return;
                }
                testStatus.setVisibility(View.VISIBLE);
                testStatus.setTextColor(activity.getColor(R.color.rasvex_muted));
                testStatus.setText("⏳ Fetching models from " + Prefs.normalizeBaseUrl(baseUrl) + " …");
                modelsButton.setEnabled(false);
                modelsButton.setAlpha(0.6f);
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        List<String> models = null;
                        String error = null;
                        try {
                            models = new ApiClient().listModels(baseUrl, key);
                        } catch (Exception e) {
                            error = e.getMessage() == null ? e.toString() : e.getMessage();
                        }
                        final List<String> fm = models;
                        final String fe = error;
                        activity.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (activity.isFinishing()) return;
                                modelsButton.setEnabled(true);
                                modelsButton.setAlpha(1f);
                                if (!dialog.isShowing()) return;
                                if (fe != null) {
                                    showStatus(activity, testStatus, "✗ " + fe, false);
                                    return;
                                }
                                if (fm == null || fm.isEmpty()) {
                                    showStatus(activity, testStatus, "No models returned by this endpoint — type the model name manually.", false);
                                    return;
                                }
                                boolean freeFirst = fm.get(0).endsWith(":free");
                                showStatus(activity, testStatus, "✓ " + fm.size() + " model(s) available"
                                        + (freeFirst ? " — free models listed first" : ""), true);
                                showModelPicker(activity, fm, modelInput, testStatus);
                            }
                        });
                    }
                }, "rasvex-list-models").start();
            }
        });

        testButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String baseUrl = baseUrlInput.getText().toString().trim();
                final String key = apiKeyInput.getText().toString().trim();
                final String model = modelInput.getText().toString().trim();
                String err = validate(baseUrl, key, model);
                if (err != null) {
                    showStatus(activity, testStatus, "✗ " + err, false);
                    return;
                }
                testStatus.setVisibility(View.VISIBLE);
                testStatus.setTextColor(activity.getColor(R.color.rasvex_muted));
                testStatus.setText("⏳ Testing connection to " + Prefs.normalizeBaseUrl(baseUrl) + " …");
                testButton.setEnabled(false);
                testButton.setAlpha(0.6f);
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        boolean success;
                        String message;
                        try {
                            String reply = new ApiClient().testConnection(baseUrl, key, model);
                            success = true;
                            message = "✓ Connected — model replied: " + reply;
                        } catch (Exception e) {
                            success = false;
                            String m = e.getMessage();
                            message = "✗ " + (m == null || m.isEmpty() ? e.toString() : m);
                        }
                        final boolean ok = success;
                        final String msg = message;
                        activity.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (activity.isFinishing()) return;
                                testButton.setEnabled(true);
                                testButton.setAlpha(1f);
                                if (dialog.isShowing()) {
                                    showStatus(activity, testStatus, msg, ok);
                                }
                            }
                        });
                    }
                }, "rasvex-test-connection").start();
            }
        });

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String baseUrl = baseUrlInput.getText().toString().trim();
                String key = apiKeyInput.getText().toString().trim();
                String model = modelInput.getText().toString().trim();
                String err = validate(baseUrl, key, model);
                if (err != null) {
                    showStatus(activity, testStatus, "✗ " + err, false);
                    return;
                }
                int steps;
                try {
                    steps = Integer.parseInt(maxStepsInput.getText().toString().trim());
                } catch (Exception e) {
                    steps = 0;
                }
                steps = Math.max(0, Math.min(500, steps));
                String providerName = selected[0] != null ? selected[0].name : "Custom";
                prefs.saveConfig(providerName, key, baseUrl, model,
                        rootCheck.isChecked(), confirmCheck.isChecked(), steps);
                if (onSaved != null) onSaved.run();
                dialog.dismiss();
            }
        });
    }

    private static void styleChips(List<TextView> chips, List<Prefs.Provider> providers, Prefs.Provider selected) {
        Activity activity = (Activity) chips.get(0).getContext();
        for (int i = 0; i < chips.size(); i++) {
            boolean sel = providers.get(i) == selected;
            TextView chip = chips.get(i);
            chip.setBackgroundResource(sel ? R.drawable.bg_chip_selected : R.drawable.bg_chip);
            chip.setTextColor(activity.getColor(sel ? R.color.rasvex_red_soft : R.color.rasvex_text));
            chip.setTypeface(Typeface.create("sans-serif-medium", sel ? Typeface.BOLD : Typeface.NORMAL));
        }
    }

    private static void showStatus(Activity activity, TextView status, String message, boolean success) {
        status.setVisibility(View.VISIBLE);
        status.setTextColor(activity.getColor(success ? R.color.rasvex_green : R.color.rasvex_red_soft));
        status.setText(message);
    }

    private static String validate(String baseUrl, String key, String model) {
        if (model.isEmpty()) return "Model is required.";
        if (baseUrl.isEmpty()) return "Base URL is required.";
        String lower = baseUrl.toLowerCase(Locale.US);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return "Base URL must start with http:// or https://";
        }
        if (key.isEmpty() && !Prefs.isKeylessUrl(baseUrl)) {
            return "API key is required for this provider (use Pollinations or a local server for keyless use).";
        }
        return null;
    }

    private static void showModelPicker(final Activity activity, final List<String> models,
                                        final EditText modelInput, final TextView testStatus) {
        final CharSequence[] labels = models.toArray(new CharSequence[0]);
        int checked = models.indexOf(modelInput.getText().toString().trim());
        AlertDialog picker = new AlertDialog.Builder(activity, R.style.DialogTheme)
                .setTitle("Select model (" + models.size() + ") — free first")
                .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String id = models.get(which);
                        modelInput.setText(id);
                        boolean free = id.endsWith(":free");
                        showStatus(activity, testStatus, (free ? "✓ Free model selected: " : "✓ Model selected: ") + id, true);
                        dialog.dismiss();
                    }
                })
                .setNegativeButton("Cancel", null)
                .create();
        picker.show();
    }
}
