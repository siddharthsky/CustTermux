package com.termux.sky.plugins_utils;

import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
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

        View dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_plugin_epg, null);

        TextView tvTitle = dialogView.findViewById(R.id.tv_epg_dialog_title);
        TextView tvSubtitle = dialogView.findViewById(R.id.tv_epg_dialog_subtitle);

        CheckBox chkBuiltin = dialogView.findViewById(R.id.chk_builtin_epg);
        TextView tvBuiltinUrl = dialogView.findViewById(R.id.tv_builtin_epg_url);

        LinearLayout customListContainer = dialogView.findViewById(R.id.container_custom_epg_list);
        Button btnAddCustom = dialogView.findViewById(R.id.btn_add_custom_epg);

        Button btnInterval = dialogView.findViewById(R.id.btn_epg_interval);
        Button btnCancel = dialogView.findViewById(R.id.btn_cancel_epg);
        Button btnSave = dialogView.findViewById(R.id.btn_save_epg);

        if (tvTitle != null) {
            tvTitle.setText("EPG Settings");
        }

        if (tvSubtitle != null) {
            String pluginName = (plugin.title != null && !plugin.title.isEmpty()) ? plugin.title : "Plugin";
            tvSubtitle.setText(pluginName + " EPG sources & refresh frequency");
        }

        // Section 1: Built-in EPG
        if (chkBuiltin != null) {
            chkBuiltin.setChecked(!builtinDisabled);
        }

        if (tvBuiltinUrl != null) {
            if (builtinUrls != null && !builtinUrls.isEmpty()) {
                tvBuiltinUrl.setText(builtinUrls.get(0));
                tvBuiltinUrl.setTextColor(Color.parseColor("#80D8FF"));
            } else {
                tvBuiltinUrl.setText("No built-in EPG URL found in playlist");
                tvBuiltinUrl.setTextColor(Color.GRAY);
            }
        }

        // Section 2: Custom EPG List Rebuilder
        Runnable rebuildCustomList = new Runnable() {
            @Override
            public void run() {
                if (customListContainer == null) return;
                customListContainer.removeAllViews();

                if (customItems.isEmpty()) {
                    TextView emptyTv = new TextView(context);
                    emptyTv.setText("No custom EPG URLs added");
                    emptyTv.setTextColor(Color.GRAY);
                    emptyTv.setTextSize(12);
                    LinearLayout.LayoutParams emptyLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    emptyLp.topMargin = (int) (4 * density);
                    emptyLp.bottomMargin = (int) (8 * density);
                    customListContainer.addView(emptyTv, emptyLp);
                } else {
                    LayoutInflater inflater = LayoutInflater.from(context);
                    for (int i = 0; i < customItems.size(); i++) {
                        final int index = i;
                        CustomEpgItem item = customItems.get(index);

                        View itemRow = inflater.inflate(R.layout.item_custom_epg_row, customListContainer, false);
                        CheckBox chkEnable = itemRow.findViewById(R.id.chk_custom_epg_enable);
                        TextView tvUrl = itemRow.findViewById(R.id.tv_custom_epg_url);
                        Button btnDelete = itemRow.findViewById(R.id.btn_delete_custom_epg);

                        if (chkEnable != null) {
                            chkEnable.setChecked(item.enabled);
                            chkEnable.setOnCheckedChangeListener((cb, isChecked) -> item.enabled = isChecked);
                        }

                        if (tvUrl != null) {
                            tvUrl.setText(item.url);
                            tvUrl.setTextColor(item.enabled ? Color.WHITE : Color.GRAY);
                        }

                        if (btnDelete != null) {
                            btnDelete.setOnClickListener(v -> {
                                customItems.remove(index);
                                run();
                            });
                        }

                        customListContainer.addView(itemRow);
                    }
                }

                if (btnAddCustom != null) {
                    btnAddCustom.setEnabled(customItems.size() < 3);
                    btnAddCustom.setAlpha(customItems.size() < 3 ? 1.0f : 0.4f);
                }
            }
        };

        rebuildCustomList.run();

        // Add Custom EPG URL
        if (btnAddCustom != null) {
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
        }

        // Section 3: EPG Refresh Interval
        final int[] selectedHours = new int[]{EpgManager.getRefreshIntervalHours(context)};
        final int[] optionsHours = EpgManager.REFRESH_INTERVAL_OPTIONS_HOURS; // {2, 4, 6, 12, 18, 24}
        final String[] optionsText = new String[]{"2 Hours", "4 Hours", "6 Hours", "12 Hours", "18 Hours", "24 Hours"};

        Runnable updateIntervalButtonText = () -> {
            if (btnInterval != null) {
                btnInterval.setText("Refresh Every: " + selectedHours[0] + " Hours");
            }
        };
        updateIntervalButtonText.run();

        if (btnInterval != null) {
            btnInterval.setOnClickListener(v -> {
                int currentIdx = 1;
                for (int i = 0; i < optionsHours.length; i++) {
                    if (optionsHours[i] == selectedHours[0]) {
                        currentIdx = i;
                        break;
                    }
                }

                AlertDialog.Builder choiceBuilder = new AlertDialog.Builder(context, R.style.GoldenFocusDialogTheme);
                choiceBuilder.setTitle("Select EPG Refresh Interval");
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
        }

        AlertDialog mainDialog = new AlertDialog.Builder(context, R.style.GoldenFocusDialogTheme)
                .setView(dialogView)
                .create();

        // Footer Actions
        if (btnCancel != null) {
            btnCancel.setOnClickListener(v -> mainDialog.dismiss());
        }

        if (btnSave != null) {
            btnSave.setOnClickListener(v -> {
                EpgManager.setRefreshIntervalHours(context, selectedHours[0]);
                boolean isBuiltinChecked = (chkBuiltin != null && chkBuiltin.isChecked());
                M3UParser.setBuiltInEpgDisabled(context, portStr, !isBuiltinChecked);
                M3UParser.saveCustomEpgItems(context, portStr, customItems);
                Toast.makeText(context, "EPG settings saved. Updating EPG data...", Toast.LENGTH_SHORT).show();

                mainDialog.dismiss();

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
        }

        mainDialog.show();

        // Initial Focus
        if (chkBuiltin != null && chkBuiltin.isEnabled()) {
            chkBuiltin.requestFocus();
        } else if (btnAddCustom != null) {
            btnAddCustom.requestFocus();
        }
    }
}
