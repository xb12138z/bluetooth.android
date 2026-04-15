package com.example.bluetoothtracker;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.IBinder;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Set;

public class MainActivity extends AppCompatActivity {

    private static final int REQUEST_ENABLE_BT = 1;
    private static final int REQUEST_LOCATION_PERMISSION = 2;

    private BluetoothAdapter bluetoothAdapter;
    private LocationManager locationManager;
    private ListView deviceListView;
    private TextView statusTextView;
    private ArrayList<String> deviceList;
    private ArrayAdapter<String> deviceAdapter;
    private ArrayList<BluetoothDevice> bluetoothDevices;

    private Button refreshButton;
    private BluetoothService bluetoothService;
    private boolean isBound = false;

    private ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            BluetoothService.LocalBinder binder = (BluetoothService.LocalBinder) service;
            bluetoothService = binder.getService();
            isBound = true;
            // 应用在前台，设置为非后台模式
            if (bluetoothService != null) {
                bluetoothService.setBackgroundMode(false);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            bluetoothService = null;
            isBound = false;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            setContentView(R.layout.activity_main);

            deviceListView = findViewById(R.id.deviceListView);
            statusTextView = findViewById(R.id.statusTextView);
            refreshButton = findViewById(R.id.refreshButton);

            // 初始化蓝牙适配器
            bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
            if (bluetoothAdapter == null) {
                Toast.makeText(this, "设备不支持蓝牙", Toast.LENGTH_LONG).show();
                finish();
                return;
            }

            // 初始化位置管理器
            locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);

            // 初始化设备列表
            deviceList = new ArrayList<>();
            bluetoothDevices = new ArrayList<>();
            deviceAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, deviceList);
            deviceListView.setAdapter(deviceAdapter);

            // 设置列表项点击事件
            deviceListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    try {
                        BluetoothDevice device = bluetoothDevices.get(position);
                        // 处理设备点击事件
                        showDeviceLocation(device);
                    } catch (Exception e) {
                        Log.e("MainActivity", "onItemClick error: " + e.getMessage());
                    }
                }
            });

            // 设置刷新按钮点击事件
            refreshButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        refreshDeviceList();
                    } catch (Exception e) {
                        Log.e("MainActivity", "refreshButton click error: " + e.getMessage());
                    }
                }
            });

            // 检查权限
            checkPermissions();
        } catch (Exception e) {
            Log.e("MainActivity", "onCreate error: " + e.getMessage());
        }
    }

    // 检查权限后启动服务
    private void startServiceAfterPermissions() {
        // 检查是否已经获得所有必要的权限
        boolean hasLocationPermission = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean bluetoothEnabled = bluetoothAdapter.isEnabled();
        
        if (hasLocationPermission && bluetoothEnabled) {
            // 启动并绑定蓝牙服务
            startBluetoothService();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        try {
            // 绑定服务
            Intent intent = new Intent(this, BluetoothService.class);
            bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE);
        } catch (Exception e) {
            Log.e("MainActivity", "onStart error: " + e.getMessage());
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        // 解绑服务
        if (isBound) {
            unbindService(serviceConnection);
            isBound = false;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 应用进入后台，设置为后台模式
        if (bluetoothService != null) {
            bluetoothService.setBackgroundMode(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 应用进入前台，设置为非后台模式
        if (bluetoothService != null) {
            bluetoothService.setBackgroundMode(false);
        }
        // 刷新设备列表
        refreshDeviceList();
    }

    private void refreshDeviceList() {
        // 清空设备列表
        deviceList.clear();
        bluetoothDevices.clear();
        
        // 获取已配对的设备
        Set<BluetoothDevice> pairedDevices = bluetoothAdapter.getBondedDevices();
        if (pairedDevices.size() > 0) {
            for (BluetoothDevice device : pairedDevices) {
                deviceList.add(device.getName() + "\n" + device.getAddress());
                bluetoothDevices.add(device);
            }
        }
        
        // 通知适配器数据变化
        deviceAdapter.notifyDataSetChanged();
    }

    private void checkPermissions() {
        // 检查蓝牙权限
        if (!bluetoothAdapter.isEnabled()) {
            Intent enableBtIntent = new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE);
            startActivityForResult(enableBtIntent, REQUEST_ENABLE_BT);
        } else {
            // 蓝牙已开启，检查位置权限
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION}, REQUEST_LOCATION_PERMISSION);
            } else {
                // 所有权限都已获得，启动服务
                startServiceAfterPermissions();
            }
        }
    }

    private void startBluetoothService() {
        Intent serviceIntent = new Intent(this, BluetoothService.class);
        startService(serviceIntent);
    }

    private void showDeviceLocation(BluetoothDevice device) {
        // 显示设备最后位置
        DeviceLocation location = BluetoothService.getDeviceLocation(device.getAddress());
        if (location != null) {
            String message = "设备: " + device.getName() + "\n" +
                    "地址: " + device.getAddress() + "\n" +
                    "最后位置: " + location.getLatitude() + ", " + location.getLongitude() + "\n" +
                    "时间: " + location.getTimestamp();
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "没有找到设备位置记录", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_ENABLE_BT) {
            if (resultCode == RESULT_OK) {
                statusTextView.setText("蓝牙已开启");
                // 检查是否可以启动服务
                startServiceAfterPermissions();
            } else {
                statusTextView.setText("请开启蓝牙");
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_LOCATION_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                statusTextView.setText("位置权限已授予");
                // 检查是否可以启动服务
                startServiceAfterPermissions();
            } else {
                statusTextView.setText("请授予位置权限");
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // 停止蓝牙服务
        Intent serviceIntent = new Intent(this, BluetoothService.class);
        stopService(serviceIntent);
    }
}