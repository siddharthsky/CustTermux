package com.termux.sky;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.termux.R;
import com.termux.sky.filehandlers.FilePickerActivity;

public class TxPremiumDialogActivity extends AppCompatActivity {
    private static final int REQUEST_CODE_LICENSE_FILE = 1002;
    private EditText mLicenseInput;
    private AlertDialog mDialog;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        showLicenseDialog();
    }

    @SuppressLint("SetTextI18n")
    private void showLicenseDialog() {
        boolean isPremium = TxVerify.isPremium(this);
        String deviceId = TxVerify.getDeviceId(this);

        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_tx_premium, null);

        TextView tvTitle = dialogView.findViewById(R.id.tv_dialog_title);
        TextView tvBadge = dialogView.findViewById(R.id.tv_status_badge);

        View sectionPurchaseOptions = dialogView.findViewById(R.id.section_purchase_options);
        View sectionKeyInput = dialogView.findViewById(R.id.section_key_input);

        View btnBuyPremium = dialogView.findViewById(R.id.btn_buy_premium);
        View btnWatchAd = dialogView.findViewById(R.id.btn_watch_ad_premium);
        View btnSelectFile = dialogView.findViewById(R.id.btn_select_file);

        mLicenseInput = dialogView.findViewById(R.id.et_license_input);
        Button btnPasteKey = dialogView.findViewById(R.id.btn_paste_key);
        Button btnActivateKey = dialogView.findViewById(R.id.btn_activate_key);

        TextView tvDeviceId = dialogView.findViewById(R.id.tv_device_id);
        Button btnCopyDeviceId = dialogView.findViewById(R.id.btn_copy_device_id);

        Button btnClearLicense = dialogView.findViewById(R.id.btn_clear_license);
        Button btnCloseDialog = dialogView.findViewById(R.id.btn_close_dialog);

        // Populate Device ID
        if (tvDeviceId != null) {
            tvDeviceId.setText(deviceId);
        }

        // Update UI based on premium status
        if (isPremium) {
            if (tvTitle != null) {
                tvTitle.setText("Premium Active");
                tvTitle.setTextColor(Color.parseColor("#FFD700"));
            }
            if (tvBadge != null) {
                tvBadge.setText("ACTIVE");
                tvBadge.setBackgroundResource(R.drawable.bg_badge_gold);
                tvBadge.setTextColor(Color.parseColor("#000000"));
            }
            if (sectionPurchaseOptions != null) {
                sectionPurchaseOptions.setVisibility(View.GONE);
            }
            if (sectionKeyInput != null) {
                sectionKeyInput.setVisibility(View.GONE);
            }
            if (btnClearLicense != null) {
                btnClearLicense.setVisibility(View.VISIBLE);
            }
        } else {
            if (tvTitle != null) {
                tvTitle.setText("Premium Activation");
                tvTitle.setTextColor(Color.WHITE);
            }
            if (tvBadge != null) {
                tvBadge.setText("FREE VERSION");
                tvBadge.setBackgroundResource(R.drawable.bg_badge_free);
                tvBadge.setTextColor(Color.WHITE);
            }
            if (sectionPurchaseOptions != null) {
                sectionPurchaseOptions.setVisibility(View.VISIBLE);
            }
            if (sectionKeyInput != null) {
                sectionKeyInput.setVisibility(View.VISIBLE);
            }
            if (btnClearLicense != null) {
                btnClearLicense.setVisibility(View.GONE);
            }
        }

        // Option 1: Buy Premium via Telegram
        if (btnBuyPremium != null) {
            btnBuyPremium.setOnClickListener(v -> {
                try {
                    Intent tgIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?domain=CTxEngineBot&start=start"));
                    startActivity(tgIntent);
                } catch (android.content.ActivityNotFoundException e) {
                    Intent webIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/CTxEngineBot"));
                    startActivity(webIntent);
                }
            });
        }

        // Option 2: Watch Ad for 12h Pass (PLACEHOLDER)
        if (btnWatchAd != null) {
            btnWatchAd.setOnClickListener(v -> {
                Toast.makeText(this, "Watch Ad feature coming soon!\n(12-Hour temporary pass placeholder)", Toast.LENGTH_LONG).show();
            });
        }

        // Option 3: Select License File (.lic)
        if (btnSelectFile != null) {
            btnSelectFile.setOnClickListener(v -> {
                Intent intent = new Intent(this, FilePickerActivity.class);
                intent.putExtra(FilePickerActivity.EXTRA_FILTERS, new String[]{".lic"});
                startActivityForResult(intent, REQUEST_CODE_LICENSE_FILE);
            });
        }

        // Paste Key from Clipboard
        if (btnPasteKey != null) {
            btnPasteKey.setOnClickListener(v -> {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null && clipboard.hasPrimaryClip()) {
                    ClipData clipData = clipboard.getPrimaryClip();
                    if (clipData != null && clipData.getItemCount() > 0) {
                        CharSequence text = clipData.getItemAt(0).getText();
                        if (!TextUtils.isEmpty(text)) {
                            if (mLicenseInput != null) {
                                mLicenseInput.setText(text.toString().trim());
                            }
                            Toast.makeText(this, "License key pasted", Toast.LENGTH_SHORT).show();
                            return;
                        }
                    }
                }
                Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show();
            });
        }

        // Activate Key
        if (btnActivateKey != null) {
            btnActivateKey.setOnClickListener(v -> {
                if (mLicenseInput != null) {
                    String key = mLicenseInput.getText().toString().trim();
                    if (key.isEmpty()) {
                        Toast.makeText(this, "Please enter a valid license key", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    Toast.makeText(this, "Verifying license...", Toast.LENGTH_SHORT).show();
                    if (TxVerify.activateLicense(this, key)) {
                        Toast.makeText(this, "Premium Activated ✓", Toast.LENGTH_LONG).show();
                        if (mDialog != null) mDialog.dismiss();
                    } else {
                        Toast.makeText(this, "Invalid or expired license key", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }

        // Copy Device ID
        if (btnCopyDeviceId != null) {
            btnCopyDeviceId.setOnClickListener(v -> {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("Device ID", deviceId));
                    Toast.makeText(this, "Device ID copied to clipboard", Toast.LENGTH_SHORT).show();
                }
            });
        }

        // Clear License
        if (btnClearLicense != null) {
            btnClearLicense.setOnClickListener(v -> {
                new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
                        .setTitle("Clear License")
                        .setMessage("Are you sure you want to clear your premium license?")
                        .setPositiveButton("Clear", (dialog, which) -> {
                            TxVerify.clearLicense(this);
                            Toast.makeText(this, "License cleared", Toast.LENGTH_SHORT).show();
                            if (mDialog != null) mDialog.dismiss();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }

        // Close Dialog
        if (btnCloseDialog != null) {
            btnCloseDialog.setOnClickListener(v -> {
                if (mDialog != null) mDialog.dismiss();
            });
        }

        mDialog = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
                .setView(dialogView)
                .setOnDismissListener(d -> finish())
                .create();

        mDialog.show();

        // Initial Focus setup for TV remote DPAD
        if (isPremium) {
            if (btnCloseDialog != null) btnCloseDialog.requestFocus();
        } else {
            if (btnBuyPremium != null) btnBuyPremium.requestFocus();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_CODE_LICENSE_FILE && resultCode == RESULT_OK && data != null) {
            try {
                Uri fileUri = data.getData();

                if (fileUri != null) {
                    java.io.InputStream inputStream = getContentResolver().openInputStream(fileUri);
                    java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(inputStream));
                    StringBuilder stringBuilder = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        stringBuilder.append(line);
                    }
                    inputStream.close();

                    String key = stringBuilder.toString().trim();
                    if (!key.isEmpty()) {
                        if (mLicenseInput != null) {
                            mLicenseInput.setText(key);
                        }
                    } else {
                        Toast.makeText(this, "Invalid licence file", Toast.LENGTH_SHORT).show();
                    }
                }

            } catch (Exception e) {
                e.printStackTrace();
                Toast.makeText(this, "Error reading file", Toast.LENGTH_SHORT).show();
            }
        }
    }
}
