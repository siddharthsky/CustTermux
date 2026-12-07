package com.termux.sky.plugins_utils;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.termux.R;
import com.termux.sky.hanaplayer.EpgManager;
import com.termux.sky.plugin_parser.M3UParser;
import com.termux.sky.plugin_parser.M3UParser.CustomEpgItem;

import java.util.ArrayList;
import java.util.List;

public class PluginEpgDialog {

    public static void show(Context context, Plugin plugin, Runnable onSaved) {
        if (context == null || plugin == null) return;

        float density = context.getResources().getDisplayMetrics().density;
        String portStr = String.valueOf(plugin.port);

        // Load existing status
        boolean builtinDisabled = M3UParser.isBuiltInEpgDisabled(context, portStr);
        List<String> builtinUrls = M3UParser.getEpgUrls(context, portStr);
        List<CustomEpgItem> customItems = new ArrayList<>(M3UParser.getCustomEpgItems(context, portStr));

        AlertDialog.Builder builder = new AlertDialog.Builder(context, R.style.GoldenFocusDialogTheme);
        builder.setTitle((plugin.title != null ? plugin.title : "Plugin") + " EPG URLs");

        ScrollView scrollView = new ScrollView(context);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * density);
        root.setPadding(p, p, p, p);
        scrollView.addView(root);

        // --- SECTION 1: Built-in EPG URL ---
        TextView builtinHeader = new TextView(context);
        builtinHeader.setText("Built-in EPG URL (Playlist)");
        builtinHeader.setTextColor(Color.parseColor("#FFD700"));
        builtinHeader.setTextSize(14);
        builtinHeader.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(builtinHeader);

        CheckBox checkBuiltin = new CheckBox(context);
        checkBuiltin.setText("Enable Built-in EPG URL");
        checkBuiltin.setTextColor(Color.WHITE);
        checkBuiltin.setChecked(!builtinDisabled);
        checkBuiltin.setFocusable(true);

        TextView builtinUrlText = new TextView(context);
        builtinUrlText.setTextSize(12);

        if (builtinUrls != null && !builtinUrls.isEmpty()) {
            builtinUrlText.setText(builtinUrls.get(0));
            builtinUrlText.setTextColor(Color.parseColor("#80D8FF"));
            root.addView(checkBuiltin);
            LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            textLp.leftMargin = (int) (8 * density);
            textLp.bottomMargin = (int) (16 * density);
            root.addView(builtinUrlText, textLp);
        } else {
            builtinUrlText.setText("No built-in EPG URL found in playlist");
            builtinUrlText.setTextColor(Color.GRAY);
            LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            textLp.topMargin = (int) (4 * density);
            textLp.bottomMargin = (int) (16 * density);
            root.addView(builtinUrlText, textLp);
        }

        // --- SECTION 2: Custom EPG URLs (Max 3) ---
        TextView customHeader = new TextView(context);
        customHeader.setText("Custom EPG URLs (Max 3):");
        customHeader.setTextColor(Color.parseColor("#FFD700"));
        customHeader.setTextSize(14);
        customHeader.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(customHeader);

        LinearLayout customListContainer = new LinearLayout(context);
        customListContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(customListContainer);

        Button btnAddCustom = new Button(context);
        btnAddCustom.setText("+ Add Custom EPG URL");
        btnAddCustom.setTextColor(Color.WHITE);
        btnAddCustom.setTextSize(13);
        btnAddCustom.setBackgroundResource(R.drawable.golden_focus_selector);
        btnAddCustom.setFocusable(true);
        int btnPad = (int) (10 * density);
        btnAddCustom.setPadding(btnPad, btnPad, btnPad, btnPad);

        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addLp.topMargin = (int) (12 * density);
        root.addView(btnAddCustom, addLp);

