package com.example.bluetoothtracker;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class BluetoothService extends Service {

    private static final String CHANNEL_ID = "BluetoothTrackerChannel";
    private static final int NOTIFICATION_ID = 1;

    private BluetoothAdapter bluetoothAdapter;
    private BluetoothLeScanner bluetoothLeScanner;
    private LocationManager locationManager;
    private SharedPreferences sharedPreferences;
    private Map<String, DeviceLocation> deviceLocations;

    private final IBinder binder = new LocalBinder();

    public class LocalBinder extends Binder {
        BluetoothService getService() {
            return BluetoothService.this;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            createNotificationChannel();
            Notification notification = createNotification();
            if (notification != null) {
                startForeground(NOTIFICATION_ID, notification);
            }

            // 初始化蓝牙
            BluetoothManager bluetoothManager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
            if (bluetoothManager != null) {
                bluetoothAdapter = bluetoothManager.getAdapter();
                if (bluetoothAdapter != null) {
                    bluetoothLeScanner = bluetoothAdapter.getBluetoothLeScanner();
                }
            }

            // 初始化位置管理器
            locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);

            // 初始化共享偏好设置
            sharedPreferences = getSharedPreferences("BluetoothTracker", Context.MODE_PRIVATE);

            // 初始化设备位置映射
            deviceLocations = new HashMap<>();

            // 开始扫描
            startScanning();
        } catch (Exception e) {
            Log.e("BluetoothService", "onCreate error: " + e.getMessage());
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "蓝牙设备追踪",
                    NotificationManager.IMPORTANCE_DEFAULT
            );
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            notificationManager.createNotificationChannel(channel);
        }
    }

    private Notification createNotification() {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("gift")
                .setContentText("正在后台运行...")
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);
        return builder.build();
    }

    private static final long SCAN_DURATION = 5000; // 5秒扫描
    private static final long SCAN_INTERVAL = 60000; // 60秒间隔
    private static final long BACKGROUND_SCAN_INTERVAL = 60000; // 1分钟间隔（后台）
    private boolean isInBackground = false;

    private void startScanning() {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled() || bluetoothLeScanner == null) {
            Log.e("BluetoothService", "蓝牙未开启或不可用");
            // 1分钟后重试
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    startScanning();
                }
            }, 60000);
            return;
        }

        // 设置扫描过滤器
        List<ScanFilter> filters = new ArrayList<>();

        // 设置扫描设置 - 使用低功耗模式
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(isInBackground ? ScanSettings.SCAN_MODE_LOW_POWER : ScanSettings.SCAN_MODE_BALANCED)
                .setReportDelay(1000) // 批处理报告，减少唤醒次数
                .build();

        // 开始扫描
        bluetoothLeScanner.startScan(filters, settings, scanCallback);

        // 扫描完成后停止
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                if (bluetoothLeScanner != null) {
                    bluetoothLeScanner.stopScan(scanCallback);
                }
                // 根据是否在后台决定下次扫描间隔
                long nextInterval = isInBackground ? BACKGROUND_SCAN_INTERVAL : SCAN_INTERVAL;
                // 下次扫描
                new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        startScanning();
                    }
                }, nextInterval);
            }
        }, SCAN_DURATION);
    }

    public void setBackgroundMode(boolean background) {
        isInBackground = background;
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            super.onScanResult(callbackType, result);
            BluetoothDevice device = result.getDevice();
            handleDevice(device);
        }

        @Override
        public void onBatchScanResults(List<ScanResult> results) {
            super.onBatchScanResults(results);
            for (ScanResult result : results) {
                BluetoothDevice device = result.getDevice();
                handleDevice(device);
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            super.onScanFailed(errorCode);
            Log.e("BluetoothService", "扫描失败: " + errorCode);
        }
    };

    private static final long LOCATION_UPDATE_INTERVAL = 300000; // 5分钟位置更新间隔
    private long lastLocationUpdateTime = 0;
    private Location lastKnownLocation = null;
    private Map<String, Boolean> deviceConnectionStatus = new HashMap<>(); // 跟踪设备连接状态

    private void handleDevice(BluetoothDevice device) {
        // 检查设备连接状态是否发生变化
        boolean isConnected = isDeviceConnected(device);
        Boolean previousStatus = deviceConnectionStatus.get(device.getAddress());
        
        // 只有当连接状态发生变化时才获取位置
        if (previousStatus == null || previousStatus != isConnected) {
            // 更新设备连接状态
            deviceConnectionStatus.put(device.getAddress(), isConnected);
            
            // 获取当前位置
            Location location = getLastKnownLocation();
            if (location != null) {
                // 检查是否需要更新位置（5分钟内不重复更新）
                long currentTime = System.currentTimeMillis();
                if (currentTime - lastLocationUpdateTime > LOCATION_UPDATE_INTERVAL) {
                    lastLocationUpdateTime = currentTime;
                    lastKnownLocation = location;
                }

                // 使用最新的位置
                Location locationToUse = lastKnownLocation != null ? lastKnownLocation : location;

                // 记录设备位置
                DeviceLocation deviceLocation = new DeviceLocation(
                        locationToUse.getLatitude(),
                        locationToUse.getLongitude(),
                        System.currentTimeMillis()
                );
                deviceLocations.put(device.getAddress(), deviceLocation);

                // 保存到共享偏好设置
                saveDeviceLocation(device.getAddress(), deviceLocation);

                // 发送通知
                String status = isConnected ? "已连接" : "已断开";
                sendNotification("蓝牙设备" + status, device.getName() + " (" + device.getAddress() + ")");
            }
        }
    }

    private boolean isDeviceConnected(BluetoothDevice device) {
        // 检查设备是否已连接
        try {
            // 通过反射获取设备的连接状态
            java.lang.reflect.Method method = device.getClass().getMethod("isConnected");
            return (boolean) method.invoke(device);
        } catch (Exception e) {
            Log.e("BluetoothService", "检查设备连接状态失败: " + e.getMessage());
            return false;
        }
    }

    private Location getLastKnownLocation() {
        // 首先检查是否有最近的位置
        if (lastKnownLocation != null) {
            long timeSinceLastUpdate = System.currentTimeMillis() - lastLocationUpdateTime;
            if (timeSinceLastUpdate < LOCATION_UPDATE_INTERVAL) {
                return lastKnownLocation;
            }
        }

        List<String> providers = locationManager.getProviders(true);
        Location bestLocation = null;

        for (String provider : providers) {
            try {
                Location location = locationManager.getLastKnownLocation(provider);
                if (location != null) {
                    // 检查位置是否新鲜（10分钟内）
                    long timeSinceUpdate = System.currentTimeMillis() - location.getTime();
                    if (timeSinceUpdate < 600000) { // 10分钟
                        if (bestLocation == null || location.getAccuracy() < bestLocation.getAccuracy()) {
                            bestLocation = location;
                        }
                    }
                }
            } catch (SecurityException e) {
                Log.e("BluetoothService", "位置权限错误: " + e.getMessage());
            }
        }
        return bestLocation;
    }

    private void saveDeviceLocation(String deviceAddress, DeviceLocation location) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putFloat(deviceAddress + "_latitude", (float) location.getLatitude());
        editor.putFloat(deviceAddress + "_longitude", (float) location.getLongitude());
        editor.putLong(deviceAddress + "_timestamp", location.getTimestamp());
        editor.apply();
    }

    private void sendNotification(String title, String message) {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(message)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);

        NotificationManager notificationManager = getSystemService(NotificationManager.class);
        notificationManager.notify((int) System.currentTimeMillis(), builder.build());
    }

    public static DeviceLocation getDeviceLocation(String deviceAddress) {
        Context context = BluetoothApplication.getContext();
        if (context == null) return null;

        SharedPreferences sharedPreferences = context.getSharedPreferences("BluetoothTracker", Context.MODE_PRIVATE);
        float latitude = sharedPreferences.getFloat(deviceAddress + "_latitude", Float.NaN);
        float longitude = sharedPreferences.getFloat(deviceAddress + "_longitude", Float.NaN);
        long timestamp = sharedPreferences.getLong(deviceAddress + "_timestamp", 0);

        if (!Float.isNaN(latitude) && !Float.isNaN(longitude)) {
            return new DeviceLocation(latitude, longitude, timestamp);
        }
        return null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (bluetoothLeScanner != null) {
            bluetoothLeScanner.stopScan(scanCallback);
        }
    }
}