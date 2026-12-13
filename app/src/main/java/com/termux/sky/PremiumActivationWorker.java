package com.termux.sky;

import android.content.Context;
import android.content.Intent;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

public class PremiumActivationWorker extends Worker {

    public PremiumActivationWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();

        if (TxVerify.isPremium(context)) {
            Intent serviceIntent = new Intent(context, com.termux.sky.play_master.DrmActivationService.class);
            serviceIntent.putExtra("port", 8180);
            serviceIntent.putExtra("toast", false);

            try {
                ContextCompat.startForegroundService(context, serviceIntent);
            } catch (Exception e) {
                return Result.retry();
            }
        }
        
        return Result.success();
    }
}