        // Helper method to rebuild custom items view
        Runnable rebuildCustomList = new Runnable() {
            @Override
            public void run() {
                customListContainer.removeAllViews();
                if (customItems.isEmpty()) {
                    TextView emptyTv = new TextView(context);
                    emptyTv.setText("No custom EPG URLs added");
                    emptyTv.setTextColor(Color.GRAY);
                    emptyTv.setTextSize(12);
                    LinearLayout.LayoutParams emptyLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    emptyLp.topMargin = (int) (4 * density);
                    emptyLp.bottomMargin = (int) (8 * density);
                    customListContainer.addView(emptyTv, emptyLp);
                } else {
                    for (int i = 0; i < customItems.size(); i++) {
                        final int index = i;
                        CustomEpgItem item = customItems.get(index);

                        LinearLayout row = new LinearLayout(context);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                        row.setPadding(0, (int) (4 * density), 0, (int) (4 * density));

                        CheckBox checkEnable = new CheckBox(context);
                        checkEnable.setChecked(item.enabled);
                        checkEnable.setFocusable(true);
                        checkEnable.setOnCheckedChangeListener((cb, isChecked) -> {
                            item.enabled = isChecked;
                        });
                        row.addView(checkEnable);

                        TextView urlTv = new TextView(context);
                        urlTv.setText(item.url);
                        urlTv.setTextColor(item.enabled ? Color.WHITE : Color.GRAY);
                        urlTv.setTextSize(13);
                        LinearLayout.LayoutParams urlLp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                        row.addView(urlTv, urlLp);

                        Button btnDel = new Button(context);
                        btnDel.setText("Delete");
                        btnDel.setTextColor(Color.parseColor("#FF6B6B"));
                        btnDel.setTextSize(12);
                        btnDel.setBackgroundResource(R.drawable.golden_focus_selector);
                        btnDel.setFocusable(true);
                        btnDel.setPadding((int) (8 * density), (int) (4 * density), (int) (8 * density), (int) (4 * density));
                        btnDel.setOnClickListener(v -> {
                            customItems.remove(index);
                            run();
                        });
                        row.addView(btnDel);

                        customListContainer.addView(row);
                    }
                }

                btnAddCustom.setEnabled(customItems.size() < 3);
                btnAddCustom.setAlpha(customItems.size() < 3 ? 1.0f : 0.4f);
            }
        };

        rebuildCustomList.run();

        btnAddCustom.setOnClickListener(v -> {
            if (customItems.size() >= 3) {
                Toast.makeText(context, "Maximum 3 custom EPG URLs allowed", Toast.LENGTH_SHORT).show();
                return;
            }

            AlertDialog.Builder inputBuilder = new AlertDialog.Builder(context, R.style.GoldenFocusDialogTheme);
            inputBuilder.setTitle("Add Custom EPG URL");

            final EditText input = new EditText(context);
            input.setHint("https://example.com/epg.xml");
            input.setHintTextColor(Color.GRAY);
            input.setTextColor(Color.WHITE);
            input.setInputType(InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_CLASS_TEXT);
            input.setSingleLine(true);
            input.setImeOptions(EditorInfo.IME_ACTION_DONE);
            input.setBackgroundResource(R.drawable.edittext_bg);
            int inPad = (int) (12 * density);
            input.setPadding(inPad, inPad, inPad, inPad);

            LinearLayout inputContainer = new LinearLayout(context);
            inputContainer.setOrientation(LinearLayout.VERTICAL);
            int inP = (int) (16 * density);
            inputContainer.setPadding(inP, inP, inP, inP);
            inputContainer.addView(input);

            inputBuilder.setView(inputContainer);

            inputBuilder.setPositiveButton("Add", (d, w) -> {
                String newUrl = input.getText().toString().trim();
                if (!newUrl.isEmpty()) {
                    customItems.add(new CustomEpgItem(newUrl, true));
                    rebuildCustomList.run();
                }
            });
            inputBuilder.setNegativeButton("Cancel", null);

            AlertDialog inputDialog = inputBuilder.create();

            input.setOnEditorActionListener((vEdit, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_NEXT || actionId == EditorInfo.IME_ACTION_GO) {
                    Button posBtn = inputDialog.getButton(DialogInterface.BUTTON_POSITIVE);
                    if (posBtn != null) {
                        posBtn.requestFocus();
                        return true;
                    }
                }
                return false;
            });

            input.setOnKeyListener((vEdit, keyCode, event) -> {
                if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    Button posBtn = inputDialog.getButton(DialogInterface.BUTTON_POSITIVE);
                    if (posBtn != null) {
                        posBtn.requestFocus();
                        return true;
                    }
                }
                return false;
            });

            inputDialog.setOnShowListener(d -> {
                Button posButton = inputDialog.getButton(DialogInterface.BUTTON_POSITIVE);
                if (posButton != null) {
                    posButton.setBackgroundTintList(null);
                    posButton.setBackgroundResource(R.drawable.golden_focus_selector);
                    posButton.setTextColor(Color.WHITE);
                    posButton.setFocusable(true);
                }
                Button negButton = inputDialog.getButton(DialogInterface.BUTTON_NEGATIVE);
                if (negButton != null) {
                    negButton.setBackgroundTintList(null);
                    negButton.setBackgroundResource(R.drawable.golden_focus_selector);
                    negButton.setTextColor(Color.WHITE);
                    negButton.setFocusable(true);
                }
            });

