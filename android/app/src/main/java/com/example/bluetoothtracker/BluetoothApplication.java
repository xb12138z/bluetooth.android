package com.example.bluetoothtracker;

import android.app.Application;
import android.util.Log;

public class BluetoothApplication extends Application {
    private static BluetoothApplication instance;

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            instance = this;
            Log.d("BluetoothApplication", "Application created successfully");
        } catch (Exception e) {
            Log.e("BluetoothApplication", "onCreate error: " + e.getMessage());
        }
    }

    public static BluetoothApplication getInstance() {
        return instance;
    }

    public static android.content.Context getContext() {
        try {
            if (instance != null) {
                return instance.getApplicationContext();
            }
        } catch (Exception e) {
            Log.e("BluetoothApplication", "getContext error: " + e.getMessage());
        }
        return null;
    }
}