            inputDialog.show();
        });

        // --- SECTION 3: EPG Update Interval ---
        TextView intervalHeader = new TextView(context);
        intervalHeader.setText("EPG Update Interval:");
        intervalHeader.setTextColor(Color.parseColor("#FFD700"));
        intervalHeader.setTextSize(14);
        intervalHeader.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams intHeaderLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        intHeaderLp.topMargin = (int) (18 * density);
        root.addView(intervalHeader, intHeaderLp);

        final int[] selectedHours = new int[]{EpgManager.getRefreshIntervalHours(context)};
        final int[] optionsHours = EpgManager.REFRESH_INTERVAL_OPTIONS_HOURS; // {2, 4, 6, 12, 18, 24}
        final String[] optionsText = new String[]{"2 Hours", "4 Hours", "6 Hours", "12 Hours", "18 Hours", "24 Hours"};

        Button btnInterval = new Button(context);
        btnInterval.setTextColor(Color.WHITE);
        btnInterval.setTextSize(13);
        btnInterval.setBackgroundResource(R.drawable.golden_focus_selector);
        btnInterval.setFocusable(true);
        btnInterval.setPadding(btnPad, btnPad, btnPad, btnPad);

        Runnable updateIntervalButtonText = () -> {
            btnInterval.setText("Refresh Every: " + selectedHours[0] + " Hours");
        };
        updateIntervalButtonText.run();

        btnInterval.setOnClickListener(v -> {
            int currentIdx = 1;
            for (int i = 0; i < optionsHours.length; i++) {
                if (optionsHours[i] == selectedHours[0]) {
                    currentIdx = i;
                    break;
                }
            }

            AlertDialog.Builder choiceBuilder = new AlertDialog.Builder(context, R.style.GoldenFocusDialogTheme);
            choiceBuilder.setTitle("Select EPG Update Interval");
            choiceBuilder.setSingleChoiceItems(optionsText, currentIdx, (dChoice, which) -> {
                selectedHours[0] = optionsHours[which];
                updateIntervalButtonText.run();
                dChoice.dismiss();
            });
            choiceBuilder.setNegativeButton("Cancel", null);
            AlertDialog choiceDialog = choiceBuilder.create();
            choiceDialog.setOnShowListener(dChoice -> {
                Button negButton = choiceDialog.getButton(DialogInterface.BUTTON_NEGATIVE);
                if (negButton != null) {
                    negButton.setBackgroundTintList(null);
                    negButton.setBackgroundResource(R.drawable.golden_focus_selector);
                    negButton.setTextColor(Color.WHITE);
                    negButton.setFocusable(true);
                }
            });
            choiceDialog.show();
        });

        LinearLayout.LayoutParams btnIntLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnIntLp.topMargin = (int) (8 * density);
        btnIntLp.bottomMargin = (int) (8 * density);
        root.addView(btnInterval, btnIntLp);

        builder.setView(scrollView);

        builder.setPositiveButton("Save", (dialog, which) -> {
            EpgManager.setRefreshIntervalHours(context, selectedHours[0]);
            M3UParser.setBuiltInEpgDisabled(context, portStr, !checkBuiltin.isChecked());
            M3UParser.saveCustomEpgItems(context, portStr, customItems);
            Toast.makeText(context, "EPG settings saved. Updating EPG data...", Toast.LENGTH_SHORT).show();

            EpgManager.syncEpgIfNeeded(context, true, () -> {
                if (context instanceof android.app.Activity) {
                    ((android.app.Activity) context).runOnUiThread(() -> {
                        Toast.makeText(context, "EPG Update Complete", Toast.LENGTH_SHORT).show();
                        if (onSaved != null) onSaved.run();
                    });
                } else if (onSaved != null) {
                    onSaved.run();
                }
            });
        });

        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss());

        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            Button posButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            if (posButton != null) {
                posButton.setBackgroundTintList(null);
                posButton.setBackgroundResource(R.drawable.golden_focus_selector);
                posButton.setTextColor(Color.WHITE);
                posButton.setFocusable(true);
            }

            Button negButton = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
            if (negButton != null) {
                negButton.setBackgroundTintList(null);
                negButton.setBackgroundResource(R.drawable.golden_focus_selector);
                negButton.setTextColor(Color.WHITE);
                negButton.setFocusable(true);
            }
        });
        dialog.show();
    }
}
